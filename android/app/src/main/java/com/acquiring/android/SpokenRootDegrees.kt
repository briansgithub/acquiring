package com.acquiring.android

import android.content.res.Resources
import android.os.Process
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import sonic.Sonic
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val SPOKEN_ROOT_DEGREE_SAMPLE_RATE = 24_000

/** Pre-baked 24-semitone voice bank (C3 through B4), matched to af_heart's natural alto/mezzo range. */
internal val SPOKEN_ROOT_DEGREE_PITCHES = 48..71

/** Highest pitch (B4) the synthesized read-aloud voice may reach. */
internal const val SPOKEN_VOICE_MAX_MIDI = 71

/** Maximum Sonic time-compression factor for short chords/notes; never slow down below 1.0x. */
internal const val SPOKEN_MAX_SPEED_UP = 1.45

/** 12 ms equal-power overlap when splicing accidental + degree + suffix clips at 24 kHz. */
internal const val SPOKEN_SEAM_CROSSFADE_FRAMES = 288

/** Folds [midi] by octaves into [range] (defaults to [SPOKEN_ROOT_DEGREE_PITCHES], C3..B4). */
internal fun foldSpokenVoiceMidi(
    midi: Int,
    range: IntRange = SPOKEN_ROOT_DEGREE_PITCHES
): Int = when {
    midi < range.first -> range.first + Math.floorMod(midi - range.first, 12)
    midi > range.last -> range.last - Math.floorMod(range.last - midi, 12)
    else -> midi
}

internal enum class SpokenChordSuffix(val resourceId: Int, val spokenName: String) {
    MIN(R.raw.root_suffix_min, "minor"),
    SEVEN(R.raw.root_suffix_seven, "seven"),
    SEV_MAJ(R.raw.root_suffix_sev_maj, "major seven"),
    SEV_MIN(R.raw.root_suffix_sev_min, "minor seven"),
    MIN_SEV_MAJ(R.raw.root_suffix_min_sev_maj, "minor major seven"),
    DIM(R.raw.root_suffix_dim, "diminished"),
    DIM_SEV(R.raw.root_suffix_dim_sev, "diminished seven"),
    HALF_DIM(R.raw.root_suffix_half_dim, "half diminished"),
    AUG(R.raw.root_suffix_aug, "augmented"),
    SUS_TWO(R.raw.root_suffix_sus_two, "sus two"),
    SUS_FOUR(R.raw.root_suffix_sus_four, "sus four"),
    SUS_TWO_FOUR(R.raw.root_suffix_sus_two_four, "sus two four"),
    SEVENTH_SUS_TWO(R.raw.root_suffix_seventh_sus_two, "seven sus two"),
    SEVENTH_SUS_FOUR(R.raw.root_suffix_seventh_sus_four, "seven sus four"),
    SEVENTH_SUS_TWO_FOUR(R.raw.root_suffix_seventh_sus_two_four, "seven sus two four")
}

private val romanBase = Regex("^[♭♯]*([IViv]+)")
private val romanAnnotations = Regex("\\([^)]*\\)")
private val romanSuspension = Regex("sus([24])")

