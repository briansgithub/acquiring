package com.acquiring.android

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.ArrayDeque
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.tanh

internal enum class PlaybackAudioLayer { MELODY, CHORD }

internal enum class PlaybackChordMode { FULL, ROOT_ONLY }

/**
 * Slider position that plays at the pre-rescale default loudness. The slider
 * was doubled in range (see [PLAYBACK_VOICE_MAX_GAIN]), so the old 50% default
 * is now 25%.
 */
internal const val DEFAULT_PLAYBACK_VOICE_VOLUME = 0.25f

/**
 * Speech gain at a 100% voice slider. The previous ceiling (1.4, the slider's
 * old 100%) is now the 50% position, so the new top is twice as loud. Output
 * peaks above full scale are softly limited, never hard clipped.
 */
internal const val PLAYBACK_VOICE_MAX_GAIN = 2.8

/** Mix level above which the output is softly limited instead of hard clipped. */
private const val OUTPUT_SOFT_KNEE = 0.85

/** Identity below the knee; smoothly saturates toward full scale above it. */
internal fun softLimitPlaybackSample(sample: Double): Double {
    val magnitude = abs(sample)
    if (magnitude <= OUTPUT_SOFT_KNEE) return sample
    val headroom = 1.0 - OUTPUT_SOFT_KNEE
    val limited = OUTPUT_SOFT_KNEE + headroom * tanh((magnitude - OUTPUT_SOFT_KNEE) / headroom)
    return if (sample < 0.0) -limited else limited
}

enum class PlaybackRootDegreeCue {
    OFF, ROOT_PULSES, HARMONIC_DISTANCE, SPOKEN_NUMBER, SUNG_NUMBER_WITH_DETAILS, MELODY_FUNCTION, MELODY_CHORD_TONE;

    internal val pulsesRoots: Boolean
        get() = this == ROOT_PULSES || this == HARMONIC_DISTANCE

    internal val speaksRootDegree: Boolean
        get() = this == SPOKEN_NUMBER || this == SUNG_NUMBER_WITH_DETAILS

    internal val speaksMelodyFunction: Boolean
        get() = this == MELODY_FUNCTION || this == MELODY_CHORD_TONE

    /** Mode names belong to the root-degree readings, not the melody-function option. */
    internal val announcesMode: Boolean
        get() = speaksRootDegree

    internal val usesVoice: Boolean
        get() = speaksRootDegree || speaksMelodyFunction
}

private val CAMEL_CASE_BOUNDARY_REGEX = Regex("([a-z])([A-Z])")
private const val INV_SHORT_MAX = 1.0 / Short.MAX_VALUE

internal fun spokenModeName(scale: String): String =
    scale.replace(CAMEL_CASE_BOUNDARY_REGEX, "$1 $2").lowercase()

internal fun modeAnnouncement(
    previousScale: String?,
    currentScale: String?,
    cue: PlaybackRootDegreeCue,
    majorLocked: Boolean
): String? {
    if (majorLocked || currentScale.isNullOrEmpty() || !cue.announcesMode) return null
    if (previousScale == null || previousScale == currentScale) return null
    return spokenModeName(currentScale)
}

/** The chord that introduces a new mode after [host], when [host] should speak that mode at its end. */
internal fun followingModeChord(
    chords: List<PlaybackTimelineEvent>,
    host: PlaybackTimelineEvent,
    loops: Boolean,
    cue: PlaybackRootDegreeCue,
    majorLocked: Boolean
): PlaybackTimelineEvent? {
    if (!cue.announcesMode || majorLocked) return null
    val index = chords.indexOfFirst { it.id == host.id }
    if (index < 0) return null
    val next = if (index + 1 < chords.size) {
        chords[index + 1]
    } else if (loops && chords.size > 1) {
        chords.first()
    } else {
        return null
    }
    if (next.id == host.id) return null
    if (modeAnnouncement(host.keyScale, next.keyScale, cue, majorLocked = false) == null) return null
    return next
}

/** Right-align a mode phrase with the end of the chord that precedes the new mode. */
internal fun modeAnnouncementWindow(
    hostStart: Double,
    hostEnd: Double,
    nextStart: Double,
    sampleCount: Int,
    samplesPerBeat: Double
): Pair<Double, Double>? {
    if (sampleCount <= 0 || samplesPerBeat <= 0.0) return null
    val end = minOf(hostEnd, nextStart)
    if (end <= hostStart) return null
    val start = (end - sampleCount / samplesPerBeat).coerceAtLeast(hostStart)
    return start to end
}

internal fun PlaybackTimelineEvent.harmonicPulseCount(majorLocked: Boolean): Int =
    if (majorLocked) fifthsFromMajorTonic else fifthsFromKeyTonic

internal data class PlaybackTimelineEvent(
    val id: Long,
    val startBeat: Double,
    val endBeat: Double,
    val layer: PlaybackAudioLayer,
    val fullMidiNotes: IntArray,
    val rootMidiNote: Int? = null,
    val rootDegree: Int? = null,
    val rootDegreeAlteration: Int = 0,
    val fullChordRootMidiNote: Int? = null,
    val spokenChordSuffix: SpokenChordSuffix? = null,
    val relativeMajorRootDegree: RelativeIonianDegree? = null,
    val fifthsFromKeyTonic: Int = 0,
    val fifthsFromMajorTonic: Int = 0,
    val keyScale: String? = null,
    val spokenMelodyCue: String? = null,
    val melodyCueMidi: Int? = null,
    val keyTonicMidi: Int? = null
)

internal data class PlaybackTimeline(
    val startBeat: Double = 1.0,
    val endBeat: Double,
    val events: List<PlaybackTimelineEvent>,
    val completionKey: String? = null
) {
    init {
        require(endBeat > startBeat)
    }
}

/** Same notes and bounds. A Loop/Song toggle copies the timeline and changes only [PlaybackTimeline.completionKey]. */
internal fun PlaybackTimeline.samePerformanceAs(other: PlaybackTimeline): Boolean =
    startBeat == other.startBeat && endBeat == other.endBeat && events === other.events

internal data class PlaybackConfig(
    val bpm: Double,
    val transpose: Int,
    val waveform: AudioEngine.Waveform,
    val chordMode: PlaybackChordMode,
    val melodyGain: Float,
    val chordGain: Float,
    val arpeggiateCycles: Double = 0.0,
    val rootDegreeCue: PlaybackRootDegreeCue = PlaybackRootDegreeCue.OFF,
    val useRelativeIonianContext: Boolean = false,
    val voiceVolume: Float = DEFAULT_PLAYBACK_VOICE_VOLUME
)

internal fun arpeggioToneIndex(
    elapsedBeats: Double,
    noteCount: Int,
    cyclesPerBeat: Double
): Int {
    if (noteCount <= 1 || cyclesPerBeat <= 0.0) return 0
    val slot = floor(elapsedBeats.coerceAtLeast(0.0) * noteCount * cyclesPerBeat).toLong()
    return (slot % noteCount).toInt()
}

internal fun arpeggioSlotProgress(
    elapsedBeats: Double,
    noteCount: Int,
    cyclesPerBeat: Double
): Double {
    if (noteCount <= 1 || cyclesPerBeat <= 0.0) return 0.0
    val exactSlot = elapsedBeats.coerceAtLeast(0.0) * noteCount * cyclesPerBeat
    return exactSlot - floor(exactSlot)
}

internal enum class PlaybackPhase { STOPPED, BUFFERING, PLAYING, PAUSED, COMPLETED, ERROR }

internal data class PlaybackState(
    val phase: PlaybackPhase = PlaybackPhase.STOPPED,
    val beat: Double = 1.0,
    val underrunCount: Int = 0,
    val error: String? = null,
    val completionKey: String? = null,
    val transportRevision: Long = 0,
    val performanceId: String? = null
)

/** Next song section, already rendered into the same PCM stream at the boundary. */
internal data class QueuedSection(
    val timeline: PlaybackTimeline,
    val bpm: Double,
    val performanceId: String
)

internal data class PlaybackSplice(
    val frame: Int,
    val beat: Double,
    val beatsPerFrame: Double,
    val loopStart: Double,
    val loopEnd: Double,
    val performanceId: String,
    val timeline: PlaybackTimeline
)

internal data class RenderedPlaybackBlock(
    val startBeat: Double,
    val beatsPerFrame: Double,
    val startedEvents: List<RenderedPlaybackEvent>
)

internal data class RenderedPlaybackEvent(val id: Long, val frameOffset: Int)

