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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

internal data class ConoscopicChordSnapshot(
    val startBeat: Double,
    val endBeat: Double,
    val key: KeyInfo,
    val relativeIonianKey: KeyInfo,
    val romanDisplay: RomanNumeralDisplay,
    val relativeIonianRomanDisplay: RomanNumeralDisplay,
    val fullMidiNotes: IntArray,
    val chordPitchClasses: IntArray,
    val rootMidiNote: Int?,
    val bassMidiNote: Int?,
    val rootScaleDegree: Int,
    val signedFifthsFromKey: Int,
    val signedFifthsFromMajor: Int,
    val inversion: Int,
    val hasPedal: Boolean,
    val hasLeadingTone: Boolean,
    val hasSubdominantFour: Boolean,
    val hasTritone: Boolean,
    val chromaticToneCount: Int,
    val harmonicTension: Float,
    val opticHalfAngleDeg: Float,
    val opticSign: Float,
    val birefringence: Float,
    val cutTiltDeg: Float,
    val cutAzimuthRad: Float,
    val baseOpticalActivityRad: Float,
    val dispersion: Float
)

internal data class ConoscopicMelodySnapshot(
    val startBeat: Double,
    val endBeat: Double,
    val midiNote: Int,
    val scaleDegreeNum: Int,
    val isChromatic: Boolean,
    val intervalFromPrevSemitones: Int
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
    val cutTiltDeg: Float,
    val opticalActivityDeg: Float
)

internal object ConoscopicHarmonicMapper {
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    private const val RAD_TO_DEG = (180.0 / PI).toFloat()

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
     * Precomputes all chord and melody harmonic descriptors — including the scale degrees active
     * inside every chord (leading tone 7, subdominant 4, tritone 4-7, chromatic tones, tension) —
     * once per section so the 60 Hz visualizer loop performs zero JSON parsing.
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

                val keyTonicPc = tonicPitchClass(key)
                val rootPc = rootMidi?.let { Math.floorMod(it, 12) } ?: keyTonicPc
                val signedKeyFifths = signedFifthsDistance(keyTonicPc, rootPc)
                val signedMajorFifths = signedFifthsDistance(tonicPitchClass(ionianContextKey), rootPc)

                val chordPcs = fullNotes.map { Math.floorMod(it, 12) }.distinct().toIntArray()
                val scaleIntervals = MusicTheory.SCALE_INTERVALS[key.scale]
                    ?: MusicTheory.SCALE_INTERVALS["major"]!!
                val scalePcSet = scaleIntervals.map { Math.floorMod(keyTonicPc + it, 12) }.toSet()

                val rootDegree = ((chord["root"] as? JsonPrimitive)?.intOrNull ?: 1).coerceIn(1, 7)
                // Scale-degree tendency flags in the active key:
                val leadingTonePc = Math.floorMod(keyTonicPc + 11, 12) // major 7th / leading tone
                val fourthPc = Math.floorMod(keyTonicPc + scaleIntervals[3], 12) // 4th scale degree
                val hasLeadingTone = chordPcs.any { it == leadingTonePc }
                val hasSubdominantFour = chordPcs.any { it == fourthPc }
                val hasTritone = containsTritone(chordPcs)
                val chromaticToneCount = chordPcs.count { it !in scalePcSet }

                val inversion = ((chord["inversion"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 3)
                val pedal = (chord["pedal"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                val hasPedal = pedal != null

                val harmonicTension = computeHarmonicTension(
                    chord = chord,
                    rootDegree = rootDegree,
                    signedFifths = signedKeyFifths,
                    hasLeadingTone = hasLeadingTone,
                    hasSubdominantFour = hasSubdominantFour,
                    hasTritone = hasTritone,
                    chromaticToneCount = chromaticToneCount,
                    inversion = inversion
                )
                val opticHalfAngleDeg = computeOpticHalfAngleDeg(
                    chord = chord,
                    keyScale = key.scale,
                    rootDegree = rootDegree,
                    hasLeadingTone = hasLeadingTone,
                    hasSubdominantFour = hasSubdominantFour,
                    hasTritone = hasTritone,
                    chromaticToneCount = chromaticToneCount
                )
                val opticSign = computeOpticSign(resolvedRoot?.chordQuality, key.scale)
                val birefringence = computeBirefringence(chord, hasTritone, chromaticToneCount)
                val cutTiltDeg = computeCutTiltDeg(inversion, hasPedal, chromaticToneCount)
                val cutAzimuthRad = computeCutAzimuthRad(inversion, rootMidi, bassMidi, hasPedal, signedKeyFifths)
                val baseOpticalActivityRad = computeChordOpticalActivityRad(
                    chord = chord,
                    hasTritone = hasTritone,
                    hasLeadingTone = hasLeadingTone,
                    chromaticToneCount = chromaticToneCount,
                    signedFifths = signedKeyFifths
                )
                val dispersion = (0.10f + 0.14f * harmonicTension + chromaticToneCount * 0.03f)
                    .coerceIn(0.08f, 0.30f)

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
                        chordPitchClasses = chordPcs,
                        rootMidiNote = rootMidi,
                        bassMidiNote = bassMidi,
                        rootScaleDegree = rootDegree,
                        signedFifthsFromKey = signedKeyFifths,
                        signedFifthsFromMajor = signedMajorFifths,
                        inversion = inversion,
                        hasPedal = hasPedal,
                        hasLeadingTone = hasLeadingTone,
                        hasSubdominantFour = hasSubdominantFour,
                        hasTritone = hasTritone,
                        chromaticToneCount = chromaticToneCount,
                        harmonicTension = harmonicTension,
                        opticHalfAngleDeg = opticHalfAngleDeg,
                        opticSign = opticSign,
                        birefringence = birefringence,
                        cutTiltDeg = cutTiltDeg,
                        cutAzimuthRad = cutAzimuthRad,
                        baseOpticalActivityRad = baseOpticalActivityRad,
                        dispersion = dispersion
                    )
                )
            }
        }.sortedBy { it.startBeat }