internal fun spokenSuffixForChord(chord: JsonObject, symbol: String, voicing: VoicedChord?): SpokenChordSuffix? {
    val numerator = symbol.substringBefore('/')
    val base = romanBase.find(numerator)
    val suffix = base?.let { numerator.substring(it.value.length).replace(romanAnnotations, "") }.orEmpty()
    val letterQuality = (chord["_letterQuality"] as? JsonPrimitive)?.contentOrNull.takeIf { base == null }
    val minor = base?.groupValues?.get(1)?.first()?.isLowerCase() ?: (letterQuality == "minor")
    val omittedSeventh = (chord["omits"] as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.intOrNull == 7 }
    val hasSeventh = (chord["type"] as? JsonPrimitive)?.intOrNull == 7 && !omittedSeventh
    val suspensions = (chord["suspensions"] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.intOrNull?.takeIf { degree -> degree == 2 || degree == 4 } }
        .ifEmpty { romanSuspension.findAll(suffix).map { it.groupValues[1].toInt() }.toList() }
    if (suspensions.isNotEmpty()) {
        return when {
            2 in suspensions && 4 in suspensions ->
                if (hasSeventh) SpokenChordSuffix.SEVENTH_SUS_TWO_FOUR else SpokenChordSuffix.SUS_TWO_FOUR
            2 in suspensions -> if (hasSeventh) SpokenChordSuffix.SEVENTH_SUS_TWO else SpokenChordSuffix.SUS_TWO
            else -> if (hasSeventh) SpokenChordSuffix.SEVENTH_SUS_FOUR else SpokenChordSuffix.SUS_FOUR
        }
    }
    val seventhInterval = voicing?.let { voiced ->
        voiced.tones.firstOrNull { it.degree == 7 }?.let { Math.floorMod(it.midi - voiced.rootMidi, 12) }
    }
    val majorSeventh = seventhInterval?.let { it == 11 } ?: ('△' in suffix)
    return when {
        'ø' in suffix -> if (hasSeventh) SpokenChordSuffix.HALF_DIM else SpokenChordSuffix.DIM
        '°' in suffix || letterQuality == "diminished" -> when {
            !hasSeventh -> SpokenChordSuffix.DIM
            seventhInterval == 10 -> SpokenChordSuffix.HALF_DIM
            else -> SpokenChordSuffix.DIM_SEV
        }
        '+' in suffix || letterQuality == "augmented" -> SpokenChordSuffix.AUG
        hasSeventh && majorSeventh && minor -> SpokenChordSuffix.MIN_SEV_MAJ
        hasSeventh && majorSeventh -> SpokenChordSuffix.SEV_MAJ
        hasSeventh && minor -> SpokenChordSuffix.SEV_MIN
        hasSeventh -> SpokenChordSuffix.SEVEN
        minor -> SpokenChordSuffix.MIN
        else -> null
    }
}

internal data class SpokenPhrase(
    val degree: RelativeIonianDegree,
    val midi: Int,
    val suffix: SpokenChordSuffix?
)