/** Pure, bounded-memory block renderer used by [PlaybackEngine] and unit tests. */
internal class PlaybackPcmRenderer(
    private var timeline: PlaybackTimeline,
    initialConfig: PlaybackConfig,
    private val sampleRate: Int = AppAudioOutput.sampleRate,
    private val spokenRootDegrees: SpokenRootDegreeClips = SpokenRootDegreeClips(),
    private val phraseCache: SpokenPhraseCache = SpokenPhraseCache(spokenRootDegrees)
) {
    // Read for every voice on every sample, so fields are plain JVM fields and voices
    // live in arrays rather than behind List accessors.
    private class ActiveEvent(
        @JvmField val event: PlaybackTimelineEvent,
        @JvmField val oscillators: Array<SynthVoice>,
        @JvmField val rootPulses: Array<Array<SynthVoice>>,
        @JvmField val pulsesPerBeat: Int,
        @JvmField val pulsesPerChord: Boolean,
        @JvmField val arpeggiateCycles: Double,
        @JvmField var transitionGain: Double,
        @JvmField var transitionFramesRemaining: Int,
        @JvmField var transitionStep: Double
    ) {
        @JvmField val startBeat = event.startBeat
        @JvmField val endBeat = event.endBeat
        @JvmField val melody = event.layer == PlaybackAudioLayer.MELODY
        @JvmField var ageFrames = 0L
        @JvmField var fadingOut = false
    }

    private data class SpokenNumber(
        val event: PlaybackTimelineEvent,
        val samples: ShortArray,
        val anchorBeat: Double,
        val anchorPosition: Double,
        val samplesPerBeat: Double,
        var renderedFrames: Int = 0
    ) {
        fun positionAt(beat: Double): Double =
            (anchorPosition + (beat - anchorBeat) * samplesPerBeat).coerceAtLeast(0.0)
    }

    private data class SpokenMode(
        val samples: ShortArray,
        val startBeat: Double,
        val endBeat: Double,
        var renderedFrames: Int = 0
    )

    private data class FadingSpokenNumber(
        val voice: SpokenNumber,
        var remainingFrames: Int,
        val totalFrames: Int
    )

    private val preparedVoices = mutableMapOf<Long, ShortArray>()
    private var config = initialConfig.sanitized()
    private var beat = timeline.startBeat
    private var nextEventIndex = 0
    private val activeEvents = mutableListOf<ActiveEvent>()
    private var spokenNumber: SpokenNumber? = null
    private var fadingSpokenNumber: FadingSpokenNumber? = null
    private var spokenMode: SpokenMode? = null
    private var spokenMelodyPitchByEventId: Map<Long, Int> = emptyMap()
    private var chordSpokenOctaveShift: Int = 0
    private var spokenPitchPlanDirty: Boolean = true
    private var chordEvents: List<PlaybackTimelineEvent> =
        timeline.events.filter { it.layer == PlaybackAudioLayer.CHORD }
    private var currentMelodyGain = config.melodyGain.toDouble()
    private var currentChordGain = config.chordGain.toDouble()
    private var currentVoiceGain = config.voiceVolume * PLAYBACK_VOICE_MAX_GAIN
    private val crossfadeFrames = (sampleRate * 24 / 1_000.0).roundToInt().coerceAtLeast(1)
    private val voiceInterruptFadeFrames = (sampleRate * 6 / 1_000.0).roundToInt().coerceAtLeast(1)
    private val voiceFadeFrames = sampleRate * 0.005
    private val invVoiceFadeFrames = 1.0 / voiceFadeFrames
    private val spokenRateScale = sampleRate.toDouble() / SPOKEN_ROOT_DEGREE_SAMPLE_RATE
    internal var continuation: ArrayDeque<QueuedSection>? = null
    private val splices = ArrayList<PlaybackSplice>(2)

    init {
        if (config.rootDegreeCue.usesVoice) {
            rebuildSpokenPitchPlan()
        }
    }

    private fun ensureSpokenPitchPlan() {
        if (spokenPitchPlanDirty) rebuildSpokenPitchPlan()
    }

    private fun rebuildSpokenPitchPlan() {
        spokenPitchPlanDirty = false
        val melodyEvents = timeline.events.filter { it.layer == PlaybackAudioLayer.MELODY && it.fullMidiNotes.isNotEmpty() }
        if (melodyEvents.isEmpty()) {
            spokenMelodyPitchByEventId = emptyMap()
        } else {
            val transposedMidis = melodyEvents.map { it.fullMidiNotes[0] + config.transpose }
            val breaks = melodyEvents.mapIndexed { index, event ->
                if (index == 0) false else (event.startBeat - melodyEvents[index - 1].endBeat) > 0.125
            }
            val placed = spokenMelodyRegister(transposedMidis, breaks)
            val map = HashMap<Long, Int>(melodyEvents.size)
            melodyEvents.forEachIndexed { index, event ->
                placed.getOrNull(index)?.let { map[event.id] = it }
            }
            // Chord events that carry a mid-note melody-function cue inherit that sounding note's spoken pitch.
            for (event in timeline.events) {
                if (event.layer == PlaybackAudioLayer.CHORD && event.spokenMelodyCue != null) {
                    val sounding = melodyEvents.lastOrNull { it.startBeat <= event.startBeat && event.startBeat < it.endBeat }
                    val inherited = sounding?.let { map[it.id] }
                        ?: event.melodyCueMidi?.let { foldSpokenVoiceMidi(it + config.transpose) }
                    if (inherited != null) map[event.id] = inherited
                }
            }
            spokenMelodyPitchByEventId = map
        }

        val chordRoots = timeline.events.mapNotNull { event ->
            if (event.layer != PlaybackAudioLayer.CHORD) return@mapNotNull null
            val rawRoot = when (config.chordMode) {
                PlaybackChordMode.FULL -> event.fullChordRootMidiNote ?: event.rootMidiNote
                PlaybackChordMode.ROOT_ONLY -> event.rootMidiNote
            } ?: return@mapNotNull null
            rawRoot + config.transpose
        }
        chordSpokenOctaveShift = chooseChordSpokenOctaveShift(chordRoots)
    }

    val currentBeat: Double get() = beat
    val finished: Boolean get() = timeline.completionKey != null && beat >= timeline.endBeat
    val currentBeatsPerFrame: Double get() = config.bpm / (60.0 * sampleRate)

    fun replaceTimeline(newTimeline: PlaybackTimeline, startBeat: Double = newTimeline.startBeat) {
        val samePerformance = timeline.samePerformanceAs(newTimeline)
        timeline = newTimeline
        if (!samePerformance) {
            chordEvents = newTimeline.events.filter { it.layer == PlaybackAudioLayer.CHORD }
            spokenPitchPlanDirty = true
            if (config.rootDegreeCue.usesVoice) rebuildSpokenPitchPlan()
            seek(startBeat)
        }
    }

    fun seek(requestedBeat: Double, preserveVoiceProgress: Boolean = false) {
        val previousVoice = spokenNumber.takeIf { preserveVoiceProgress }
        beat = requestedBeat.coerceIn(timeline.startBeat, timeline.endBeat)
        activeEvents.clear()
        spokenNumber = null
        fadingSpokenNumber = null
        spokenMode = null
        activateEventsAtPosition(fadeIn = false)
        if (previousVoice != null && spokenNumber?.event?.id == previousVoice.event.id) {
            spokenNumber = previousVoice.copy(renderedFrames = 0)
        }
        nextEventIndex = timeline.events.indexOfFirst { it.startBeat > beat }
            .let { if (it < 0) timeline.events.size else it }
    }

    fun updateConfig(newConfig: PlaybackConfig) {
        val sanitized = newConfig.sanitized()
        val pitchChanged = sanitized.transpose != config.transpose
        val waveformOrPitchChanged = sanitized.waveform != config.waveform || pitchChanged
        val chordModeChanged = sanitized.chordMode != config.chordMode
        val arpeggioChanged = sanitized.arpeggiateCycles != config.arpeggiateCycles
        val cueChanged = sanitized.rootDegreeCue != config.rootDegreeCue
        val lockChanged = sanitized.useRelativeIonianContext != config.useRelativeIonianContext
        val rootPulsesChanged = sanitized.rootDegreeCue.pulsesRoots != config.rootDegreeCue.pulsesRoots ||
            (sanitized.rootDegreeCue.pulsesRoots && cueChanged) ||
            (sanitized.rootDegreeCue == PlaybackRootDegreeCue.HARMONIC_DISTANCE && lockChanged)
        val voiceChanged = cueChanged || pitchChanged || chordModeChanged ||
            sanitized.useRelativeIonianContext != config.useRelativeIonianContext
        val tempoChanged = sanitized.bpm != config.bpm
        val previousVoice = spokenNumber
        config = sanitized
        if (pitchChanged || chordModeChanged) {
            spokenPitchPlanDirty = true
        }
        if (config.rootDegreeCue.usesVoice && spokenPitchPlanDirty) {
            rebuildSpokenPitchPlan()
        }

        if (voiceChanged || tempoChanged) {
            preparedVoices.clear()
            if (!config.rootDegreeCue.usesVoice) {
                spokenNumber = null
                fadingSpokenNumber = null
                spokenMode = null
            } else if (config.bpm > 0.0) {
                if (cueChanged || lockChanged) {
                    spokenRootDegrees.prewarmForEventsAsync(
                        timeline.events,
                        config.rootDegreeCue,
                        config.useRelativeIonianContext
                    )
                }
                val speaking = timeline.events.lastOrNull { event ->
                    beat >= event.startBeat && beat < event.endBeat && event.speaksFor(config.rootDegreeCue)
                }
                spokenNumber = null
                if (speaking != null) {
                    val samples = prepareVoice(speaking)
                    val previous = previousVoice?.takeIf { it.event.id == speaking.id }
                    val phase = previous?.let { it.positionAt(beat) / it.samples.size }
                    startSpokenNumber(speaking, samples, phase)
                }
            }
        }
        if (waveformOrPitchChanged || chordModeChanged || arpeggioChanged || rootPulsesChanged) {
            val affectedLayers = if (waveformOrPitchChanged) {
                PlaybackAudioLayer.entries.toSet()
            } else {
                setOf(PlaybackAudioLayer.CHORD)
            }
            activeEvents.filter { !it.fadingOut && it.event.layer in affectedLayers }
                .forEach { current ->
                    current.transitionFramesRemaining = crossfadeFrames
                    current.transitionStep = -current.transitionGain / crossfadeFrames
                    current.fadingOut = true
                }
            timeline.events
                .filter { event ->
                    event.layer in affectedLayers && event.startBeat <= beat && beat < event.endBeat
                }
                .forEach { event ->
                    createActiveEvent(event, fadeIn = true)?.let(activeEvents::add)
                }
        }
    }

    fun renderInto(buffer: ShortArray, frameCount: Int = buffer.size): RenderedPlaybackBlock {
        val blockStartBeat = beat
        val startedEvents = mutableListOf<RenderedPlaybackEvent>()
        val beatsPerFrame = renderSamples(buffer, frameCount, startedEvents)
        return RenderedPlaybackBlock(blockStartBeat, beatsPerFrame, startedEvents)
    }

    /** Render path without event reporting, used by the audio worker. */
    fun renderAudioInto(buffer: ShortArray, frameCount: Int = buffer.size) {
        renderSamples(buffer, frameCount, startedEvents = null)
    }

    private fun renderSamples(
        buffer: ShortArray,
        frameCount: Int,
        startedEvents: MutableList<RenderedPlaybackEvent>?
    ): Double {
        require(frameCount in 0..buffer.size)
        val beatsPerFrame = currentBeatsPerFrame
        prepareVoicesForBlock(frameCount * beatsPerFrame)
        val targetMelodyGain = config.melodyGain.toDouble()
        val targetChordGain = config.chordGain.toDouble()
        val targetVoiceGain = config.voiceVolume * PLAYBACK_VOICE_MAX_GAIN
        val melodyStep = (targetMelodyGain - currentMelodyGain) / frameCount.coerceAtLeast(1)
        val chordStep = (targetChordGain - currentChordGain) / frameCount.coerceAtLeast(1)
        val voiceStep = (targetVoiceGain - currentVoiceGain) / frameCount.coerceAtLeast(1)

        val secondsPerFrame = 1.0 / sampleRate
        val invAttackFrames = 1.0 / ATTACK_FRAMES
        val invReleaseFrames = 1.0 / RELEASE_FRAMES
        val skipMelodyLayer = currentMelodyGain == 0.0 && targetMelodyGain == 0.0
        val skipChordLayer = currentChordGain == 0.0 && targetChordGain == 0.0
        val skipVoiceLayer = currentVoiceGain == 0.0 && targetVoiceGain == 0.0
        val events = activeEvents
        var cachedBpm = config.bpm
        var cachedBeatsPerFrame = cachedBpm / (60.0 * sampleRate)
        var cachedFramesPerBeat = if (cachedBpm > 0.0) 60.0 * sampleRate / cachedBpm else 0.0
        repeat(frameCount) { frame ->
            val bpm = config.bpm
            if (bpm != cachedBpm) {
                cachedBpm = bpm
                cachedBeatsPerFrame = bpm / (60.0 * sampleRate)
                cachedFramesPerBeat = if (bpm > 0.0) 60.0 * sampleRate / bpm else 0.0
            }
            val frameBeats = cachedBeatsPerFrame
            activateDueEvents(frame, startedEvents)

            val framesPerBeat = cachedFramesPerBeat
            val playBeat = beat
            val voiceSample = renderSpokenNumber(frameBeats, skipVoiceLayer) +
                renderFadingSpokenNumber(skipVoiceLayer) +
                renderSpokenMode(frameBeats, skipVoiceLayer)
            var mixed = if (skipVoiceLayer) 0.0 else voiceSample * currentVoiceGain
            var activeIndex = 0
            while (activeIndex < events.size) {
                val active = events[activeIndex]
                if (playBeat >= active.endBeat) {
                    events.removeAt(activeIndex)
                    continue
                }
                val layerGain = if (active.melody) currentMelodyGain else currentChordGain
                val skipThisLayer = if (active.melody) skipMelodyLayer else skipChordLayer
                if (skipThisLayer) {
                    val oscillators = active.oscillators
                    if (active.arpeggiateCycles > 0.0) {
                        val elapsedBeats = (playBeat - active.startBeat).coerceAtLeast(0.0)
                        val toneIndex = arpeggioToneIndex(
                            elapsedBeats,
                            oscillators.size,
                            active.arpeggiateCycles
                        )
                        oscillators[toneIndex].advanceSilent(arpeggiated = true)
                    } else {
                        for (oscillator in oscillators) {
                            oscillator.advanceSilent(arpeggiated = false)
                        }
                    }
                } else {
                    val age = active.ageFrames
                    val attack = if (age >= ATTACK_FRAMES) 1.0 else age * invAttackFrames
                    val release = if (bpm > 0.0) {
                        ((active.endBeat - playBeat) * framesPerBeat * invReleaseFrames).coerceIn(0.0, 1.0)
                    } else {
                        1.0
                    }
                    val envelope = minOf(attack, release)
                    val elapsedSeconds = age * secondsPerFrame
                    val oscillators = active.oscillators
                    val oscillatorSum = if (active.arpeggiateCycles > 0.0) {
                        val elapsedBeats = (playBeat - active.startBeat).coerceAtLeast(0.0)
                        val slotProgress = arpeggioSlotProgress(
                            elapsedBeats,
                            oscillators.size,
                            active.arpeggiateCycles
                        )
                        val slotEnvelope = minOf(
                            (slotProgress / 0.08).coerceIn(0.0, 1.0),
                            ((1.0 - slotProgress) / 0.12).coerceIn(0.0, 1.0)
                        )
                        val toneIndex = arpeggioToneIndex(
                            elapsedBeats,
                            oscillators.size,
                            active.arpeggiateCycles
                        )
                        oscillators[toneIndex]
                            .nextSample(envelope * slotEnvelope, elapsedSeconds, true) *
                            NOTE_GAIN * slotEnvelope
                    } else {
                        var sum = 0.0
                        for (oscillator in oscillators) {
                            sum += oscillator.nextSample(envelope, elapsedSeconds, false)
                        }
                        sum *= NOTE_GAIN
                        if (active.rootPulses.isEmpty()) sum else sum + renderRootPulse(active, envelope)
                    }
                    mixed += oscillatorSum * envelope * active.transitionGain * layerGain
                }
                active.ageFrames++

                if (active.transitionFramesRemaining > 0) {
                    active.transitionFramesRemaining--
                    active.transitionGain = (active.transitionGain + active.transitionStep).coerceIn(0.0, 1.0)
                    if (active.fadingOut && active.transitionFramesRemaining == 0) {
                        events.removeAt(activeIndex)
                        continue
                    }
                }
                activeIndex++
            }

            buffer[frame] = (softLimitPlaybackSample(mixed) * Short.MAX_VALUE)
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            currentMelodyGain += melodyStep
            currentChordGain += chordStep
            currentVoiceGain += voiceStep
            advanceBeat(frameBeats, frame)
        }

        currentMelodyGain = targetMelodyGain
        currentChordGain = targetChordGain
        currentVoiceGain = targetVoiceGain
        return beatsPerFrame
    }

    private fun renderRootPulse(active: ActiveEvent, envelope: Double): Double {
        val event = active.event
        val duration = event.endBeat - event.startBeat
        val pulseCount = active.rootPulses.size
        // Harmonic distance holds pulsesPerBeat pulses on every beat; root pulses
        // spread their count over the whole chord.
        // Roundoff near the exclusive end must never wrap back to pulse one.
        val rawSlot = if (active.pulsesPerChord) {
            (beat - event.startBeat) / duration * pulseCount
        } else {
            (beat - event.startBeat) * active.pulsesPerBeat
        }
        val slot = rawSlot.coerceIn(0.0, Math.nextDown(pulseCount.toDouble()))
        val index = slot.toInt()
        val progress = slot - index
        if (progress >= 0.8) return 0.0

        val pulseEnvelope = minOf(progress / 0.08, (0.8 - progress) / 0.12, 1.0)
        val elapsedSeconds = if (config.bpm > 0.0) {
            if (active.pulsesPerChord) {
                progress * duration * 60.0 / (pulseCount * config.bpm)
            } else {
                progress * 60.0 / (active.pulsesPerBeat * config.bpm)
            }
        } else {
            0.0
        }
        var sum = 0.0
        for (voice in active.rootPulses[index]) {
            sum += voice.nextSample(envelope * pulseEnvelope, elapsedSeconds, false) * NOTE_GAIN * pulseEnvelope
        }
        return sum
    }

    private fun prepareVoice(event: PlaybackTimelineEvent): ShortArray? {
        ensureSpokenPitchPlan()
        if (config.rootDegreeCue.speaksMelodyFunction) {
            val cue = event.spokenMelodyCue ?: return null
            val midi = spokenMelodyPitchByEventId[event.id]
                ?: event.melodyCueMidi?.let { foldSpokenVoiceMidi(it + config.transpose) }
                ?: event.fullMidiNotes.firstOrNull()?.let { foldSpokenVoiceMidi(it + config.transpose) }
                ?: return null
            return phraseCache.prepareFunction(cue, midi, event.endBeat - event.startBeat, config.bpm)
        }
        if (event.layer != PlaybackAudioLayer.CHORD || !config.rootDegreeCue.speaksRootDegree) return null
        val degree = if (config.useRelativeIonianContext) {
            event.relativeMajorRootDegree
        } else {
            event.rootDegree?.let { RelativeIonianDegree(it, event.rootDegreeAlteration) }
        } ?: return null
        val root = when (config.chordMode) {
            PlaybackChordMode.FULL -> event.fullChordRootMidiNote ?: event.rootMidiNote
            PlaybackChordMode.ROOT_ONLY -> event.rootMidiNote
        } ?: return null
        val suffix = event.spokenChordSuffix.takeIf {
            config.rootDegreeCue == PlaybackRootDegreeCue.SUNG_NUMBER_WITH_DETAILS
        }
        val spokenRoot = foldSpokenVoiceMidi(root + config.transpose + chordSpokenOctaveShift)
        val phrase = SpokenPhrase(degree, spokenRoot, suffix)
        return phraseCache.prepare(phrase, event.endBeat - event.startBeat, config.bpm)
    }

    // Prepare PCM before entering the sample loop, including events after a
    // wrap when a block crosses the loop boundary.
    /** Pre-warms voice PCM assets and stretched phrases before AudioTrack.play() starts (SR-10). */
    fun prewarmSpokenVoices() {
        if (!config.rootDegreeCue.usesVoice || config.bpm <= 0.0) return
        spokenRootDegrees.prewarmForEvents(
            timeline.events,
            config.rootDegreeCue,
            config.useRelativeIonianContext
        )
        for (event in timeline.events) {
            if (event.speaksFor(config.rootDegreeCue)) {
                prepareVoice(event)
            }
        }
    }

    private fun prepareVoicesForBlock(span: Double) {
        preparedVoices.clear()
        if (!config.rootDegreeCue.usesVoice || span <= 0.0) return
        fun prepareFrom(startIndex: Int, throughBeat: Double) {
            for (index in startIndex until timeline.events.size) {
                val event = timeline.events[index]
                if (event.startBeat > throughBeat + BEAT_EPSILON) break
                if (event.id !in preparedVoices) {
                    prepareVoice(event)?.let { preparedVoices[event.id] = it }
                }
            }
        }
        val end = beat + span
        prepareFrom(nextEventIndex, end)
        if (end >= timeline.endBeat && timeline.completionKey == null) {
            val wrappedEnd = timeline.startBeat + end - timeline.endBeat
            prepareFrom(0, wrappedEnd)
        }
    }

    private fun startSpokenNumber(event: PlaybackTimelineEvent, samples: ShortArray?, phase: Double? = null) {
        if (!event.speaksFor(config.rootDegreeCue)) return
        scheduleModeAnnouncement(event)
        val previous = spokenNumber
        if (previous != null && previous.event.id != event.id &&
            previous.event.endBeat > beat + BEAT_EPSILON &&
            previous.positionAt(beat) < previous.samples.size
        ) {
            fadingSpokenNumber = FadingSpokenNumber(previous, voiceInterruptFadeFrames, voiceInterruptFadeFrames)
        }
        spokenNumber = null
        if (samples == null || samples.isEmpty() || config.bpm <= 0.0) return
        val samplesPerBeat = SPOKEN_ROOT_DEGREE_SAMPLE_RATE * 60.0 / config.bpm
        val position = phase?.let { it * samples.size }
            ?: (beat - event.startBeat).coerceAtLeast(0.0) * samplesPerBeat
        spokenNumber = SpokenNumber(event, samples, beat, position, samplesPerBeat)
    }

    private fun scheduleModeAnnouncement(event: PlaybackTimelineEvent) {
        spokenMode = null
        if (event.layer != PlaybackAudioLayer.CHORD || config.bpm <= 0.0) return
        val next = followingModeChord(
            chordEvents,
            event,
            loops = timeline.completionKey == null,
            cue = config.rootDegreeCue,
            majorLocked = config.useRelativeIonianContext
        ) ?: return
        val name = modeAnnouncement(event.keyScale, next.keyScale, config.rootDegreeCue, majorLocked = false) ?: return
        val tonicMidi = next.keyTonicMidi?.let { spokenKeyTonicMidi(it + config.transpose) } ?: SPOKEN_KEY_LOW_MIDI
        val pitched = spokenRootDegrees.modeClip(name, tonicMidi) ?: return
        val samplesPerBeat = SPOKEN_ROOT_DEGREE_SAMPLE_RATE * 60.0 / config.bpm
        val nextStart = if (next.startBeat <= event.startBeat) event.endBeat else next.startBeat
        val window = modeAnnouncementWindow(
            event.startBeat,
            event.endBeat,
            nextStart,
            pitched.size,
            samplesPerBeat
        ) ?: return
        spokenMode = SpokenMode(pitched, window.first, window.second)
    }

    private fun PlaybackTimelineEvent.speaksFor(cue: PlaybackRootDegreeCue): Boolean = when {
        cue.speaksMelodyFunction -> {
            val words = spokenMelodyCue
            words != null && (cue != PlaybackRootDegreeCue.MELODY_CHORD_TONE || isSpokenMelodyChordTone(words))
        }
        cue.speaksRootDegree -> layer == PlaybackAudioLayer.CHORD
        else -> false
    }

    private fun sampleCubic(samples: ShortArray, position: Double): Double {
        val index = position.toInt()
        val t = position - index
        val s0 = samples.getOrElse(index - 1) { samples[index] }.toDouble()
        val s1 = samples[index].toDouble()
        val s2 = samples.getOrElse(index + 1) { 0 }.toDouble()
        val s3 = samples.getOrElse(index + 2) { 0 }.toDouble()
        val a = -0.5 * s0 + 1.5 * s1 - 1.5 * s2 + 0.5 * s3
        val b = s0 - 2.5 * s1 + 2.0 * s2 - 0.5 * s3
        val c = -0.5 * s0 + 0.5 * s2
        return ((a * t + b) * t + c) * t + s1
    }

    private fun renderSpokenNumber(beatsPerFrame: Double, silent: Boolean = false): Double {
        val voice = spokenNumber ?: return 0.0
        if (beatsPerFrame <= 0.0) return 0.0
        val framesLeft = (voice.event.endBeat - beat) / beatsPerFrame
        val position = voice.positionAt(beat)
        val index = position.toInt()
        if (framesLeft <= 0.0 || index >= voice.samples.size) return 0.0
        voice.renderedFrames++
        if (silent) return 0.0
        val sample = sampleCubic(voice.samples, position)
        val phraseFramesLeft = (voice.samples.size - position) * spokenRateScale
        val envelope = minOf(
            (voice.renderedFrames - 1) * invVoiceFadeFrames,
            framesLeft * invVoiceFadeFrames,
            phraseFramesLeft * invVoiceFadeFrames,
            1.0
        ).coerceIn(0.0, 1.0)
        return sample * INV_SHORT_MAX * envelope
    }

    private fun renderFadingSpokenNumber(silent: Boolean = false): Double {
        val fading = fadingSpokenNumber ?: return 0.0
        if (fading.remainingFrames <= 0) {
            fadingSpokenNumber = null
            return 0.0
        }
        val position = fading.voice.positionAt(beat)
        val index = position.toInt()
        if (index < 0 || index >= fading.voice.samples.size) {
            fadingSpokenNumber = null
            return 0.0
        }
        val gain = fading.remainingFrames.toDouble() / fading.totalFrames
        fading.remainingFrames--
        if (fading.remainingFrames <= 0) fadingSpokenNumber = null
        if (silent) return 0.0
        return sampleCubic(fading.voice.samples, position) * INV_SHORT_MAX * gain
    }

    private fun renderSpokenMode(beatsPerFrame: Double, silent: Boolean = false): Double {
        val voice = spokenMode ?: return 0.0
        if (beatsPerFrame <= 0.0 || config.bpm <= 0.0 || beat < voice.startBeat || beat >= voice.endBeat) return 0.0
        val samplesPerBeat = SPOKEN_ROOT_DEGREE_SAMPLE_RATE * 60.0 / config.bpm
        if (samplesPerBeat <= 0.0) return 0.0
        val position = (beat - voice.startBeat) * samplesPerBeat
        val index = position.toInt()
        if (index < 0 || index >= voice.samples.size) return 0.0
        voice.renderedFrames++
        if (silent) return 0.0
        val sample = sampleCubic(voice.samples, position)
        val framesLeft = (voice.endBeat - beat) / beatsPerFrame
        val phraseFramesLeft = (voice.samples.size - position) * spokenRateScale
        val envelope = minOf(
            (voice.renderedFrames - 1) * invVoiceFadeFrames,
            framesLeft * invVoiceFadeFrames,
            phraseFramesLeft * invVoiceFadeFrames,
            1.0
        ).coerceIn(0.0, 1.0)
        return sample * INV_SHORT_MAX * envelope
    }

    internal fun consumeSplices(): List<PlaybackSplice> {
        if (splices.isEmpty()) return emptyList()
        val copy = splices.toList()
        splices.clear()
        return copy
    }

    private fun advanceBeat(beatsPerFrame: Double, frame: Int) {
        if (beatsPerFrame <= 0.0) return
        beat += beatsPerFrame
        if (beat + BEAT_EPSILON < timeline.endBeat) return
        spokenNumber = null
        spokenMode = null
        if (timeline.completionKey == null) {
            val loopLength = timeline.endBeat - timeline.startBeat
            val overshoot = (beat - timeline.endBeat).coerceAtLeast(0.0)
            beat = timeline.startBeat + if (loopLength > 0.0) overshoot % loopLength else 0.0
            activeEvents.clear()
            nextEventIndex = timeline.events.indexOfFirst { it.startBeat >= timeline.startBeat }
                .let { if (it < 0) timeline.events.size else it }
            return
        }
        val queue = continuation
        val next = if (queue.isNullOrEmpty()) null else queue.removeFirst().also(queue::addLast)
        if (next != null) {
            spliceTo(next, (beat - timeline.endBeat).coerceAtLeast(0.0), frame)
            return
        }
        beat = timeline.endBeat
        activeEvents.clear()
        nextEventIndex = timeline.events.size
    }

    private fun spliceTo(next: QueuedSection, overshoot: Double, frame: Int) {
        timeline = next.timeline
        val loopLength = timeline.endBeat - timeline.startBeat
        val landed = timeline.startBeat + if (loopLength > 0.0) overshoot % loopLength else 0.0
        beat = landed.coerceIn(timeline.startBeat, timeline.endBeat)
        if (next.bpm > 0.0 && next.bpm != config.bpm) {
            config = config.copy(bpm = next.bpm).sanitized()
        }
        activeEvents.clear()
        spokenNumber = null
        spokenMode = null
        nextEventIndex = timeline.events.indexOfFirst { it.startBeat >= timeline.startBeat }
            .let { if (it < 0) timeline.events.size else it }
        prepareVoicesForBlock(currentBeatsPerFrame * 64.0)
        splices.add(
            PlaybackSplice(
                frame = frame + 1,
                beat = beat,
                beatsPerFrame = currentBeatsPerFrame,
                loopStart = timeline.startBeat,
                loopEnd = timeline.endBeat,
                performanceId = next.performanceId,
                timeline = timeline
            )
        )
    }

    private fun activateDueEvents(
        frameOffset: Int,
        startedEvents: MutableList<RenderedPlaybackEvent>?
    ) {
        while (nextEventIndex < timeline.events.size) {
            val event = timeline.events[nextEventIndex]
            if (event.startBeat > beat + BEAT_EPSILON) break
            nextEventIndex++
            if (beat < event.endBeat) {
                startSpokenNumber(event, preparedVoices[event.id])
                createActiveEvent(event, fadeIn = false)?.let { active ->
                    activeEvents.add(active)
                    startedEvents?.add(RenderedPlaybackEvent(event.id, frameOffset))
                }
            }
        }
    }

    private fun activateEventsAtPosition(fadeIn: Boolean) {
        timeline.events
            .filter { event -> event.startBeat <= beat && beat < event.endBeat }
            .forEach { event ->
                startSpokenNumber(event, prepareVoice(event))
                createActiveEvent(event, fadeIn)?.let(activeEvents::add)
            }
    }

    private fun createActiveEvent(event: PlaybackTimelineEvent, fadeIn: Boolean): ActiveEvent? {
        val isChord = event.layer == PlaybackAudioLayer.CHORD
        val root = event.rootMidiNote?.takeIf { it > 0 }
        val pulseRoot = isChord && config.rootDegreeCue.pulsesRoots
        val midiNotes = if (isChord && (pulseRoot || config.chordMode == PlaybackChordMode.ROOT_ONLY)) {
            listOfNotNull(root)
        } else {
            event.fullMidiNotes.filter { it > 0 }
        }
        if (midiNotes.isEmpty()) return null

        fun voices(notes: List<Int>): Array<SynthVoice> = Array(notes.size) { index ->
            val transposed = notes[index] + config.transpose
            val frequency = 440.0 * Math.pow(2.0, (transposed - 69) / 12.0)
            SynthVoice(frequency, config.waveform, sampleRate)
        }

        val pulseCount = when (config.rootDegreeCue) {
            PlaybackRootDegreeCue.ROOT_PULSES -> event.rootDegree?.takeIf { it in 1..7 } ?: 0
            PlaybackRootDegreeCue.HARMONIC_DISTANCE -> {
                val distance = event.harmonicPulseCount(config.useRelativeIonianContext)
                if (distance <= 0) 0 else distance + 1
            }
            else -> 0
        }
        val perChord = config.rootDegreeCue == PlaybackRootDegreeCue.ROOT_PULSES
        val pulsing = when (config.rootDegreeCue) {
            PlaybackRootDegreeCue.ROOT_PULSES -> pulseCount > 1
            PlaybackRootDegreeCue.HARMONIC_DISTANCE -> pulseCount >= 1
            else -> false
        }
        val (oscillators, rootPulses) = if (pulseRoot && pulsing) {
            // Separate voices retrigger decaying instruments on every pulse.
            val total = if (perChord) {
                pulseCount
            } else {
                Math.ceil((event.endBeat - event.startBeat) * pulseCount - BEAT_EPSILON)
                    .toInt().coerceAtLeast(1)
            }
            emptyArray<SynthVoice>() to Array(total) { voices(midiNotes) }
        } else {
            voices(midiNotes) to emptyArray()
        }
        return ActiveEvent(
            event = event,
            oscillators = oscillators,
            rootPulses = rootPulses,
            pulsesPerBeat = pulseCount,
            pulsesPerChord = perChord,
            arpeggiateCycles = if (isChord && oscillators.size > 1) config.arpeggiateCycles else 0.0,
            transitionGain = if (fadeIn) 0.0 else 1.0,
            transitionFramesRemaining = if (fadeIn) crossfadeFrames else 0,
            transitionStep = if (fadeIn) 1.0 / crossfadeFrames else 0.0
        )
    }

    private fun PlaybackConfig.sanitized(): PlaybackConfig = copy(
        bpm = bpm.coerceAtLeast(0.0),
        melodyGain = melodyGain.coerceIn(0f, 1f),
        chordGain = chordGain.coerceIn(0f, 1f),
        voiceVolume = voiceVolume.coerceIn(0f, 1f),
        arpeggiateCycles = if (rootDegreeCue.pulsesRoots) {
            0.0
        } else {
            arpeggiateCycles.coerceIn(0.0, 4.0)
        }
    )

    companion object {
        const val SAMPLE_RATE = 44_100
        private const val NOTE_GAIN = 0.15
        private const val ATTACK_FRAMES = 200
        private const val RELEASE_FRAMES = 1_000.0
        private const val BEAT_EPSILON = 1e-9
    }
}