        val rawMelody = melody
            .filter { !it.isRest && it.duration.isFinite() && it.duration > 0.0 }
            .sortedBy { normalizePlaybackBeat(it.beat) }

        var previousMidi: Int? = null
        val melodySnapshots = buildList {
            rawMelody.forEach { note ->
                val startBeat = normalizePlaybackBeat(note.beat)
                val key = keys.keyAtBeat(startBeat)
                val midi = MusicTheory.getMidiNote(note.sd, note.octave, key)
                if (midi > 0) {
                    val sdNum = MusicTheory.getRawDegree(note.sd).coerceIn(1, 7)
                    val isChrom = note.sd.any { it == 'b' || it == '#' || it == '♭' || it == '♯' }
                    val interval = previousMidi?.let { midi - it } ?: 0
                    previousMidi = midi
                    add(
                        ConoscopicMelodySnapshot(
                            startBeat = startBeat,
                            endBeat = startBeat + note.duration,
                            midiNote = midi,
                            scaleDegreeNum = sdNum,
                            isChromatic = isChrom,
                            intervalFromPrevSemitones = interval
                        )
                    )
                }
            }
        }

        return ConoscopicSectionData(
            chords = chordSnapshots,
            melodyNotes = melodySnapshots,
            openingKey = openingKey
        )
    }

    /**
     * Evaluates the instantaneous target [ConoscopicHarmonicFrame] at [beat].
     * When [isPlaying] is true, beat-synced optical precession and radial breathing animate
     * continuously in tempo; when paused, parameters settle cleanly to static targets.
     */
    fun targetFrameAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences,
        isPlaying: Boolean = false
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
            val melodyOnlyIntensity = if (spectralLines.isNotEmpty()) 0.80f else 0.14f
            val defaultSign = if (isMajorFamilyScale(sectionData.openingKey.scale)) 1f else -1f
            val melodyRho = melody?.let { computeMelodyOpticalActivityRad(it, chord = null, beat = beat) } ?: 0f
            val restingState = ConoscopicOpticalState(
                stageAngleRad = 0f,
                opticHalfAngleRad = if (melody != null) 8f * DEG_TO_RAD else 0f,
                birefringence = 0.022f,
                opticSign = defaultSign,
                cutTiltRad = 0f,
                cutAzimuthRad = 0f,
                polarizerAngleRad = 0f,
                analyzerAngleRad = analyzerAngle,
                compensatorNm = preferences.compensator.retardationNm,
                opticalActivityRad = melodyRho,
                dispersion = 0.12f,
                thicknessScale = 1f,
                overallIntensity = melodyOnlyIntensity,
                lines = spectralLines
            )
            return ConoscopicHarmonicFrame(
                opticalState = restingState,
                activeChord = null,
                activeMelody = melody,
                activeRomanDisplay = null,
                stageAngleDeg = 0f,
                opticAxialAngle2VDeg = if (melody != null) 16f else 0f,
                birefringence = restingState.birefringence,
                opticSign = defaultSign,
                cutTiltDeg = 0f,
                opticalActivityDeg = melodyRho * RAD_TO_DEG
            )
        }

        val signedFifths = if (useRelativeIonianContext) {
            chord.signedFifthsFromMajor
        } else {
            chord.signedFifthsFromKey
        }
        val baseStageDeg = stageRotationDegForFifths(signedFifths, chord.hasTritone, chord.hasLeadingTone)

        // Dynamic live phrasing while playing: unstable chords precess organically in tempo while
        // tonic remains poised and nearly still.
        val chordDuration = (chord.endBeat - chord.startBeat).coerceAtLeast(0.25)
        val chordProgress = ((beat - chord.startBeat) / chordDuration).toFloat().coerceIn(0f, 1f)
        val livePhase = (beat - 1.0) * PI // 1/2 cycle per beat = graceful half-note optical wave
        val precessionDeg = if (isPlaying) {
            val amp = 2.5f + 13.5f * chord.harmonicTension
            (sin(livePhase) * amp).toFloat()
        } else {
            0f
        }

        // Melody scale-degree interaction with the active chord:
        var melodySplitBoostDeg = 0f
        var melodyThicknessOffset = 0f
        var melodyTiltBoostDeg = 0f
        var melodyRhoRad = 0f
        if (melody != null) {
            val melPc = Math.floorMod(melody.midiNote, 12)
            val isChordTone = chord.chordPitchClasses.any { it == melPc }
            val melProgress = ((beat - melody.startBeat) /
                (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)).toFloat().coerceIn(0f, 1f)
            val melEnvelope = exp(-2.8f * melProgress)

            // Ascending melodic leaps expand interference rings outward; descending steps draw inward
            val leapFactor = (melody.intervalFromPrevSemitones.coerceIn(-12, 12) / 12f)
            val pitchHeightFactor = ((melody.midiNote - 64f) / 18f).coerceIn(-0.6f, 0.8f)
            melodyThicknessOffset = (leapFactor * 0.22f * melEnvelope) + (pitchHeightFactor * 0.12f)

            // Non-chord / chromatic / tendency scale degrees (4, 7) widen melatopes and ignite Airy spirals
            val isTendencyDegree = melody.scaleDegreeNum == 7 || melody.scaleDegreeNum == 4
            if (!isChordTone || melody.isChromatic) {
                melodySplitBoostDeg = (5.5f + if (melody.isChromatic) 4.5f else 0f) * (0.5f + 0.5f * melEnvelope)
                melodyTiltBoostDeg = 3.5f * melEnvelope
            } else if (isTendencyDegree) {
                melodySplitBoostDeg = 3.0f * melEnvelope
            }
            melodyRhoRad = computeMelodyOpticalActivityRad(melody, chord, beat)
        }

        // Radial thickness breathing: chord attack surge + beat-locked optical breath + melody wave
        val onsetSurge = 0.16f * exp(-4.0f * chordProgress)
        val beatPulse = if (isPlaying) {
            val beatWave = cos((beat - 1.0) * 2.0 * PI).toFloat()
            beatWave * (0.035f + 0.065f * chord.harmonicTension)
        } else {
            0f
        }
        val thicknessScale = (1f + onsetSurge + beatPulse + melodyThicknessOffset).coerceIn(0.76f, 1.42f)

        val stageAngleDeg = baseStageDeg + precessionDeg
        val effectiveHalfAngleDeg = (chord.opticHalfAngleDeg + melodySplitBoostDeg).coerceIn(0f, 34f)
        val effectiveCutTiltDeg = (chord.cutTiltDeg + melodyTiltBoostDeg).coerceIn(0f, 28f)
        val effectiveOpticalActivityRad = (chord.baseOpticalActivityRad + melodyRhoRad).coerceIn(-1.45f, 1.45f)

        // Subtle intensity lift on chord attack and high tension for dramatic dynamic range
        val attackBrightness = 0.92f + 0.14f * exp(-4.5f * chordProgress) + 0.08f * chord.harmonicTension

        val opticalState = ConoscopicOpticalState(
            stageAngleRad = stageAngleDeg * DEG_TO_RAD,
            opticHalfAngleRad = effectiveHalfAngleDeg * DEG_TO_RAD,
            birefringence = chord.birefringence,
            opticSign = chord.opticSign,
            cutTiltRad = effectiveCutTiltDeg * DEG_TO_RAD,
            cutAzimuthRad = chord.cutAzimuthRad,
            polarizerAngleRad = 0f,
            analyzerAngleRad = analyzerAngle,
            compensatorNm = preferences.compensator.retardationNm,
            opticalActivityRad = effectiveOpticalActivityRad,
            dispersion = chord.dispersion,
            thicknessScale = thicknessScale,
            overallIntensity = attackBrightness,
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
            opticAxialAngle2VDeg = effectiveHalfAngleDeg * 2f,
            birefringence = chord.birefringence,
            opticSign = chord.opticSign,
            cutTiltDeg = effectiveCutTiltDeg,
            opticalActivityDeg = effectiveOpticalActivityRad * RAD_TO_DEG
        )
    }

    /**
     * Maps signed circle-of-fifths distance (`Δ5 in [-6, +6]`) and dominant tendency tones to
     * sweeping stage rotations `α_stage`:
     * - `0` (Tonic `I`/`i`) -> `0°` (closed symmetrical Maltese cross)
     * - `+1` (Dominant `V` / `V7`) -> `+44°` (peak hyperbolic isogyre opening)
     * - `-1` (Subdominant `IV`) -> `-36°` (counter-clockwise opening)
     * - Remote fifths sweep boldly around the dial (`±72°..±135°`), creating dramatic stage motion
     *   across chord cycles before snapping closed on tonic resolution.
     */
    internal fun stageRotationDegForFifths(
        signedFifths: Int,
        hasTritone: Boolean = false,
        hasLeadingTone: Boolean = false
    ): Float {
        if (signedFifths == 0 && !hasTritone) return 0f
        return when (signedFifths) {
            0 -> 28f // altered tonic with tritone (e.g. V7/IV)
            1 -> if (hasTritone) 45f else 42f
            -1 -> -36f
            2 -> 74f
            -2 -> -62f
            3 -> 112f
            -3 -> -102f
            4 -> 132f
            -4 -> -128f
            5 -> if (hasLeadingTone) 46f else 148f // vii° / leading-tone dominant peaks open at ~46°
            -5 -> -144f
            else -> 135f // tritone (+/-6): peak open hyperbolic diagonal
        }
    }

    /**
     * Maps both structural chromaticism (borrowing, applied dominants, tritone subs) AND
     * active scale degrees inside diatonic chords (`4̂`, `7̂`, `4̂–7̂` tritone, color degrees `3̂`/`6̂`)
     * to optic half-angle `V` in degrees (`2V = 2 * V`):
     * - Pure tonic (`I`/`i`, no tritone/leading tone/4th) -> `0°` (serene uniaxial cross)
     * - Mediant/submediant (`iii`/`vi`) -> `9°..11°` (`2V = 18°..22°`)
     * - Predominant with `4̂` (`IV`/`ii`) -> `15°..18°` (`2V = 30°..36°`)
     * - Dominant with `7̂` / `4̂–7̂` tritone (`V`/`V7`/`vii°`) -> `22°..26°` (`2V = 44°..52°`)
     * - Borrowed / applied / chromatic -> up to `33°` (`2V = 66°`).
     */
    internal fun computeOpticHalfAngleDeg(
        chord: JsonObject,
        keyScale: String,
        rootDegree: Int = 1,
        hasLeadingTone: Boolean = false,
        hasSubdominantFour: Boolean = false,
        hasTritone: Boolean = false,
        chromaticToneCount: Int = 0
    ): Float {
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val borrowedEl = chord["borrowed"]
        val substitutions = chord["substitutions"] as? JsonArray
        val hasTriSub = substitutions?.any { (it as? JsonPrimitive)?.contentOrNull == "tri" } == true

        // 1. Scale-degree diatonic biaxiality: tonic triad stays pure uniaxial (0 deg);
        // active tendency degrees (4, 7, tritone) progressively split the optic axes.
        var halfAngle = when {
            rootDegree == 1 && !hasTritone && !hasSubdominantFour && chromaticToneCount == 0 &&
                applied == 0 && borrowedHalfAngleDeg(borrowedEl, keyScale) == 0f -> 0f
            hasTritone -> 24f
            hasLeadingTone && rootDegree in setOf(5, 7) -> 21f
            hasSubdominantFour && rootDegree in setOf(2, 4) -> 16f
            rootDegree in setOf(3, 6) -> 10f
            hasSubdominantFour -> 13f
            hasLeadingTone -> 14f
            else -> 6f
        }

        // 2. Structural secondary/borrowed/chromatic boost
        if (applied != 0) {
            val appliedBoost = when (applied) {
                5 -> 16f
                7 -> 19f
                4 -> 14f
                2 -> 17f
                else -> 15f
            }
            halfAngle = maxOf(halfAngle + appliedBoost * 0.45f, appliedBoost + 6f)
        }

        val borrowedContribution = borrowedHalfAngleDeg(borrowedEl, keyScale)
        if (borrowedContribution > 0f) {
            halfAngle = maxOf(halfAngle + borrowedContribution * 0.50f, borrowedContribution + 4f)
        }

        if (chromaticToneCount > 0) {
            halfAngle += chromaticToneCount * 3.5f
        }

        if (hasTriSub) {
            halfAngle = maxOf(halfAngle + 9f, 28f)
        }

        return halfAngle.coerceIn(0f, 33f)
    }

    private fun borrowedHalfAngleDeg(borrowedEl: JsonElement?, keyScale: String): Float {
        if (borrowedEl == null) return 0f
        if (borrowedEl is JsonArray && borrowedEl.isNotEmpty()) {
            return 24f
        }
        val mode = (borrowedEl as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (mode.isEmpty() || mode.equals(keyScale, ignoreCase = true)) return 0f
        return when (mode) {
            "minor", "major" -> 15f
            "mixolydian", "dorian" -> 17f
            "lydian", "harmonicMinor" -> 20f
            "phrygian", "phrygianDominant" -> 23f
            "locrian" -> 26f
            else -> 18f
        }
    }

    private fun computeHarmonicTension(
        chord: JsonObject,
        rootDegree: Int,
        signedFifths: Int,
        hasLeadingTone: Boolean,
        hasSubdominantFour: Boolean,
        hasTritone: Boolean,
        chromaticToneCount: Int,
        inversion: Int
    ): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val susCount = (chord["suspensions"] as? JsonArray)?.size ?: 0

        var t = 0f
        if (rootDegree != 1) t += 0.14f
        t += (abs(signedFifths) / 6f) * 0.20f
        if (hasSubdominantFour) t += 0.14f
        if (hasLeadingTone) t += 0.18f
        if (hasTritone) t += 0.28f
        if (applied != 0) t += 0.22f
        t += chromaticToneCount * 0.16f
        t += ((type - 5).coerceAtLeast(0) / 8f) * 0.22f
        t += altersCount * 0.14f + susCount * 0.10f
        t += inversion * 0.08f
        return t.coerceIn(0f, 1f)
    }

    private fun computeChordOpticalActivityRad(
        chord: JsonObject,
        hasTritone: Boolean,
        hasLeadingTone: Boolean,
        chromaticToneCount: Int,
        signedFifths: Int
    ): Float {
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val susCount = (chord["suspensions"] as? JsonArray)?.size ?: 0

        // Diatonic stable chords keep a pure dark cross; tritone/altered/applied/chromatic harmony
        // opens a luminous Airy spiral whose chirality follows dominant (+) vs subdominant (-) side.
        var magnitude = 0f
        if (hasTritone) magnitude += 0.34f
        if (hasLeadingTone && !hasTritone) magnitude += 0.16f
        if (applied != 0) magnitude += 0.26f
        magnitude += chromaticToneCount * 0.20f
        magnitude += altersCount * 0.18f + susCount * 0.16f
        if (magnitude < 0.01f) return 0f

        val chirality = if (signedFifths >= 0) 1f else -1f
        return (chirality * magnitude).coerceIn(-0.95f, 0.95f)
    }

    private fun computeMelodyOpticalActivityRad(
        melody: ConoscopicMelodySnapshot,
        chord: ConoscopicChordSnapshot?,
        beat: Double
    ): Float {
        val melDuration = (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)
        val progress = ((beat - melody.startBeat) / melDuration).toFloat().coerceIn(0f, 1f)
        val env = 0.45f + 0.55f * exp(-3.2f * progress)

        val melPc = Math.floorMod(melody.midiNote, 12)
        val isChordTone = chord?.chordPitchClasses?.any { it == melPc } ?: false
        val leapMag = abs(melody.intervalFromPrevSemitones).coerceAtMost(12) / 12f

        var mag = leapMag * 0.32f
        if (!isChordTone) mag += 0.36f
        if (melody.isChromatic) mag += 0.30f
        if (melody.scaleDegreeNum == 7) mag += 0.16f

        val chirality = when {
            melody.intervalFromPrevSemitones > 0 -> 1f
            melody.intervalFromPrevSemitones < 0 -> -1f
            else -> if (melody.scaleDegreeNum >= 5) 1f else -1f
        }
        return (chirality * mag * env).coerceIn(-0.85f, 0.85f)
    }

    private fun containsTritone(pitchClasses: IntArray): Boolean {
        for (i in pitchClasses.indices) {
            for (j in i + 1 until pitchClasses.size) {
                val diff = Math.floorMod(pitchClasses[j] - pitchClasses[i], 12)
                if (diff == 6) return true
            }
        }
        return false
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
     * Maps chord extension (`type`: 5/7/9/11/13), modifiers, and tritone/chromatic density to
     * effective birefringence `Δn` for our 0.24 mm crystal slab:
     * - Plain triad (`type = 5`) -> `Δn = 0.022` (~3.5 vivid rings)
     * - 7th chord (`type = 7`) -> `Δn = 0.036` (~5.5 rings)
     * - 9th / 11th / 13th + alterations -> up to `Δn = 0.084` (~10-12 prismatic rings).
     */
    internal fun computeBirefringence(
        chord: JsonObject,
        hasTritone: Boolean = false,
        chromaticToneCount: Int = 0
    ): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        var dn = when {
            type >= 13 -> 0.064f
            type >= 11 -> 0.054f
            type >= 9 -> 0.045f
            type >= 7 -> 0.035f
            else -> 0.022f
        }

        val addsCount = (chord["adds"] as? JsonArray)?.size ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val susCount = (chord["suspensions"] as? JsonArray)?.size ?: 0
        val omitsCount = (chord["omits"] as? JsonArray)?.size ?: 0
        val subsCount = (chord["substitutions"] as? JsonArray)?.size ?: 0

        dn += addsCount * 0.006f
        dn += altersCount * 0.010f
        dn += susCount * 0.005f
        dn += subsCount * 0.009f
        if (hasTritone) dn += 0.005f
        dn += chromaticToneCount * 0.004f
        dn -= omitsCount * 0.003f

        return dn.coerceIn(0.016f, 0.086f)
    }

    internal fun computeCutTiltDeg(
        inversion: Int,
        hasPedal: Boolean,
        chromaticToneCount: Int = 0
    ): Float {
        val invTilt = when (inversion.coerceIn(0, 3)) {
            0 -> 0f
            1 -> 12f
            2 -> 20f
            else -> 25f
        }
        val extra = (if (hasPedal) 6f else 0f) + if (inversion == 0 && chromaticToneCount >= 2) 5f else 0f
        return (invTilt + extra).coerceIn(0f, 27f)
    }

    private fun computeCutAzimuthRad(
        inversion: Int,
        rootMidi: Int?,
        bassMidi: Int?,
        hasPedal: Boolean,
        signedFifths: Int
    ): Float {
        if (inversion == 0 && !hasPedal) {
            return (signedFifths * 30f) * DEG_TO_RAD
        }
        val semitoneOffset = if (rootMidi != null && bassMidi != null) {
            Math.floorMod(bassMidi - rootMidi, 12)
        } else {
            inversion * 4
        }
        val angleDeg = when (inversion) {
            1 -> 35f + semitoneOffset * 12f
            2 -> 130f + semitoneOffset * 12f
            3 -> 225f + semitoneOffset * 12f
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
        val rawNotes = mutableListOf<Triple<Int, Float, Boolean>>()
        val chordGain = (1f - melodyChordBalance).coerceIn(0.18f, 1f)
        val melodyGain = melodyChordBalance.coerceIn(0.18f, 1f)

        if (chord != null) {
            val chordProgress = ((beat - chord.startBeat) /
                (chord.endBeat - chord.startBeat).coerceAtLeast(0.25)).toFloat().coerceIn(0f, 1f)
            val chordMidiList = if (isSimpleMode) {
                listOfNotNull(chord.rootMidiNote ?: chord.fullMidiNotes.firstOrNull())
            } else {
                chord.fullMidiNotes.toList()
            }
            val chordCount = chordMidiList.size.coerceAtLeast(1)
            val perToneBase = chordGain / chordCount.toFloat().coerceAtMost(4f)
            chordMidiList.take(CONOSCOPIC_MAX_SPECTRAL_LINES - 1).forEachIndexed { idx, midi ->
                // Subtle staggered bloom from bass to upper extensions on chord attack
                val staggerDelay = idx * 0.06f
                val toneBloom = 0.80f + 0.35f * exp(-5.0f * (chordProgress - staggerDelay).coerceAtLeast(0f))
                val rootBoost = if (idx == 0) 1.25f else 1.0f
                rawNotes += Triple(midi + globalTranspose, perToneBase * rootBoost * toneBloom, false)
            }
        }

        if (melody != null) {
            val progress = ((beat - melody.startBeat) /
                (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)).toFloat().coerceIn(0f, 1f)
            // Crisp laser-like melodic attack transient so each sung/played note sparks across the rings
            val melodyEnv = 0.65f + 0.70f * exp(-4.0f * progress)
            rawNotes += Triple(melody.midiNote + globalTranspose, melodyGain * 1.15f * melodyEnv, true)
        }

        if (rawNotes.isEmpty()) return emptyList()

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

        val totalWeight = merged.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1e-4f)
        return merged.map { line -> line.copy(weight = line.weight / totalWeight) }
    }
}