internal class SpokenRootDegreeClips(
    private val numbers: List<List<ShortArray>> = emptyList(),
    private val suffixes: Map<SpokenChordSuffix, List<ShortArray>> = emptyMap(),
    private val accidentals: List<List<ShortArray>> = emptyList(),
    private val functions: Map<String, List<ShortArray>> = emptyMap(),
    private val modes: Map<String, List<ShortArray>> = emptyMap(),
    private val resources: Resources? = null
) {
    private val lazyPitched = ConcurrentHashMap<Int, List<ShortArray>>()
    private val lazyModes = ConcurrentHashMap<Int, List<ShortArray>>()
    private val inFlight = ConcurrentHashMap.newKeySet<Int>()

    private fun loadPitched(resId: Int, allowDiskIo: Boolean = true): List<ShortArray>? {
        lazyPitched[resId]?.let { return it }
        val res = resources ?: return null
        if (!allowDiskIo) {
            prewarmResourceAsync(resId, isMode = false)
            return null
        }
        return lazyPitched.computeIfAbsent(resId) {
            res.openPitchedVoiceClips(it, SPOKEN_ROOT_DEGREE_PITCHES.count())
        }
    }

    private fun loadMode(resId: Int, allowDiskIo: Boolean = true): List<ShortArray>? {
        lazyModes[resId]?.let { return it }
        val res = resources ?: return null
        if (!allowDiskIo) {
            prewarmResourceAsync(resId, isMode = true)
            return null
        }
        return lazyModes.computeIfAbsent(resId) { res.openModeVoiceClips(it) }
    }

    private fun prewarmResourceAsync(resId: Int, isMode: Boolean) {
        val res = resources ?: return
        if (!inFlight.add(resId)) return
        VOICE_LOAD_EXECUTOR.execute {
            try {
                if (isMode) {
                    lazyModes.computeIfAbsent(resId) { res.openModeVoiceClips(it) }
                } else {
                    lazyPitched.computeIfAbsent(resId) {
                        res.openPitchedVoiceClips(it, SPOKEN_ROOT_DEGREE_PITCHES.count())
                    }
                }
            } catch (_: Throwable) {
            } finally {
                inFlight.remove(resId)
            }
        }
    }

    /**
     * Synchronously preloads only the clips needed by [events] for [cue] before AudioTrack.play()
     * starts (called in PlaybackEngine.prime, never during real-time renderSamples).
     */
    fun prewarmForEvents(
        events: List<PlaybackTimelineEvent>,
        cue: PlaybackRootDegreeCue = PlaybackRootDegreeCue.SUNG_NUMBER_WITH_DETAILS,
        useRelativeIonian: Boolean = false
    ) {
        if (resources == null || !cue.usesVoice) return
        val pitchedIds = LinkedHashSet<Int>()
        val modeIds = LinkedHashSet<Int>()
        collectRequiredResourceIds(events, cue, useRelativeIonian, pitchedIds, modeIds)
        for (id in pitchedIds) loadPitched(id, allowDiskIo = true)
        for (id in modeIds) loadMode(id, allowDiskIo = true)
    }

    /**
     * Asynchronously preloads the clips needed by [events] for [cue] on the background loader
     * thread (used when voice cues are toggled on mid-playback without blocking the RT thread).
     */
    fun prewarmForEventsAsync(
        events: List<PlaybackTimelineEvent>,
        cue: PlaybackRootDegreeCue,
        useRelativeIonian: Boolean
    ) {
        if (resources == null || !cue.usesVoice) return
        val pitchedIds = LinkedHashSet<Int>()
        val modeIds = LinkedHashSet<Int>()
        collectRequiredResourceIds(events, cue, useRelativeIonian, pitchedIds, modeIds)
        for (id in pitchedIds) {
            if (!lazyPitched.containsKey(id)) prewarmResourceAsync(id, isMode = false)
        }
        for (id in modeIds) {
            if (!lazyModes.containsKey(id)) prewarmResourceAsync(id, isMode = true)
        }
    }

    private fun collectRequiredResourceIds(
        events: List<PlaybackTimelineEvent>,
        cue: PlaybackRootDegreeCue,
        useRelativeIonian: Boolean,
        pitchedIds: MutableSet<Int>,
        modeIds: MutableSet<Int>
    ) {
        if (cue.speaksMelodyFunction) {
            for (event in events) {
                event.spokenMelodyCue?.let { cueName ->
                    if (cue != PlaybackRootDegreeCue.MELODY_CHORD_TONE || isSpokenMelodyChordTone(cueName)) {
                        SPOKEN_MELODY_FUNCTION_IDS[cueName]?.let(pitchedIds::add)
                    }
                }
            }
            return
        }
        if (!cue.speaksRootDegree) return
        val includeSuffix = cue == PlaybackRootDegreeCue.SUNG_NUMBER_WITH_DETAILS
        var firstScale: String? = null
        var hasScaleChange = false
        for (event in events) {
            if (event.layer != PlaybackAudioLayer.CHORD) continue
            if (useRelativeIonian) {
                event.relativeMajorRootDegree?.let { deg ->
                    DEGREE_RESOURCE_IDS.getOrNull(deg.degree - 1)?.let(pitchedIds::add)
                    if (deg.alteration < 0) pitchedIds.add(ACCIDENTAL_RESOURCE_IDS[0])
                    else if (deg.alteration > 0) pitchedIds.add(ACCIDENTAL_RESOURCE_IDS[1])
                }
            } else {
                event.rootDegree?.let { deg ->
                    DEGREE_RESOURCE_IDS.getOrNull(deg - 1)?.let(pitchedIds::add)
                }
                if (event.rootDegreeAlteration < 0) pitchedIds.add(ACCIDENTAL_RESOURCE_IDS[0])
                else if (event.rootDegreeAlteration > 0) pitchedIds.add(ACCIDENTAL_RESOURCE_IDS[1])
                val scale = event.keyScale
                if (scale != null) {
                    if (firstScale == null) firstScale = scale
                    else if (firstScale != scale) hasScaleChange = true
                }
            }
            if (includeSuffix) {
                event.spokenChordSuffix?.let { pitchedIds.add(it.resourceId) }
            }
        }
        if (!useRelativeIonian && hasScaleChange) {
            for (event in events) {
                if (event.layer != PlaybackAudioLayer.CHORD) continue
                event.keyScale?.let { scale ->
                    SPOKEN_MODE_IDS[spokenModeName(scale)]?.let(modeIds::add)
                }
            }
        }
    }

    fun parts(phrase: SpokenPhrase, allowDiskIo: Boolean = false): List<ShortArray>? {
        val pitch = samplePitch(phrase.midi) - SPOKEN_ROOT_DEGREE_PITCHES.first
        val numberBank = numbers.getOrNull(phrase.degree.degree - 1)
            ?: DEGREE_RESOURCE_IDS.getOrNull(phrase.degree.degree - 1)?.let { loadPitched(it, allowDiskIo) }
            ?: return null
        val number = numberBank.getOrNull(pitch) ?: return null
        val alteration = phrase.degree.alteration
        val accidentalIndex = if (alteration < 0) 0 else 1
        val accidentalBank = accidentals.getOrNull(accidentalIndex)
            ?: ACCIDENTAL_RESOURCE_IDS.getOrNull(accidentalIndex)?.let { loadPitched(it, allowDiskIo) }
        val accidental = if (alteration != 0) accidentalBank?.getOrNull(pitch) else null
        val suffixBank = phrase.suffix?.let { s -> suffixes[s] ?: loadPitched(s.resourceId, allowDiskIo) }
        val suffix = suffixBank?.getOrNull(pitch)
        return buildList {
            if (accidental != null) repeat(abs(alteration)) { add(accidental) }
            add(number)
            if (suffix != null) add(suffix)
        }
    }

    fun functionClip(cue: String, midi: Int, allowDiskIo: Boolean = false): ShortArray? {
        val pitch = samplePitch(midi) - SPOKEN_ROOT_DEGREE_PITCHES.first
        val bank = functions[cue] ?: SPOKEN_MELODY_FUNCTION_IDS[cue]?.let { loadPitched(it, allowDiskIo) } ?: return null
        return bank.getOrNull(pitch)
    }

    fun modeClip(name: String, tonicMidi: Int = SPOKEN_KEY_LOW_MIDI, allowDiskIo: Boolean = false): ShortArray? {
        val bank = modes[name] ?: SPOKEN_MODE_IDS[name]?.let { loadMode(it, allowDiskIo) } ?: return null
        if (bank.isEmpty()) return null
        if (bank.size == 1) return bank[0]
        val index = (spokenKeyTonicMidi(tonicMidi) - SPOKEN_KEY_LOW_MIDI).coerceIn(0, bank.lastIndex)
        return bank[index]
    }

    fun samplePitch(midi: Int): Int = foldSpokenVoiceMidi(midi, SPOKEN_ROOT_DEGREE_PITCHES)

    /** Releases lazily decoded raw PCM banks under memory pressure (safe while idle). */
    fun clearCaches() {
        lazyPitched.clear()
        lazyModes.clear()
    }
}

