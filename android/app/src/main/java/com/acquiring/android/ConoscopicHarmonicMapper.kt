package com.acquiring.android

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

internal data class ConoscopicChordSnapshot(
    val startBeat: Double,
    val endBeat: Double,
    val key: KeyInfo,
    val relativeIonianKey: KeyInfo,
    val romanDisplay: RomanNumeralDisplay,
    val relativeIonianRomanDisplay: RomanNumeralDisplay,
    val fullMidiNotes: IntArray,
    val rootMidiNote: Int?,
    val bassMidiNote: Int?,
    val signedFifthsFromKey: Int,
    val signedFifthsFromMajor: Int,
    val inversion: Int,
    val hasPedal: Boolean,
    val opticHalfAngleDeg: Float,
    val opticSign: Float,
    val birefringence: Float,
    val cutTiltDeg: Float,
    val cutAzimuthRad: Float
)

internal data class ConoscopicMelodySnapshot(
    val startBeat: Double,
    val endBeat: Double,
    val midiNote: Int
)

internal class ConoscopicSectionData(
    val chords: List<ConoscopicChordSnapshot>,
    val melodyNotes: List<ConoscopicMelodySnapshot>,
    val openingKey: KeyInfo
) {
    fun chordAtBeat(beat: Double): ConoscopicChordSnapshot? {
        val idx = lastChordIndexAtOrBefore(beat)
        for (i in idx downTo 0) {
            val chord = chords[i]
            if (beat < chord.endBeat) return chord
        }
        return null
    }

    fun melodyAtBeat(beat: Double): ConoscopicMelodySnapshot? {
        val idx = lastMelodyIndexAtOrBefore(beat)
        for (i in idx downTo 0) {
            val note = melodyNotes[i]
            if (beat < note.endBeat) return note
        }
        return null
    }

    private fun lastChordIndexAtOrBefore(beat: Double): Int {
        var low = 0
        var high = chords.lastIndex
        var best = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (chords[mid].startBeat <= beat) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best
    }

    private fun lastMelodyIndexAtOrBefore(beat: Double): Int {
        var low = 0
        var high = melodyNotes.lastIndex
        var best = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (melodyNotes[mid].startBeat <= beat) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best
    }
}

internal data class ConoscopicVisualPreferences(
    val frequencyMode: ConoscopicFrequencyMode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
    val compensator: ConoscopicCompensator = ConoscopicCompensator.OFF,
    val parallelPolars: Boolean = false,
    val includeMelody: Boolean = true,
    val showCrosshairs: Boolean = true,
    val showHud: Boolean = true
)

internal data class ConoscopicHarmonicFrame(
    val opticalState: ConoscopicOpticalState,
    val activeChord: ConoscopicChordSnapshot?,
    val activeMelody: ConoscopicMelodySnapshot?,
    val activeRomanDisplay: RomanNumeralDisplay?,
    val stageAngleDeg: Float,
    val opticAxialAngle2VDeg: Float,
    val birefringence: Float,
    val opticSign: Float,
    val cutTiltDeg: Float
)

internal object ConoscopicHarmonicMapper {
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()

    /**
     * Signed distance along the circle of fifths in `[-6, +6]`:
     * `+1` = V (dominant), `-1` = IV (subdominant), `+2` = II, `-2` = bVII, etc.
     */
    fun signedFifthsDistance(fromPitchClass: Int, toPitchClass: Int): Int {
        val raw = Math.floorMod(
            (Math.floorMod(toPitchClass, 12) - Math.floorMod(fromPitchClass, 12)) * 7,
            12
        )
        return if (raw > 6) raw - 12 else raw
    }