/**
 * Lightly underdamped BPM-coupled spring smoother (`zeta ~= 0.76`) so chord transitions sweep the
 * stage rotation, split/fuse melatopes, breathe rings, and swirl Airy spirals with fluid optical
 * inertia — while still settling cleanly within ~0.6 s when paused.
 */
internal class ConoscopicStateSmoother {
    private var initialized = false
    private var lastNanos = 0L

    private var stageAngleRad = 0f
    private var stageVel = 0f

    private var opticHalfAngleRad = 0f
    private var opticHalfVel = 0f

    private var birefringence = 0.022f
    private var birefringenceVel = 0f

    private var opticSign = 1f

    private var cutTiltRad = 0f
    private var cutTiltVel = 0f

    private var cutAzimuthRad = 0f
    private var compensatorNm = 0f
    private var analyzerAngleRad = (PI / 2.0).toFloat()

    private var opticalActivityRad = 0f
    private var opticalActivityVel = 0f

    private var dispersion = 0.14f

    private var thicknessScale = 1f
    private var thicknessVel = 0f

    private var overallIntensity = 1f

    /** Returns true when smoothed optical parameters or spring velocities have not yet converged. */
    fun isSettling(target: ConoscopicOpticalState): Boolean {
        if (!initialized) return true
        return abs(shortestAngleDelta(stageAngleRad, target.stageAngleRad)) > 0.003f ||
            abs(stageVel) > 0.01f ||
            abs(opticHalfAngleRad - target.opticHalfAngleRad) > 0.003f ||
            abs(opticHalfVel) > 0.01f ||
            abs(birefringence - target.birefringence) > 0.0004f ||
            abs(opticSign - target.opticSign) > 0.01f ||
            abs(cutTiltRad - target.cutTiltRad) > 0.003f ||
            abs(compensatorNm - target.compensatorNm) > 0.5f ||
            abs(analyzerAngleRad - target.analyzerAngleRad) > 0.003f ||
            abs(opticalActivityRad - target.opticalActivityRad) > 0.004f ||
            abs(opticalActivityVel) > 0.01f ||
            abs(thicknessScale - target.thicknessScale) > 0.004f ||
            abs(thicknessVel) > 0.01f ||
            abs(overallIntensity - target.overallIntensity) > 0.005f
    }