private val SEAM_FADE_OUT = DoubleArray(SPOKEN_SEAM_CROSSFADE_FRAMES) { j ->
    cos((j + 0.5) / SPOKEN_SEAM_CROSSFADE_FRAMES * PI * 0.5)
}

private val SEAM_FADE_IN = DoubleArray(SPOKEN_SEAM_CROSSFADE_FRAMES) { j ->
    sin((j + 0.5) / SPOKEN_SEAM_CROSSFADE_FRAMES * PI * 0.5)
}

private val VOICE_LOAD_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
    Thread({
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
        runnable.run()
    }, "spoken-voice-loader").apply { isDaemon = true }
}

/** Computes the exact concatenated frame count without allocating PCM buffers. */
internal fun concatenatedSpokenFrameCount(
    parts: List<ShortArray>,
    crossfadeFrames: Int = SPOKEN_SEAM_CROSSFADE_FRAMES
): Int {
    if (parts.isEmpty()) return 0
    var totalFrames = parts[0].size
    for (i in 1 until parts.size) {
        val overlap = minOf(crossfadeFrames, parts[i - 1].size / 4, parts[i].size / 4).coerceAtLeast(0)
        totalFrames += parts[i].size - overlap
    }
    return totalFrames
}

/** Concatenates [parts] with a short equal-power crossfade so multi-word cues flow smoothly. */
internal fun concatenateSpokenParts(
    parts: List<ShortArray>,
    crossfadeFrames: Int = SPOKEN_SEAM_CROSSFADE_FRAMES
): ShortArray {
    if (parts.isEmpty()) return ShortArray(0)
    if (parts.size == 1) return parts[0]
    var totalFrames = parts[0].size
    val overlaps = IntArray(parts.size - 1)
    for (i in 1 until parts.size) {
        val overlap = minOf(crossfadeFrames, parts[i - 1].size / 4, parts[i].size / 4).coerceAtLeast(0)
        overlaps[i - 1] = overlap
        totalFrames += parts[i].size - overlap
    }
    val output = ShortArray(totalFrames)
    parts[0].copyInto(output, 0)
    var writePos = parts[0].size
    for (i in 1 until parts.size) {
        val next = parts[i]
        val overlap = overlaps[i - 1]
        val seamStart = writePos - overlap
        val useLut = overlap == SPOKEN_SEAM_CROSSFADE_FRAMES
        for (j in 0 until overlap) {
            val fadeOut = if (useLut) SEAM_FADE_OUT[j] else cos((j + 0.5) / overlap * PI * 0.5)
            val fadeIn = if (useLut) SEAM_FADE_IN[j] else sin((j + 0.5) / overlap * PI * 0.5)
            val mixed = (output[seamStart + j] * fadeOut + next[j] * fadeIn).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output[seamStart + j] = mixed.toShort()
        }
        next.copyInto(output, writePos, startIndex = overlap)
        writePos += next.size - overlap
    }
    return output
}