internal interface PlaybackAudioSink {
    val playbackHeadFrames: Long
    val underrunCount: Int
    fun setBufferSizeInFrames(frames: Int): Int
    fun write(samples: ShortArray, offset: Int, size: Int): Int
    fun play()
    fun pause()
    fun flush()
    fun release()
}

private class AndroidPlaybackAudioSink(private val track: AudioTrack) : PlaybackAudioSink {
    override val playbackHeadFrames: Long
        get() = track.playbackHeadPosition.toLong() and 0xffff_ffffL
    override val underrunCount: Int get() = track.underrunCount
    override fun setBufferSizeInFrames(frames: Int): Int = track.setBufferSizeInFrames(frames)
    override fun write(samples: ShortArray, offset: Int, size: Int): Int =
        track.write(samples, offset, size, AudioTrack.WRITE_BLOCKING)
    override fun play() = track.play()
    override fun pause() = track.pause()
    override fun flush() = track.flush()
    override fun release() = track.release()
}

internal class PlaybackEngine(
    initialConfig: PlaybackConfig,
    private val sampleRate: Int = AppAudioOutput.sampleRate,
    private val spokenRootDegrees: SpokenRootDegreeClips = SpokenRootDegreeClips(),
    private val mutableState: MutableStateFlow<PlaybackState> = MutableStateFlow(PlaybackState()),
    private val sinkFactory: (capacityFrames: Int) -> PlaybackAudioSink = { capacityFrames ->
        createAndroidSink(capacityFrames, sampleRate)
    }
) {
    private sealed interface Command {
        data class Load(
            val timeline: PlaybackTimeline,
            val continuePlaying: Boolean,
            val revision: Long,
            val performanceId: String?
        ) : Command
        data class Play(val revision: Long) : Command
        data class Pause(val revision: Long) : Command
        data class Seek(val beat: Double, val resume: Boolean, val revision: Long) : Command
        data class Reset(val revision: Long) : Command
        data class UpdateCompletion(val timeline: PlaybackTimeline) : Command
        data class SetContinuation(
            val afterPerformanceId: String,
            val sections: List<QueuedSection>
        ) : Command
        data object ConfigChanged : Command
        data object Release : Command
    }

    private data class ClockSegment(
        val startFrame: Long,
        val startBeat: Double,
        val beatsPerFrame: Double,
        val loopStart: Double,
        val loopEnd: Double,
        /** Section heard from [startFrame]; a song-mode splice is written ahead of the head. */
        val performanceId: String?
    )

    private class AudioWriteException(val code: Int) : Exception("AudioTrack write failed: $code")

    private val sharedPhraseCache = SpokenPhraseCache(spokenRootDegrees)
    private val latestConfig = AtomicReference(initialConfig)
    private val latestTimeline = AtomicReference<PlaybackTimeline?>(null)
    private val configSignalQueued = AtomicBoolean(false)
    // Updated on the calling thread before transport commands are queued. UI gestures
    // must not infer intent from StateFlow, whose phase necessarily trails the command
    // queue while the audio worker finishes a blocking write.
    private val playbackRequested = AtomicBoolean(false)
    private val playingPerformanceId = AtomicReference<String?>(null)
    private val transportRevision = AtomicLong(0L)
    private val commands = LinkedBlockingQueue<Command>()
    private val released = AtomicBoolean(false)
    val state: StateFlow<PlaybackState> = mutableState.asStateFlow()

    @Volatile private var playheadVisible = true
    @Volatile private var playheadIntervalNanos = VISIBLE_PLAYHEAD_INTERVAL_NANOS

    /**
     * Paces playhead-only updates to what is drawn: often enough for the on-screen
     * timeline (which projects between samples), rarely while nothing shows it.
     * Phase, section, completion and error changes are always published at once.
     */
    fun setPlayheadVisible(visible: Boolean) {
        playheadVisible = visible
        playheadIntervalNanos = if (visible) VISIBLE_PLAYHEAD_INTERVAL_NANOS else HIDDEN_PLAYHEAD_INTERVAL_NANOS
    }

    private val worker = thread(start = true, name = "PlaybackAudio") {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        runWorker()
    }

    /**
     * Whether the transport is meant to be sounding right now. Reads the intent recorded
     * by the last transport command instead of the published phase, which trails the
     * command queue, so a caller that must preserve the transport across a reload sees
     * the state the user last asked for rather than the one the worker has caught up to.
     */
    val isPlaybackRequested: Boolean get() = playbackRequested.get()

    fun isCurrentCompletion(state: PlaybackState): Boolean =
        state.phase == PlaybackPhase.COMPLETED && state.transportRevision == transportRevision.get() &&
            state.completionKey == latestTimeline.get()?.completionKey

    /**
     * Switches Loop/Song behavior on the performance already loaded.
     * Returns false when [newTimeline] is different music and the caller must [load] it.
     * Does not move the playhead or change whether playback was requested.
     */
    fun updateCompletion(newTimeline: PlaybackTimeline): Boolean {
        val current = latestTimeline.get() ?: return false
        if (!current.samePerformanceAs(newTimeline)) return false
        if (current.completionKey == newTimeline.completionKey) return true
        latestTimeline.set(newTimeline)
        offer(Command.UpdateCompletion(newTimeline))
        return true
    }

    /** The audio thread already crossed into this timeline. Do not flush the track. */
    fun adoptIfPlaying(timeline: PlaybackTimeline): Boolean {
        if (!playbackRequested.get()) return false
        val current = latestTimeline.get() ?: return false
        if (!current.samePerformanceAs(timeline)) return false
        if (current.completionKey != timeline.completionKey) return updateCompletion(timeline)
        return true
    }

    fun setSectionContinuation(afterPerformanceId: String, sections: List<QueuedSection>) {
        offer(Command.SetContinuation(afterPerformanceId, sections))
    }

    fun load(timeline: PlaybackTimeline, continuePlaying: Boolean, performanceId: String? = null) {
        val revision = transportRevision.incrementAndGet()
        latestTimeline.set(timeline)
        playingPerformanceId.set(performanceId)
        playbackRequested.set(continuePlaying)
        mutableState.value = mutableState.value.copy(
            beat = timeline.startBeat,
            error = null,
            performanceId = performanceId
        )
        offer(Command.Load(timeline, continuePlaying, revision, performanceId))
    }

    fun play() {
        val revision = transportRevision.incrementAndGet()
        playbackRequested.set(true)
        offer(Command.Play(revision))
    }

    fun pause() {
        val revision = transportRevision.incrementAndGet()
        playbackRequested.set(false)
        offer(Command.Pause(revision))
    }

    /** Invalidates queued resume/load work while preserving the audible beat. */
    fun pauseForLifecycle() {
        pause()
    }

    /** Pauses immediately and returns whether this scrub session should resume. */
    fun pauseForScrub(): Boolean {
        val revision = transportRevision.incrementAndGet()
        val resumeAfterScrub = playbackRequested.getAndSet(false)
        offer(Command.Pause(revision))
        return resumeAfterScrub
    }

    fun seek(beat: Double, resume: Boolean) {
        val revision = transportRevision.incrementAndGet()
        val timeline = latestTimeline.get()
        val boundedBeat = timeline?.let { beat.coerceIn(it.startBeat, it.endBeat) } ?: beat
        playbackRequested.set(resume)
        mutableState.value = mutableState.value.copy(
            beat = boundedBeat,
            error = null
        )
        offer(Command.Seek(boundedBeat, resume, revision))
    }

    fun reset() {
        val revision = transportRevision.incrementAndGet()
        playbackRequested.set(false)
        val startBeat = latestTimeline.get()?.startBeat ?: 1.0
        mutableState.value = mutableState.value.copy(
            beat = startBeat,
            error = null
        )
        offer(Command.Reset(revision))
    }

    fun updateConfig(config: PlaybackConfig) {
        latestConfig.set(config)
        if (configSignalQueued.compareAndSet(false, true)) offer(Command.ConfigChanged)
    }

    fun release() {
        if (released.compareAndSet(false, true)) {
            playbackRequested.set(false)
            commands.offer(Command.Release)
            worker.interrupt()
            try {
                worker.join(RELEASE_JOIN_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun offer(command: Command) {
        if (!released.get()) commands.offer(command)
    }

    @Suppress("LongMethod")
    private fun runWorker() {
        var timeline: PlaybackTimeline? = null
        var renderer: PlaybackPcmRenderer? = null
        var sink: PlaybackAudioSink? = null
        var playRequested = false
        var sinkStarted = false
        var lastPlayheadPublishNanos = 0L
        var running = true
        var targetBufferFrames = framesForMs(INITIAL_BUFFER_MS)
        val capacityFrames = framesForMs(MAX_BUFFER_MS)
        var lastUnderrunCount = 0
        var totalFramesWritten = 0L
        var headOriginRaw = 0L
        var lastRawHead = 0L
        var headWraps = 0L
        var deadObjectRecoveries = 0
        var activeTransportRevision = 0L
        var performanceId: String? = null
        val continuation = ArrayDeque<QueuedSection>()
        val clockSegments = ArrayDeque<ClockSegment>()
        val visibleBlockFrames = (sampleRate * BLOCK_DURATION_MS / 1_000)
            .coerceIn(MIN_BLOCK_FRAMES, MAX_VISIBLE_BLOCK_FRAMES)
        val hiddenBlockFrames = (visibleBlockFrames * 2)
            .coerceAtMost(targetBufferFrames / 2)
            .coerceAtLeast(visibleBlockFrames)
        val block = ShortArray(hiddenBlockFrames)

        fun resetClock() {
            totalFramesWritten = 0L
            headOriginRaw = sink?.playbackHeadFrames ?: 0L
            lastRawHead = headOriginRaw
            headWraps = 0L
            clockSegments.clear()
        }

        fun unwrappedPlaybackHead(): Long {
            val raw = sink?.playbackHeadFrames ?: 0L
            if (raw < lastRawHead && lastRawHead - raw > 0x7fff_ffffL) headWraps++
            lastRawHead = raw
            return (raw + (headWraps shl 32) - headOriginRaw).coerceAtLeast(0L)
        }

        fun audibleBeat(): Double {
            val activeTimeline = timeline ?: return 1.0
            if (!sinkStarted || clockSegments.isEmpty()) {
                clockSegments.firstOrNull()?.let { return it.startBeat }
                return renderer?.currentBeat?.coerceIn(activeTimeline.startBeat, activeTimeline.endBeat)
                    ?: activeTimeline.startBeat
            }
            val head = unwrappedPlaybackHead()
            while (clockSegments.size > 1) {
                val iterator = clockSegments.iterator()
                iterator.next()
                val second = iterator.next()
                if (second.startFrame <= head) clockSegments.removeFirst() else break
            }
            val segment = clockSegments.firstOrNull() ?: return activeTimeline.startBeat
            val loopLength = segment.loopEnd - segment.loopStart
            if (loopLength <= 0.0) return segment.loopStart
            val advanced = (head - segment.startFrame).coerceAtLeast(0L) * segment.beatsPerFrame
            return if (activeTimeline.completionKey != null) (segment.startBeat + advanced).coerceAtMost(segment.loopEnd)
            else segment.loopStart + ((segment.startBeat - segment.loopStart + advanced) % loopLength)
        }

        fun publish(
            phase: PlaybackPhase,
            error: String? = null,
            underrunCountOverride: Int? = null
        ) {
            // A newer UI transport command may already have published its target beat.
            // Never let completion of an older pause/seek overwrite that position.
            if (activeTransportRevision < transportRevision.get()) return
            val previous = mutableState.value
            val now = System.nanoTime()
            // Fast-path: when only the playhead can advance and no section splice is pending,
            // skip JNI playbackHeadPosition / underrunCount calls and PlaybackState allocation.
            if (
                phase == PlaybackPhase.PLAYING &&
                error == null &&
                previous.phase == PlaybackPhase.PLAYING &&
                previous.error == null &&
                previous.completionKey == null &&
                previous.transportRevision == activeTransportRevision &&
                clockSegments.size <= 1 &&
                previous.performanceId == (clockSegments.firstOrNull()?.performanceId ?: performanceId) &&
                now - lastPlayheadPublishNanos < playheadIntervalNanos
            ) {
                return
            }
            val beat = audibleBeat()
            // audibleBeat() dropped segments the head has passed, so the first one is
            // the section being heard. Publishing the rendered-ahead section instead
            // would pair the next section's id with the previous section's beat.
            val heardPerformanceId = clockSegments.firstOrNull()?.performanceId ?: performanceId
            val completionKey = if (phase == PlaybackPhase.COMPLETED) timeline?.completionKey else null
            val playheadOnly = phase == PlaybackPhase.PLAYING && error == null &&
                previous.phase == phase && previous.error == null &&
                previous.completionKey == completionKey &&
                previous.transportRevision == activeTransportRevision &&
                previous.performanceId == heardPerformanceId
            if (playheadOnly && now - lastPlayheadPublishNanos < playheadIntervalNanos) return
            val next = PlaybackState(
                phase = phase,
                beat = beat,
                underrunCount = underrunCountOverride ?: sink?.underrunCount ?: lastUnderrunCount,
                error = error,
                completionKey = completionKey,
                transportRevision = activeTransportRevision,
                performanceId = heardPerformanceId
            )
            lastPlayheadPublishNanos = now
            mutableState.value = next
        }

        fun closeSink() {
            try {
                sink?.pause()
                sink?.flush()
                sink?.release()
            } catch (_: Exception) {
            }
            sink = null
            sinkStarted = false
            resetClock()
        }

        /**
         * The renderer may already be inside the next section while the head still
         * plays the previous one. Re-anchoring that heard beat onto the next
         * section's timeline would clamp it to the wrong place (often its end), so a
         * pending splice restarts from the top of the section the renderer is in.
         */
        fun reanchorBeat(heardBeat: Double): Double {
            val heard = clockSegments.firstOrNull()?.performanceId ?: return heardBeat
            val active = timeline ?: return heardBeat
            return if (heard != performanceId) active.startBeat else heardBeat
        }

        fun pauseAndReanchor(): Double {
            val anchoredBeat = reanchorBeat(audibleBeat())
            try {
                sink?.pause()
                sink?.flush()
            } catch (_: Exception) {
            }
            sinkStarted = false
            renderer?.seek(anchoredBeat, preserveVoiceProgress = true)
            resetClock()
            return anchoredBeat
        }

        fun ensureSink() {
            if (sink == null) {
                sink = sinkFactory(capacityFrames).also { created ->
                    val actual = created.setBufferSizeInFrames(targetBufferFrames)
                    if (actual > 0) targetBufferFrames = actual.coerceAtMost(capacityFrames)
                    lastUnderrunCount = created.underrunCount
                }
            }
        }

        fun writeFully(samples: ShortArray, count: Int) {
            var offset = 0
            var stalledWrites = 0
            while (offset < count) {
                val written = sink?.write(samples, offset, count - offset)
                    ?: throw AudioWriteException(AudioTrack.ERROR_DEAD_OBJECT)
                if (written < 0) throw AudioWriteException(written)
                if (written == 0) {
                    // A blocking write returns 0 instead of waiting when the track is not
                    // playing and its buffer is full: priming asked for more than the
                    // track holds, or the system paused it. Starting it lets the write
                    // drain; only a track that still accepts nothing is a failure.
                    if (++stalledWrites > MAX_STALLED_WRITES) throw AudioWriteException(written)
                    sink?.play()
                    sinkStarted = true
                    continue
                }
                stalledWrites = 0
                offset += written
            }
        }

        fun renderAndWrite(activeRenderer: PlaybackPcmRenderer, count: Int) {
            val blockStartBeat = activeRenderer.currentBeat
            val beatsPerFrame = activeRenderer.currentBeatsPerFrame
            val previousSegment = clockSegments.peekLast()
            if (previousSegment == null || previousSegment.beatsPerFrame != beatsPerFrame) {
                clockSegments.addLast(
                    ClockSegment(
                        startFrame = totalFramesWritten,
                        startBeat = blockStartBeat,
                        beatsPerFrame = beatsPerFrame,
                        loopStart = timeline!!.startBeat,
                        loopEnd = timeline!!.endBeat,
                        performanceId = performanceId
                    )
                )
            }
            activeRenderer.renderAudioInto(block, count)
            for (splice in activeRenderer.consumeSplices()) {
                timeline = splice.timeline
                performanceId = splice.performanceId
                latestTimeline.set(splice.timeline)
                playingPerformanceId.set(splice.performanceId)
                clockSegments.addLast(
                    ClockSegment(
                        startFrame = totalFramesWritten + splice.frame,
                        startBeat = splice.beat,
                        beatsPerFrame = splice.beatsPerFrame,
                        loopStart = splice.loopStart,
                        loopEnd = splice.loopEnd,
                        performanceId = splice.performanceId
                    )
                )
            }
            writeFully(block, count)
            totalFramesWritten += count
            while (clockSegments.size > MAX_CLOCK_SEGMENTS) clockSegments.removeFirst()
        }

        fun prime(activeRenderer: PlaybackPcmRenderer): Boolean {
            publish(PlaybackPhase.BUFFERING)
            activeRenderer.prewarmSpokenVoices()
            val primeStartBeat = activeRenderer.currentBeat
            var primed = 0
            while (primed < targetBufferFrames) {
                val count = minOf(visibleBlockFrames, targetBufferFrames - primed)
                renderAndWrite(activeRenderer, count)
                primed += count
            }
            if (commands.isNotEmpty()) {
                try {
                    // writeFully() may have started a track whose buffer filled early.
                    if (sinkStarted) sink?.pause()
                    sink?.flush()
                } catch (_: Exception) {
                }
                sinkStarted = false
                activeRenderer.seek(reanchorBeat(primeStartBeat), preserveVoiceProgress = true)
                resetClock()
                return false
            }
            sink?.play()
            sinkStarted = true
            publish(PlaybackPhase.PLAYING)
            return true
        }

        fun handle(command: Command) {
            when (command) {
                is Command.Load -> activeTransportRevision = command.revision
                is Command.Play -> activeTransportRevision = command.revision
                is Command.Pause -> activeTransportRevision = command.revision
                is Command.Seek -> activeTransportRevision = command.revision
                is Command.Reset -> activeTransportRevision = command.revision
                is Command.UpdateCompletion, is Command.SetContinuation, Command.ConfigChanged, Command.Release -> Unit
            }
            when (command) {
                is Command.Load -> {
                    performanceId = command.performanceId
                    latestTimeline.set(command.timeline)
                    playingPerformanceId.set(command.performanceId)
                    continuation.clear()
                    pauseAndReanchor()
                    timeline = command.timeline
                    renderer = PlaybackPcmRenderer(
                        command.timeline,
                        latestConfig.get(),
                        sampleRate,
                        spokenRootDegrees,
                        sharedPhraseCache
                    ).also { created -> created.continuation = continuation }
                    playRequested = command.continuePlaying
                    deadObjectRecoveries = 0
                    publish(
                        if (playRequested && latestConfig.get().bpm > 0.0) {
                            PlaybackPhase.BUFFERING
                        } else {
                            PlaybackPhase.STOPPED
                        }
                    )
                }

                is Command.Play -> {
                    if (renderer?.finished == true) {
                        pauseAndReanchor()
                        renderer?.seek(timeline!!.startBeat)
                    }
                    playRequested = true
                    publish(
                        if (latestConfig.get().bpm > 0.0) PlaybackPhase.BUFFERING
                        else PlaybackPhase.PAUSED
                    )
                }

                is Command.Pause -> {
                    playRequested = false
                    pauseAndReanchor()
                    publish(PlaybackPhase.PAUSED)
                }

                is Command.Seek -> {
                    pauseAndReanchor()
                    renderer?.seek(command.beat)
                    playRequested = command.resume
                    publish(
                        if (playRequested && latestConfig.get().bpm > 0.0) {
                            PlaybackPhase.BUFFERING
                        } else {
                            PlaybackPhase.PAUSED
                        }
                    )
                }

                is Command.Reset -> {
                    playRequested = false
                    pauseAndReanchor()
                    renderer?.seek(timeline?.startBeat ?: 1.0)
                    publish(PlaybackPhase.STOPPED)
                }

                is Command.UpdateCompletion -> {
                    // Capture the heard beat before the completion key changes, or a loop
                    // that has already wrapped would clamp to the end on the next read.
                    val preservedBeat = audibleBeat()
                    timeline = command.timeline
                    val activeRenderer = renderer
                    activeRenderer?.replaceTimeline(command.timeline)
                    if (sinkStarted && activeRenderer != null) {
                        clockSegments.clear()
                        clockSegments.addLast(
                            ClockSegment(
                                startFrame = unwrappedPlaybackHead(),
                                startBeat = preservedBeat,
                                beatsPerFrame = activeRenderer.currentBeatsPerFrame,
                                loopStart = command.timeline.startBeat,
                                loopEnd = command.timeline.endBeat,
                                performanceId = performanceId
                            )
                        )
                    }
                }

                is Command.SetContinuation -> {
                    if (command.afterPerformanceId == performanceId) {
                        continuation.clear()
                        continuation.addAll(command.sections)
                        renderer?.continuation = continuation
                    }
                }

                Command.ConfigChanged -> {
                    configSignalQueued.set(false)
                    val updated = latestConfig.get()
                    if (updated.bpm <= 0.0 && sinkStarted) pauseAndReanchor()
                    renderer?.updateConfig(updated)
                    if (playRequested && updated.bpm <= 0.0) {
                        publish(PlaybackPhase.PAUSED)
                    }
                }

                Command.Release -> running = false
            }
        }

        try {
            while (running) {
                var command = commands.poll()
                if (command == null && (!playRequested || latestConfig.get().bpm <= 0.0 || renderer == null)) {
                    try {
                        command = commands.take()
                    } catch (_: InterruptedException) {
                        command = commands.poll()
                    }
                }
                while (command != null) {
                    handle(command)
                    if (!running) break
                    command = commands.poll()
                }
                if (!running) break

                val activeRenderer = renderer
                if (!playRequested || latestConfig.get().bpm <= 0.0 || activeRenderer == null) continue

                try {
                    ensureSink()
                    if (!sinkStarted && !prime(activeRenderer)) continue
                    if (activeRenderer.finished) {
                        // Drain the already-written final block before signalling completion.
                        // Poll commands while draining so pause/seek/load can invalidate it.
                        if (unwrappedPlaybackHead() >= totalFramesWritten &&
                            activeTransportRevision == transportRevision.get()) {
                            playRequested = false
                            playbackRequested.set(false)
                            sink?.pause()
                            publish(PlaybackPhase.COMPLETED)
                        } else {
                            commands.poll(5, java.util.concurrent.TimeUnit.MILLISECONDS)?.let(::handle)
                        }
                        continue
                    }
                    val renderCount = if (playheadVisible) visibleBlockFrames else hiddenBlockFrames
                    renderAndWrite(activeRenderer, renderCount)
                    deadObjectRecoveries = 0

                    val underruns = sink?.underrunCount ?: lastUnderrunCount
                    if (underruns > lastUnderrunCount && targetBufferFrames < capacityFrames) {
                        targetBufferFrames = minOf(
                            capacityFrames,
                            targetBufferFrames + framesForMs(BUFFER_GROWTH_MS)
                        )
                        // The track may grant less than asked. Priming fills exactly this
                        // many frames into a stopped track, so it must be what the track holds.
                        val granted = sink?.setBufferSizeInFrames(targetBufferFrames) ?: 0
                        if (granted > 0) targetBufferFrames = granted.coerceAtMost(capacityFrames)
                        Log.w(TAG, "Playback audio underrun; growing buffer to $targetBufferFrames frames")
                    }
                    lastUnderrunCount = underruns
                    publish(PlaybackPhase.PLAYING, underrunCountOverride = underruns)
                } catch (writeError: AudioWriteException) {
                    val canRecover = writeError.code == AudioTrack.ERROR_DEAD_OBJECT && deadObjectRecoveries < 1
                    val restartBeat = reanchorBeat(audibleBeat())
                    closeSink()
                    activeRenderer.seek(restartBeat)
                    if (canRecover) {
                        deadObjectRecoveries++
                        Log.w(TAG, "Recreating dead playback AudioTrack at beat $restartBeat")
                    } else {
                        playRequested = false
                        playbackRequested.set(false)
                        val message = "Playback audio write failed (${writeError.code})"
                        Log.e(TAG, message)
                        publish(PlaybackPhase.ERROR, message)
                    }
                } catch (error: Exception) {
                    playRequested = false
                    playbackRequested.set(false)
                    closeSink()
                    val message = error.message ?: "Playback audio initialization failed"
                    Log.e(TAG, message, error)
                    publish(PlaybackPhase.ERROR, message)
                }
            }
        } finally {
            closeSink()
        }
    }

    private fun framesForMs(milliseconds: Int): Int =
        (sampleRate.toLong() * milliseconds / 1_000L).toInt().coerceAtLeast(MIN_BLOCK_FRAMES)

    companion object {
        private const val TAG = "PlaybackEngine"
        private const val MIN_BLOCK_FRAMES = 256
        private const val MAX_VISIBLE_BLOCK_FRAMES = 1024
        /** ~21 ms per render block (~47 wakeups/sec at 48 kHz vs 187.5/sec at 256 frames). */
        private const val BLOCK_DURATION_MS = 21
        private const val INITIAL_BUFFER_MS = 80
        private const val BUFFER_GROWTH_MS = 40
        private const val MAX_BUFFER_MS = 200
        private const val MAX_CLOCK_SEGMENTS = 512
        private const val MAX_STALLED_WRITES = 3
        /** About 60 samples a second; the timeline projects smoothly between them. */
        private const val VISIBLE_PLAYHEAD_INTERVAL_NANOS = 16_000_000L
        /** About 4 a second while hidden; nothing draws the playhead then. */
        private const val HIDDEN_PLAYHEAD_INTERVAL_NANOS = 250_000_000L
        private const val RELEASE_JOIN_MS = 1_000L

        private fun createAndroidSink(capacityFrames: Int, sampleRate: Int): PlaybackAudioSink {
            val minBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(minBytes > 0) { "AudioTrack reported invalid minimum buffer: $minBytes" }
            val capacityBytes = max(minBytes, capacityFrames * Short.SIZE_BYTES)
            val track = AudioTrack.Builder()
                // Same session as the card previews: one effect chain for the whole app.
                .setSessionId(AppAudioOutput.sessionId)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(capacityBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            check(track.state == AudioTrack.STATE_INITIALIZED) { "Playback AudioTrack failed to initialize" }
            return AndroidPlaybackAudioSink(track)
        }
    }
}

internal fun buildPlaybackTimeline(
    section: ExtractedSection,
    melody: List<MelodyNote>,
    endBeat: Double,
    songIonianKey: KeyInfo? = null
): PlaybackTimeline {
    var nextId = 1L
    val relativeMajorKey = songIonianKey ?: relativeIonianKey(section.getKeys().keyAtBeat(1.0))
    val events = buildList {
        melody.forEach { note ->
            val noteEnd = note.beat + note.duration
            if (!note.isRest && note.duration > 0.0 && noteEnd > 1.0) {
                val key = section.getKeyAtBeat(note.beat)
                val midi = MusicTheory.getMidiNote(note.sd, note.octave, key)
                if (midi > 0) {
                    add(
                        PlaybackTimelineEvent(
                            id = nextId++,
                            startBeat = note.beat.coerceAtLeast(1.0),
                            endBeat = noteEnd.coerceAtMost(endBeat),
                            layer = PlaybackAudioLayer.MELODY,
                            fullMidiNotes = intArrayOf(midi)
                        )
                    )
                }
            }
        }
        section.chords.forEach { chord ->
            val beat = normalizePlaybackBeat(
                (chord["beat"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
            )
            val duration = (chord["duration"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
            val chordEnd = beat + duration
            val isRest = (chord["isRest"] as? JsonPrimitive)?.booleanOrNull == true ||
                (chord["rest"] as? JsonPrimitive)?.booleanOrNull == true
            if (!isRest && duration > 0.0 && chordEnd > 1.0) {
                val key = section.getKeyAtBeat(beat)
                val voicing = ChordVoicing.build(chord, key)
                val fullNotes = voicing?.tones.orEmpty().map { it.midi }.filter { it > 0 }.toIntArray()
                val resolvedRoot = ChordInterpreter.resolveChordRoot(chord, key)
                val root = resolvedRoot?.simpleModePitch?.toAudioNoteNumber()
                val rootDegree = resolvedRoot?.let { degreeInKey(it.pitch, key) }
                if (fullNotes.isNotEmpty() || root != null) {
                    add(
                        PlaybackTimelineEvent(
                            id = nextId++,
                            startBeat = beat.coerceAtLeast(1.0),
                            endBeat = chordEnd.coerceAtMost(endBeat),
                            layer = PlaybackAudioLayer.CHORD,
                            fullMidiNotes = fullNotes,
                            rootMidiNote = root,
                            rootDegree = rootDegree?.degree,
                            rootDegreeAlteration = rootDegree?.alteration ?: 0,
                            fullChordRootMidiNote = voicing?.tones?.firstOrNull { it.degree == 1 }?.midi,
                            spokenChordSuffix = spokenSuffixForChord(chord, ChordInterpreter.getRomanSymbol(chord, key), voicing),
                            relativeMajorRootDegree = resolvedRoot?.let { degreeInKey(it.pitch, relativeMajorKey) },
                            fifthsFromKeyTonic = root?.let {
                                circleOfFifthsDistance(tonicPitchClass(key), Math.floorMod(it, 12))
                            } ?: 0,
                            fifthsFromMajorTonic = root?.let {
                                circleOfFifthsDistance(tonicPitchClass(relativeMajorKey), Math.floorMod(it, 12))
                            } ?: 0,
                            keyScale = key.scale,
                            keyTonicMidi = MusicTheory.getMidiNote("1", 0, key)
                        )
                    )
                }
            }
        }
    }.filter { it.endBeat > it.startBeat }
        .sortedWith(compareBy<PlaybackTimelineEvent> { it.startBeat }.thenBy { it.id })

    return PlaybackTimeline(
        endBeat = endBeat,
        events = annotateMelodyVoiceCues(section, melody, events)
    )
}