    fun reset() {
        initialized = false
        lastNanos = 0L
        stageVel = 0f
        opticHalfVel = 0f
        birefringenceVel = 0f
        cutTiltVel = 0f
        opticalActivityVel = 0f
        thicknessVel = 0f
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
            stageVel = 0f
            opticHalfAngleRad = target.opticHalfAngleRad
            opticHalfVel = 0f
            birefringence = target.birefringence
            birefringenceVel = 0f
            opticSign = target.opticSign
            cutTiltRad = target.cutTiltRad
            cutTiltVel = 0f
            cutAzimuthRad = target.cutAzimuthRad
            compensatorNm = target.compensatorNm
            analyzerAngleRad = target.analyzerAngleRad
            opticalActivityRad = target.opticalActivityRad
            opticalActivityVel = 0f
            dispersion = target.dispersion
            thicknessScale = target.thicknessScale
            thicknessVel = 0f
            overallIntensity = target.overallIntensity
            return target
        }

        val dt = ((nowNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.05).toFloat()
        lastNanos = nowNanos
        if (dt <= 0f) {
            return currentCopy(target)
        }

        // Natural angular frequency scales with song BPM so fast tracks feel snappy and ballads glide.
        val clampedBpm = bpm.coerceIn(55.0, 210.0).toFloat()
        val omega = (clampedBpm * 0.135f).coerceIn(10.5f, 24f)
        val zeta = 0.76f // lightly underdamped for silky optical overshoot on dramatic changes
        val fastAlpha = 1f - exp(-dt * omega * 0.85f)

        // Stage angle (angular spring over shortest path)
        val stageErr = shortestAngleDelta(stageAngleRad, target.stageAngleRad)
        stageVel += (omega * omega * stageErr - 2f * zeta * omega * stageVel) * dt
        stageAngleRad += stageVel * dt

        // Optic half-angle V (spring for fluid melatope splitting and cadential fusion)
        val vErr = target.opticHalfAngleRad - opticHalfAngleRad
        opticHalfVel += (omega * omega * vErr - 2f * zeta * omega * opticHalfVel) * dt
        opticHalfAngleRad = (opticHalfAngleRad + opticHalfVel * dt).coerceIn(0f, 0.62f)

        // Birefringence (critically damped spring)
        val dnErr = target.birefringence - birefringence
        birefringenceVel += (omega * omega * dnErr - 2f * 0.92f * omega * birefringenceVel) * dt
        birefringence = (birefringence + birefringenceVel * dt).coerceIn(0.012f, 0.105f)

        // Crystal cut tilt + azimuth
        if (cutTiltRad < 0.005f && target.cutTiltRad >= 0.005f) {
            cutAzimuthRad = target.cutAzimuthRad
        } else {
            cutAzimuthRad += shortestAngleDelta(cutAzimuthRad, target.cutAzimuthRad) * fastAlpha
        }
        val tiltErr = target.cutTiltRad - cutTiltRad
        cutTiltVel += (omega * omega * tiltErr - 2f * 0.82f * omega * cutTiltVel) * dt
        cutTiltRad = (cutTiltRad + cutTiltVel * dt).coerceIn(0f, 0.52f)

        // Optical activity / Airy spiral spring (snappier response to melody notes)
        val rhoOmega = omega * 1.25f
        val rhoErr = target.opticalActivityRad - opticalActivityRad
        opticalActivityVel += (rhoOmega * rhoOmega * rhoErr - 2f * 0.78f * rhoOmega * opticalActivityVel) * dt
        opticalActivityRad = (opticalActivityRad + opticalActivityVel * dt).coerceIn(-1.6f, 1.6f)

        // Thickness breathing spring (tracks melody leaps & beat waves fluidly)
        val thOmega = omega * 1.3f
        val thErr = target.thicknessScale - thicknessScale
        thicknessVel += (thOmega * thOmega * thErr - 2f * 0.74f * thOmega * thicknessVel) * dt
        thicknessScale = (thicknessScale + thicknessVel * dt).coerceIn(0.70f, 1.50f)

        opticSign += (target.opticSign - opticSign) * fastAlpha
        compensatorNm += (target.compensatorNm - compensatorNm) * fastAlpha
        analyzerAngleRad += shortestAngleDelta(analyzerAngleRad, target.analyzerAngleRad) * fastAlpha
        dispersion += (target.dispersion - dispersion) * fastAlpha
        overallIntensity += (target.overallIntensity - overallIntensity) * fastAlpha

        return currentCopy(target)
    }