// Sonic Java by Bill Cox, Apache-2.0, upstream revision b93885dcb70aae50c6f76b0fe4e0868f029a077e.
internal class SpokenPhraseCache(private val clips: SpokenRootDegreeClips) {
    private data class Key(val phrase: SpokenPhrase, val frames: Int)
    private data class FunctionKey(val cue: String, val midi: Int, val frames: Int)

    private val samples = LinkedHashMap<Key, ShortArray>(16, 0.75f, true)
    private val functionSamples = LinkedHashMap<FunctionKey, ShortArray>(16, 0.75f, true)
    private var cachedFrames = 0
    private var cachedFunctionFrames = 0

    fun prepare(requested: SpokenPhrase, durationBeats: Double, bpm: Double): ShortArray? {
        if (bpm <= 0) return null
        val phrase = requested.copy(midi = foldSpokenVoiceMidi(requested.midi))
        val parts = clips.parts(phrase) ?: return null
        val naturalFrames = concatenatedSpokenFrameCount(parts)
        val chordFrames = (durationBeats * 60 * SPOKEN_ROOT_DEGREE_SAMPLE_RATE / bpm).roundToInt()
        if (chordFrames <= 0 || naturalFrames == 0) return null
        val target = boundedSpokenTargetFrames(naturalFrames, chordFrames)
        val key = Key(phrase, target)
        samples[key]?.let { return it }
        val source = concatenateSpokenParts(parts)
        val output = stretchClip(source, target)
        val budget = 48 * SPOKEN_ROOT_DEGREE_SAMPLE_RATE
        if (output.size <= budget) {
            while (cachedFrames + output.size > budget && samples.isNotEmpty()) {
                val oldest = samples.entries.iterator()
                cachedFrames -= oldest.next().value.size
                oldest.remove()
            }
            samples[key] = output
            cachedFrames += output.size
        }
        return output
    }