    /**
     * Precomputes all chord and melody harmonic descriptors for [section] once so the
     * per-frame visualizer loop performs zero JSON parsing or chord interpretation.
     */
    fun buildSectionData(
        section: ExtractedSection,
        melody: List<MelodyNote>,
        songIonianKey: KeyInfo? = null
    ): ConoscopicSectionData {
        val keys = section.getKeys()
        val openingKey = keys.keyAtBeat(1.0)
        val ionianContextKey = songIonianKey ?: relativeIonianKey(openingKey)

        val chordSnapshots = buildList {
            section.chords.forEach { chord ->
                val isRest = (chord["isRest"] as? JsonPrimitive)?.booleanOrNull == true ||
                    (chord["rest"] as? JsonPrimitive)?.booleanOrNull == true
                if (isRest) return@forEach

                val startBeat = normalizePlaybackBeat(
                    (chord["beat"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                )
                val duration = (chord["duration"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                if (!duration.isFinite() || duration <= 0.0) return@forEach
                val endBeat = startBeat + duration

                val key = keys.keyAtBeat(startBeat)
                val interpretation = ChordInterpreter.interpret(chord, key)
                val voicing = ChordVoicing.build(chord, key)
                val fullNotes = (voicing?.tones?.map { it.midi } ?: interpretation.midi)
                    .filter { it > 0 }
                    .distinct()
                    .toIntArray()
                val resolvedRoot = ChordInterpreter.resolveChordRoot(chord, key)
                val rootMidi = resolvedRoot?.simpleModePitch?.toAudioNoteNumber()
                    ?: interpretation.rootMidi
                    ?: fullNotes.firstOrNull()
                val bassMidi = fullNotes.minOrNull() ?: rootMidi

                if (fullNotes.isEmpty() && rootMidi == null) return@forEach

                val rootPc = rootMidi?.let { Math.floorMod(it, 12) } ?: tonicPitchClass(key)
                val signedKeyFifths = signedFifthsDistance(tonicPitchClass(key), rootPc)
                val signedMajorFifths = signedFifthsDistance(tonicPitchClass(ionianContextKey), rootPc)

                val inversion = ((chord["inversion"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 3)
                val pedal = (chord["pedal"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                val hasPedal = pedal != null

                val opticHalfAngleDeg = computeOpticHalfAngleDeg(chord, key.scale)
                val opticSign = computeOpticSign(resolvedRoot?.chordQuality, key.scale)
                val birefringence = computeBirefringence(chord)
                val cutTiltDeg = computeCutTiltDeg(inversion, hasPedal)
                val cutAzimuthRad = computeCutAzimuthRad(inversion, rootMidi, bassMidi, hasPedal)

                val romanSymbol = ChordInterpreter.getRomanSymbol(chord, key)
                val relIonianSymbol = ChordInterpreter.getRelativeIonianRomanSymbol(
                    chord,
                    key,
                    ionianContextKey
                )

                add(
                    ConoscopicChordSnapshot(
                        startBeat = startBeat,
                        endBeat = endBeat,
                        key = key,
                        relativeIonianKey = ionianContextKey,
                        romanDisplay = RomanNumeralDisplay.fromChord(romanSymbol, chord["borrowed"]),
                        relativeIonianRomanDisplay = RomanNumeralDisplay.fromChord(
                            relIonianSymbol,
                            chord["borrowed"]
                        ),
                        fullMidiNotes = fullNotes,
                        rootMidiNote = rootMidi,
                        bassMidiNote = bassMidi,
                        signedFifthsFromKey = signedKeyFifths,
                        signedFifthsFromMajor = signedMajorFifths,
                        inversion = inversion,
                        hasPedal = hasPedal,
                        opticHalfAngleDeg = opticHalfAngleDeg,
                        opticSign = opticSign,
                        birefringence = birefringence,
                        cutTiltDeg = cutTiltDeg,
                        cutAzimuthRad = cutAzimuthRad
                    )
                )
            }
        }.sortedBy { it.startBeat }

        val melodySnapshots = buildList {
            melody.forEach { note ->
                if (note.isRest || !note.duration.isFinite() || note.duration <= 0.0) return@forEach
                val startBeat = normalizePlaybackBeat(note.beat)
                val key = keys.keyAtBeat(startBeat)
                val midi = MusicTheory.getMidiNote(note.sd, note.octave, key)
                if (midi > 0) {
                    add(
                        ConoscopicMelodySnapshot(
                            startBeat = startBeat,
                            endBeat = startBeat + note.duration,
                            midiNote = midi
                        )
                    )
                }
            }
        }.sortedBy { it.startBeat }

        return ConoscopicSectionData(
            chords = chordSnapshots,
            melodyNotes = melodySnapshots,
            openingKey = openingKey
        )
    }

    /**
     * Evaluates the instantaneous target [ConoscopicHarmonicFrame] at [beat].
     */
    fun targetFrameAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences
    ): ConoscopicHarmonicFrame {
        val chord = sectionData.chordAtBeat(beat)
        val melody = if (preferences.includeMelody) sectionData.melodyAtBeat(beat) else null
        val analyzerAngle = if (preferences.parallelPolars) 0f else (PI / 2.0).toFloat()

        val spectralLines = buildSpectralLines(
            chord = chord,
            melody = melody,
            beat = beat,
            globalTranspose = globalTranspose,
            isSimpleMode = isSimpleMode,
            melodyChordBalance = melodyChordBalance,
            mode = preferences.frequencyMode
        )

        if (chord == null) {
            val melodyOnlyIntensity = if (spectralLines.isNotEmpty()) 0.72f else 0.14f
            val defaultSign = if (isMajorFamilyScale(sectionData.openingKey.scale)) 1f else -1f
            val restingState = ConoscopicOpticalState(
                stageAngleRad = 0f,
                opticHalfAngleRad = 0f,
                birefringence = 0.022f,
                opticSign = defaultSign,
                cutTiltRad = 0f,
                cutAzimuthRad = 0f,
                polarizerAngleRad = 0f,
                analyzerAngleRad = analyzerAngle,
                compensatorNm = preferences.compensator.retardationNm,
                overallIntensity = melodyOnlyIntensity,
                lines = spectralLines
            )
            return ConoscopicHarmonicFrame(
                opticalState = restingState,
                activeChord = null,
                activeMelody = melody,
                activeRomanDisplay = null,
                stageAngleDeg = 0f,
                opticAxialAngle2VDeg = 0f,
                birefringence = restingState.birefringence,
                opticSign = defaultSign,
                cutTiltDeg = 0f
            )
        }

        val signedFifths = if (useRelativeIonianContext) {
            chord.signedFifthsFromMajor
        } else {
            chord.signedFifthsFromKey
        }
        val stageAngleDeg = stageRotationDegForFifths(signedFifths)
        // Subtle phrasing pulse (~6%) at chord onset so repeated chords visibly breathe.
        val progress = ((beat - chord.startBeat) / (chord.endBeat - chord.startBeat).coerceAtLeast(0.25))
            .toFloat()
            .coerceIn(0f, 1f)
        val onsetBreath = 1f + 0.06f * exp(-4.5f * progress)
        val effectiveBirefringence = chord.birefringence * onsetBreath

        val opticalState = ConoscopicOpticalState(
            stageAngleRad = stageAngleDeg * DEG_TO_RAD,
            opticHalfAngleRad = chord.opticHalfAngleDeg * DEG_TO_RAD,
            birefringence = effectiveBirefringence,
            opticSign = chord.opticSign,
            cutTiltRad = chord.cutTiltDeg * DEG_TO_RAD,
            cutAzimuthRad = chord.cutAzimuthRad,
            polarizerAngleRad = 0f,
            analyzerAngleRad = analyzerAngle,
            compensatorNm = preferences.compensator.retardationNm,
            overallIntensity = 1f,
            lines = spectralLines
        )
        return ConoscopicHarmonicFrame(
            opticalState = opticalState,
            activeChord = chord,
            activeMelody = melody,
            activeRomanDisplay = if (useRelativeIonianContext) {
                chord.relativeIonianRomanDisplay
            } else {
                chord.romanDisplay
            },
            stageAngleDeg = stageAngleDeg,
            opticAxialAngle2VDeg = chord.opticHalfAngleDeg * 2f,
            birefringence = effectiveBirefringence,
            opticSign = chord.opticSign,
            cutTiltDeg = chord.cutTiltDeg
        )
    }

    /**
     * Maps signed circle-of-fifths distance (`Δ5 in [-6, +6]`) to stage rotation `α_stage`:
     * - `0` (Tonic `I`/`i`) -> `0°` (closed symmetrical Maltese cross)
     * - `+1` (Dominant `V`) -> `+42°` (near-maximum `45°` hyperbolic isogyre opening)
     * - `-1` (Subdominant `IV`) -> `-30°` (counter-clockwise opening)
     * - Larger tonal departures sweep cleanly across `[-80°, +80°]`.
     */
    internal fun stageRotationDegForFifths(signedFifths: Int): Float = when (signedFifths) {
        0 -> 0f
        1 -> 42f
        -1 -> -30f
        2 -> 56f
        -2 -> -46f
        3 -> 68f
        -3 -> -60f
        4 -> 76f
        -4 -> -70f
        5 -> 84f
        -5 -> -78f
        else -> 45f // tritone (+/-6): peak hyperbolic split
    }

    /**
     * Maps modal borrowing, applied secondary function, and tritone substitutions to
     * optic half-angle `V` in degrees (`2V = 2 * V`):
     * - Pure diatonic -> `0°` (uniaxial single melatope)
     * - Applied dominant / secondary chord -> `14°..21°` (`2V = 28°..42°`)
     * - Modal borrowing -> `12°..26°` (`2V = 24°..52°`)
     * - Combined or tritone sub -> up to `32°` (`2V = 64°`).
     */
    internal fun computeOpticHalfAngleDeg(chord: JsonObject, keyScale: String): Float {
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val borrowedEl = chord["borrowed"]
        val substitutions = chord["substitutions"] as? JsonArray
        val hasTriSub = substitutions?.any { (it as? JsonPrimitive)?.contentOrNull == "tri" } == true

        var halfAngle = 0f

        if (applied != 0) {
            halfAngle += when (applied) {
                5 -> 16f
                7 -> 19f
                4 -> 14f
                2 -> 18f
                else -> 15f
            }
        }

        val borrowedContribution = borrowedHalfAngleDeg(borrowedEl, keyScale)
        if (borrowedContribution > 0f) {
            halfAngle = if (halfAngle > 0f) {
                halfAngle + borrowedContribution * 0.55f
            } else {
                borrowedContribution
            }
        }

        if (hasTriSub) {
            halfAngle = maxOf(halfAngle + 10f, 25f)
        }

        return halfAngle.coerceIn(0f, 32f)
    }

    private fun borrowedHalfAngleDeg(borrowedEl: JsonElement?, keyScale: String): Float {
        if (borrowedEl == null) return 0f
        if (borrowedEl is JsonArray && borrowedEl.isNotEmpty()) {
            // Custom 7-note borrowed scale array: remote chromatic borrowing
            return 24f
        }
        val mode = (borrowedEl as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (mode.isEmpty() || mode.equals(keyScale, ignoreCase = true)) return 0f
        return when (mode) {
            "minor", "major" -> 14f
            "mixolydian", "dorian" -> 16f
            "lydian", "harmonicMinor" -> 19f
            "phrygian", "phrygianDominant" -> 22f
            "locrian" -> 26f
            else -> 18f
        }
    }

    internal fun computeOpticSign(chordQuality: String?, keyScale: String): Float {
        return when (chordQuality) {
            "major", "augmented" -> 1f
            "minor", "diminished" -> -1f
            else -> if (isMajorFamilyScale(keyScale)) 1f else -1f
        }
    }

    private fun isMajorFamilyScale(scale: String): Boolean = when (scale) {
        "major", "ionian", "lydian", "mixolydian", "phrygianDominant" -> true
        else -> false
    }

    /**
     * Maps chord extension (`type`: 5/7/9/11/13) and modifiers (`adds`, `alterations`,
     * `suspensions`, `omits`, `substitutions`) to effective birefringence `Δn`.
     * At `d = 30 μm` and `NA = 0.85`:
     * - Plain triad (`type = 5`) -> `Δn = 0.024` (~1.5-2 interference orders)
     * - 7th chord (`type = 7`) -> `Δn = 0.038` (~2.5-3.5 orders)
     * - 9th / 11th / 13th + alterations -> up to `Δn = 0.095` (~6-7 orders).
     */
    internal fun computeBirefringence(chord: JsonObject): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        var dn = when {
            type >= 13 -> 0.068f
            type >= 11 -> 0.058f
            type >= 9 -> 0.048f
            type >= 7 -> 0.038f
            else -> 0.024f
        }

        val addsCount = (chord["adds"] as? JsonArray)?.size ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val susCount = (chord["suspensions"] as? JsonArray)?.size ?: 0
        val omitsCount = (chord["omits"] as? JsonArray)?.size ?: 0
        val subsCount = (chord["substitutions"] as? JsonArray)?.size ?: 0

        dn += addsCount * 0.006f
        dn += altersCount * 0.011f
        dn += susCount * 0.005f
        dn += subsCount * 0.009f
        dn -= omitsCount * 0.0035f

        return dn.coerceIn(0.016f, 0.098f)
    }

    internal fun computeCutTiltDeg(inversion: Int, hasPedal: Boolean): Float {
        val invTilt = when (inversion.coerceIn(0, 3)) {
            0 -> 0f
            1 -> 10f
            2 -> 18f
            else -> 24f
        }
        return (invTilt + if (hasPedal) 6f else 0f).coerceIn(0f, 26f)
    }

    private fun computeCutAzimuthRad(
        inversion: Int,
        rootMidi: Int?,
        bassMidi: Int?,
        hasPedal: Boolean
    ): Float {
        if (inversion == 0 && !hasPedal) return 0f
        val semitoneOffset = if (rootMidi != null && bassMidi != null) {
            Math.floorMod(bassMidi - rootMidi, 12)
        } else {
            inversion * 4
        }
        val angleDeg = when (inversion) {
            1 -> 35f + semitoneOffset * 8f
            2 -> 125f + semitoneOffset * 8f
            3 -> 225f + semitoneOffset * 8f
            else -> semitoneOffset * 30f
        }
        return angleDeg * DEG_TO_RAD
    }

    private fun buildSpectralLines(
        chord: ConoscopicChordSnapshot?,
        melody: ConoscopicMelodySnapshot?,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        melodyChordBalance: Float,
        mode: ConoscopicFrequencyMode
    ): List<ConoscopicSpectralLine> {
        val rawNotes = mutableListOf<Triple<Int, Float, Boolean>>() // (midi, rawWeight, isMelody)
        val chordGain = (1f - melodyChordBalance).coerceIn(0.15f, 1f)
        val melodyGain = melodyChordBalance.coerceIn(0.15f, 1f)

        if (chord != null) {
            val chordMidiList = if (isSimpleMode) {
                listOfNotNull(chord.rootMidiNote ?: chord.fullMidiNotes.firstOrNull())
            } else {
                chord.fullMidiNotes.toList()
            }
            val chordCount = chordMidiList.size.coerceAtLeast(1)
            val perToneBase = chordGain / chordCount.toFloat().coerceAtMost(4f)
            chordMidiList.take(CONOSCOPIC_MAX_SPECTRAL_LINES - 1).forEachIndexed { idx, midi ->
                // Slightly emphasize the bass/root foundation so the fundamental chord hue anchors the figure.
                val rootBoost = if (idx == 0) 1.25f else 1.0f
                rawNotes += Triple(midi + globalTranspose, perToneBase * rootBoost, false)
            }
        }

        if (melody != null) {
            val progress = ((beat - melody.startBeat) /
                (melody.endBeat - melody.startBeat).coerceAtLeast(0.2))
                .toFloat()
                .coerceIn(0f, 1f)
            val melodyEnv = 0.72f + 0.28f * exp(-3.0f * progress)
            rawNotes += Triple(melody.midiNote + globalTranspose, melodyGain * 0.95f * melodyEnv, true)
        }

        if (rawNotes.isEmpty()) return emptyList()

        // Merge lines that map to nearly identical optical frequencies (e.g. doubled octaves in OCTAVE_FOLDED mode).
        val merged = mutableListOf<ConoscopicSpectralLine>()
        for ((midi, weight, isMel) in rawNotes) {
            val candidate = ConoscopicOptics.makeSpectralLine(
                midiNote = midi,
                weight = weight,
                mode = mode,
                isMelody = isMel
            )
            val existingIdx = merged.indexOfFirst {
                abs(it.opticalFrequencyTHz - candidate.opticalFrequencyTHz) < 1.5f
            }
            if (existingIdx >= 0) {
                val prev = merged[existingIdx]
                merged[existingIdx] = prev.copy(
                    weight = prev.weight + candidate.weight,
                    isMelody = prev.isMelody || candidate.isMelody
                )
            } else if (merged.size < CONOSCOPIC_MAX_SPECTRAL_LINES) {
                merged += candidate
            }
        }

        // Normalize total spectral energy so 1-note Root mode and 6-note 13th chords stay balanced in luminance.
        val totalWeight = merged.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1e-4f)
        return merged.map { line -> line.copy(weight = line.weight / totalWeight) }
    }
}

/**
 * Stateful BPM-aware exponential smoother so harmonic transitions sweep the isogyres,
 * split/merge melatopes, and shift birefringence smoothly at display cadence without jitter.
 */
internal class ConoscopicStateSmoother {
    private var initialized = false
    private var lastNanos = 0L

    private var stageAngleRad = 0f
    private var opticHalfAngleRad = 0f
    private var birefringence = 0.024f
    private var opticSign = 1f
    private var cutTiltRad = 0f
    private var cutAzimuthRad = 0f
    private var compensatorNm = 0f
    private var analyzerAngleRad = (PI / 2.0).toFloat()
    private var overallIntensity = 1f

    /** Returns true when smoothed optical parameters have not yet converged to [target]. */
    fun isSettling(target: ConoscopicOpticalState): Boolean {
        if (!initialized) return true
        return abs(shortestAngleDelta(stageAngleRad, target.stageAngleRad)) > 0.002f ||
            abs(opticHalfAngleRad - target.opticHalfAngleRad) > 0.002f ||
            abs(birefringence - target.birefringence) > 0.0003f ||
            abs(opticSign - target.opticSign) > 0.01f ||
            abs(cutTiltRad - target.cutTiltRad) > 0.002f ||
            abs(compensatorNm - target.compensatorNm) > 0.5f ||
            abs(analyzerAngleRad - target.analyzerAngleRad) > 0.002f ||
            abs(overallIntensity - target.overallIntensity) > 0.005f
    }

    fun reset() {
        initialized = false
        lastNanos = 0L
    }

    fun step(
        target: ConoscopicOpticalState,
        nowNanos: Long,
        bpm: Double,
        immediate: Boolean = false
    ): ConoscopicOpticalState {
        if (!initialized || immediate || lastNanos == 0L) {
            initialized = true
            lastNanos = nowNanos
            stageAngleRad = target.stageAngleRad
            opticHalfAngleRad = target.opticHalfAngleRad
            birefringence = target.birefringence
            opticSign = target.opticSign
            cutTiltRad = target.cutTiltRad
            cutAzimuthRad = target.cutAzimuthRad
            compensatorNm = target.compensatorNm
            analyzerAngleRad = target.analyzerAngleRad
            overallIntensity = target.overallIntensity
            return target
        }

        val dtSec = ((nowNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.1).toFloat()
        lastNanos = nowNanos
        // Faster tempos tighten easing so rapid jazz/ragtime changes stay crisp; slow ballads glide smoothly.
        val clampedBpm = bpm.coerceIn(50.0, 220.0).toFloat()
        val tauSec = (9.5f / clampedBpm).coerceIn(0.055f, 0.14f)
        val alpha = 1f - exp(-dtSec / tauSec)

        stageAngleRad += shortestAngleDelta(stageAngleRad, target.stageAngleRad) * alpha
        opticHalfAngleRad += (target.opticHalfAngleRad - opticHalfAngleRad) * alpha
        birefringence += (target.birefringence - birefringence) * alpha
        opticSign += (target.opticSign - opticSign) * alpha
        if (cutTiltRad < 0.005f && target.cutTiltRad >= 0.005f) {
            cutAzimuthRad = target.cutAzimuthRad
        } else {
            cutAzimuthRad += shortestAngleDelta(cutAzimuthRad, target.cutAzimuthRad) * alpha
        }
        cutTiltRad += (target.cutTiltRad - cutTiltRad) * alpha
        compensatorNm += (target.compensatorNm - compensatorNm) * alpha
        analyzerAngleRad += shortestAngleDelta(analyzerAngleRad, target.analyzerAngleRad) * alpha
        overallIntensity += (target.overallIntensity - overallIntensity) * alpha

        return target.copy(
            stageAngleRad = stageAngleRad,
            opticHalfAngleRad = opticHalfAngleRad,
            birefringence = birefringence,
            opticSign = opticSign,
            cutTiltRad = cutTiltRad,
            cutAzimuthRad = cutAzimuthRad,
            compensatorNm = compensatorNm,
            analyzerAngleRad = analyzerAngleRad,
            overallIntensity = overallIntensity
        )
    }

    private fun shortestAngleDelta(from: Float, to: Float): Float {
        var delta = (to - from) % (2f * PI.toFloat())
        if (delta > PI.toFloat()) delta -= 2f * PI.toFloat()
        if (delta < -PI.toFloat()) delta += 2f * PI.toFloat()
        return delta
    }
}

/**
 * Caches spectral line construction across frames where the active chord, melody note,
 * and visual settings have not changed, keeping the 60 Hz draw pass allocation-minimal (SR-11).
 */
internal class ConoscopicTargetCache {
    private var lastSection: ConoscopicSectionData? = null
    private var lastChord: ConoscopicChordSnapshot? = null
    private var lastMelody: ConoscopicMelodySnapshot? = null
    private var lastTranspose: Int = Int.MIN_VALUE
    private var lastSimpleMode: Boolean = false
    private var lastLockInMajor: Boolean = false
    private var lastBalance: Float = Float.NaN
    private var lastPrefs: ConoscopicVisualPreferences? = null
    private var cachedBaseState: ConoscopicOpticalState? = null
    private var cachedBaseBirefringence: Float = 0.024f

    fun targetStateAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences
    ): ConoscopicOpticalState {
        val chord = sectionData.chordAtBeat(beat)
        val melody = if (preferences.includeMelody) sectionData.melodyAtBeat(beat) else null

        val hit = cachedBaseState != null &&
            sectionData === lastSection &&
            chord === lastChord &&
            melody === lastMelody &&
            globalTranspose == lastTranspose &&
            isSimpleMode == lastSimpleMode &&
            useRelativeIonianContext == lastLockInMajor &&
            melodyChordBalance == lastBalance &&
            preferences == lastPrefs

        val base = if (hit) {
            cachedBaseState!!
        } else {
            val computed = ConoscopicHarmonicMapper.targetFrameAtBeat(
                sectionData = sectionData,
                beat = beat,
                globalTranspose = globalTranspose,
                isSimpleMode = isSimpleMode,
                useRelativeIonianContext = useRelativeIonianContext,
                melodyChordBalance = melodyChordBalance,
                preferences = preferences
            ).opticalState
            lastSection = sectionData
            lastChord = chord
            lastMelody = melody
            lastTranspose = globalTranspose
            lastSimpleMode = isSimpleMode
            lastLockInMajor = useRelativeIonianContext
            lastBalance = melodyChordBalance
            lastPrefs = preferences
            cachedBaseState = computed
            cachedBaseBirefringence = chord?.birefringence ?: computed.birefringence
            computed
        }

        if (chord == null) return base
        val progress = ((beat - chord.startBeat) / (chord.endBeat - chord.startBeat).coerceAtLeast(0.25))
            .toFloat()
            .coerceIn(0f, 1f)
        val breathed = cachedBaseBirefringence * (1f + 0.06f * exp(-4.5f * progress))
        return if (abs(breathed - base.birefringence) < 1e-4f) {
            base
        } else {
            base.copy(birefringence = breathed)
        }
    }
}