    private fun currentCopy(target: ConoscopicOpticalState): ConoscopicOpticalState = target.copy(
        stageAngleRad = stageAngleRad,
        opticHalfAngleRad = opticHalfAngleRad,
        birefringence = birefringence,
        opticSign = opticSign,
        cutTiltRad = cutTiltRad,
        cutAzimuthRad = cutAzimuthRad,
        compensatorNm = compensatorNm,
        analyzerAngleRad = analyzerAngleRad,
        opticalActivityRad = opticalActivityRad,
        dispersion = dispersion,
        thicknessScale = thicknessScale,
        overallIntensity = overallIntensity
    )

    private fun shortestAngleDelta(from: Float, to: Float): Float {
        var delta = (to - from) % (2f * PI.toFloat())
        if (delta > PI.toFloat()) delta -= 2f * PI.toFloat()
        if (delta < -PI.toFloat()) delta += 2f * PI.toFloat()
        return delta
    }
}

/**
 * Caches spectral line construction across frames where the active chord, melody note,
 * and visual settings have not changed, while still evaluating lightweight continuous beat/melody
 * breathing and precession every frame without reallocating spectral line lists (SR-11).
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
    private var lastPlaying: Boolean = false
    private var cachedLines: List<ConoscopicSpectralLine> = emptyList()
    private var cachedBaseState: ConoscopicOpticalState? = null

    fun targetStateAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences,
        isPlaying: Boolean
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
            preferences == lastPrefs &&
            isPlaying == lastPlaying

        if (!hit) {
            val frame = ConoscopicHarmonicMapper.targetFrameAtBeat(
                sectionData = sectionData,
                beat = beat,
                globalTranspose = globalTranspose,
                isSimpleMode = isSimpleMode,
                useRelativeIonianContext = useRelativeIonianContext,
                melodyChordBalance = melodyChordBalance,
                preferences = preferences,
                isPlaying = isPlaying
            )
            lastSection = sectionData
            lastChord = chord
            lastMelody = melody
            lastTranspose = globalTranspose
            lastSimpleMode = isSimpleMode
            lastLockInMajor = useRelativeIonianContext
            lastBalance = melodyChordBalance
            lastPrefs = preferences
            lastPlaying = isPlaying
            cachedBaseState = frame.opticalState
            cachedLines = frame.opticalState.lines
            return frame.opticalState
        }

        // Reuse cached spectral line list while updating continuous beat-synced optical motion
        val base = cachedBaseState!!
        if (!isPlaying || chord == null) return base

        val degToRad = (PI / 180.0).toFloat()
        val signedFifths = if (useRelativeIonianContext) {
            chord.signedFifthsFromMajor
        } else {
            chord.signedFifthsFromKey
        }
        val baseStageDeg = ConoscopicHarmonicMapper.stageRotationDegForFifths(
            signedFifths,
            chord.hasTritone,
            chord.hasLeadingTone
        )
        val livePhase = (beat - 1.0) * PI
        val precessionDeg = (sin(livePhase) * (2.5f + 13.5f * chord.harmonicTension)).toFloat()

        val chordDuration = (chord.endBeat - chord.startBeat).coerceAtLeast(0.25)
        val chordProgress = ((beat - chord.startBeat) / chordDuration).toFloat().coerceIn(0f, 1f)
        val onsetSurge = 0.16f * exp(-4.0f * chordProgress)
        val beatPulse = cos((beat - 1.0) * 2.0 * PI).toFloat() * (0.035f + 0.065f * chord.harmonicTension)

        var melodyThicknessOffset = 0f
        if (melody != null) {
            val melProgress = ((beat - melody.startBeat) /
                (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)).toFloat().coerceIn(0f, 1f)
            val melEnv = exp(-2.8f * melProgress)
            val leapFactor = (melody.intervalFromPrevSemitones.coerceIn(-12, 12) / 12f)
            val pitchHeightFactor = ((melody.midiNote - 64f) / 18f).coerceIn(-0.6f, 0.8f)
            melodyThicknessOffset = (leapFactor * 0.22f * melEnv) + (pitchHeightFactor * 0.12f)
        }
        val thicknessScale = (1f + onsetSurge + beatPulse + melodyThicknessOffset).coerceIn(0.76f, 1.42f)
        val attackBrightness = 0.92f + 0.14f * exp(-4.5f * chordProgress) + 0.08f * chord.harmonicTension

        return base.copy(
            stageAngleRad = (baseStageDeg + precessionDeg) * degToRad,
            thicknessScale = thicknessScale,
            overallIntensity = attackBrightness,
            lines = cachedLines
        )
    }
}