    fun prepareFunction(cue: String, requestedMidi: Int, durationBeats: Double, bpm: Double): ShortArray? {
        val midi = foldSpokenVoiceMidi(requestedMidi)
        val clip = clips.functionClip(cue, midi) ?: return null
        if (bpm <= 0 || clip.isEmpty()) return null
        val noteFrames = (durationBeats * 60 * SPOKEN_ROOT_DEGREE_SAMPLE_RATE / bpm).roundToInt()
        if (noteFrames <= 0) return null
        val target = boundedSpokenTargetFrames(clip.size, noteFrames)
        val key = FunctionKey(cue, midi, target)
        functionSamples[key]?.let { return it }
        val output = stretchClip(clip, target)
        val budget = 48 * SPOKEN_ROOT_DEGREE_SAMPLE_RATE
        if (output.size <= budget) {
            while (cachedFunctionFrames + output.size > budget && functionSamples.isNotEmpty()) {
                val oldest = functionSamples.entries.iterator()
                cachedFunctionFrames -= oldest.next().value.size
                oldest.remove()
            }
            functionSamples[key] = output
            cachedFunctionFrames += output.size
        }
        return output
    }

    private fun stretchClip(source: ShortArray, targetFrames: Int): ShortArray {
        if (targetFrames >= source.size) return source
        val sonic = Sonic(SPOKEN_ROOT_DEGREE_SAMPLE_RATE, 1)
        sonic.speed = source.size.toFloat() / targetFrames
        sonic.pitch = 1f
        sonic.writeShortToStream(source, source.size)
        sonic.flushStream()
        val available = sonic.samplesAvailable()
        if (available <= 0) return source
        return ShortArray(available).also { sonic.readShortFromStream(it, available) }
    }
}

/**
 * Play at natural 1.0x speed when the clip already fits; only speed up for shorter
 * windows, capped at [SPOKEN_MAX_SPEED_UP] so fast notes never turn into gibberish.
 */
internal fun boundedSpokenTargetFrames(naturalFrames: Int, windowFrames: Int): Int {
    if (naturalFrames <= windowFrames) return naturalFrames
    val minTarget = (naturalFrames / SPOKEN_MAX_SPEED_UP).roundToInt().coerceAtLeast(1)
    return windowFrames.coerceAtLeast(minTarget)
}

private val DEGREE_RESOURCE_IDS = listOf(
    R.raw.root_degree_one,
    R.raw.root_degree_two,
    R.raw.root_degree_three,
    R.raw.root_degree_four,
    R.raw.root_degree_five,
    R.raw.root_degree_six,
    R.raw.root_degree_seven
)

private val ACCIDENTAL_RESOURCE_IDS = listOf(
    R.raw.root_accidental_flat,
    R.raw.root_accidental_sharp
)

// Clips are loaded lazily on first use so startup does not pin ~46 MB of raw PCM in heap RAM.
// Generate these resources with android/scripts/generate_spoken_degree_cues.py.
internal fun loadSpokenRootDegrees(resources: Resources): SpokenRootDegreeClips =
    SpokenRootDegreeClips(resources = resources)

internal val SPOKEN_MELODY_FUNCTIONS: List<Pair<String, Int>> = listOf(
    "root" to R.raw.melody_fn_root,
    "second" to R.raw.melody_fn_second,
    "third" to R.raw.melody_fn_third,
    "fourth" to R.raw.melody_fn_fourth,
    "fifth" to R.raw.melody_fn_fifth,
    "sixth" to R.raw.melody_fn_sixth,
    "seventh" to R.raw.melody_fn_seventh,
    "ninth" to R.raw.melody_fn_ninth,
    "eleventh" to R.raw.melody_fn_eleventh,
    "thirteenth" to R.raw.melody_fn_thirteenth,
    "passing" to R.raw.melody_fn_passing,
    "chromatic passing" to R.raw.melody_fn_chromatic_passing,
    "upper neighbor" to R.raw.melody_fn_upper_neighbor,
    "lower neighbor" to R.raw.melody_fn_lower_neighbor,
    "anticipation" to R.raw.melody_fn_anticipation,
    "suspension" to R.raw.melody_fn_suspension,
    "retardation" to R.raw.melody_fn_retardation,
    "held over" to R.raw.melody_fn_held_over,
    "appoggiatura" to R.raw.melody_fn_appoggiatura,
    "escape" to R.raw.melody_fn_escape,
    "leading" to R.raw.melody_fn_leading,
    "pedal" to R.raw.melody_fn_pedal,
    "color" to R.raw.melody_fn_color,
    "chromatic color" to R.raw.melody_fn_chromatic_color,
    "one" to R.raw.melody_fn_one,
    "two" to R.raw.melody_fn_two,
    "three" to R.raw.melody_fn_three,
    "four" to R.raw.melody_fn_four,
    "five" to R.raw.melody_fn_five,
    "six" to R.raw.melody_fn_six,
    "seven" to R.raw.melody_fn_seven
)

private val SPOKEN_MELODY_FUNCTION_IDS: Map<String, Int> = SPOKEN_MELODY_FUNCTIONS.toMap()

/** C3 through B3. Key-change speech uses this 12-semitone pre-pitched register. */
internal const val SPOKEN_KEY_LOW_MIDI = 48
internal const val SPOKEN_KEY_HIGH_MIDI = 59
internal const val SPOKEN_KEY_PITCH_COUNT = 12

/**
 * Same pitch class as [tonicMidi], moved by octaves until it sits between C3 and B3.
 * A tonic already in that span is left where it is.
 */
internal fun spokenKeyTonicMidi(tonicMidi: Int): Int =
    foldSpokenVoiceMidi(tonicMidi, SPOKEN_KEY_LOW_MIDI..SPOKEN_KEY_HIGH_MIDI)

internal val SPOKEN_MODE_NAMES: List<Pair<String, Int>> = listOf(
    "major" to R.raw.mode_major,
    "minor" to R.raw.mode_minor,
    "dorian" to R.raw.mode_dorian,
    "phrygian" to R.raw.mode_phrygian,
    "lydian" to R.raw.mode_lydian,
    "mixolydian" to R.raw.mode_mixolydian,
    "locrian" to R.raw.mode_locrian,
    "ionian" to R.raw.mode_ionian,
    "aeolian" to R.raw.mode_aeolian,
    "harmonic minor" to R.raw.mode_harmonic_minor,
    "phrygian dominant" to R.raw.mode_phrygian_dominant
)

private val SPOKEN_MODE_IDS: Map<String, Int> = SPOKEN_MODE_NAMES.toMap()

private fun Resources.openPitchedVoiceClips(id: Int, count: Int): List<ShortArray> {
    val bytes = openRawResource(id).use { it.readBytes() }
    require(bytes.isNotEmpty() && bytes.size % Short.SIZE_BYTES == 0)
    val totalSamples = bytes.size / Short.SIZE_BYTES
    require(totalSamples % count == 0)
    val frames = totalSamples / count
    val shortBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    return List(count) { ShortArray(frames).also(shortBuffer::get) }
}

private fun Resources.openModeVoiceClips(id: Int): List<ShortArray> {
    val bytes = openRawResource(id).use { it.readBytes() }
    require(bytes.isNotEmpty() && bytes.size % Short.SIZE_BYTES == 0)
    val totalSamples = bytes.size / Short.SIZE_BYTES
    val shortBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    // Support both 12-note pre-pitched mode banks (C3..B3) and legacy single-take clips.
    return if (totalSamples >= SPOKEN_KEY_PITCH_COUNT * 2_400 && totalSamples % SPOKEN_KEY_PITCH_COUNT == 0) {
        val frames = totalSamples / SPOKEN_KEY_PITCH_COUNT
        List(SPOKEN_KEY_PITCH_COUNT) { ShortArray(frames).also(shortBuffer::get) }
    } else {
        listOf(ShortArray(totalSamples).also(shortBuffer::get))
    }
}
