package com.acquiring.android

import androidx.compose.runtime.Immutable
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

internal enum class ConoscopicLayerTarget {
    COMBINED,
    CHORD_ONLY,
    MELODY_ONLY
}

/**
 * Mode-contextualized optical geometry for a chord, precomputed once for the chord's native
 * instantaneous mode (`nativeGeometry`) and once for the song's relative major (`majorLockedGeometry`)
 * so toggling Lock in Major updates 100% of optical variables alongside colors.
 */
@Immutable
internal data class ConoscopicModalGeometry(
    val rootScaleDegree: Int,
    val signedFifths: Int,
    val hasLeadingTone: Boolean,
    val hasSubdominantFour: Boolean,
    val hasModalCharacteristicTone: Boolean,
    val chromaticToneCount: Int,
    val harmonicTension: Float,
    val opticHalfAngleDeg: Float,
    val opticSign: Float,
    val birefringence: Float,
    val plateThicknessScale: Float,
    val cutTiltDeg: Float,
    val cutAzimuthRad: Float,
    val baseOpticalActivityRad: Float,
    val dispersion: Float,
    val crystalSpec: HarmonicCrystalSpec
)

@Immutable
internal data class ConoscopicChordSnapshot(
    val startBeat: Double,
    val endBeat: Double,
    val key: KeyInfo,
    val relativeIonianKey: KeyInfo,
    val romanDisplay: RomanNumeralDisplay,
    val relativeIonianRomanDisplay: RomanNumeralDisplay,
    val fullMidiNotes: IntArray,
    val chordPitchClasses: IntArray,
    val triadPitchClasses: IntArray,
    val toneSemitonesFromKey: IntArray,
    val toneSemitonesFromMajor: IntArray,
    val toneDegreesInKey: IntArray,
    val toneDegreesInMajor: IntArray,
    val toneAlterationsInKey: IntArray,
    val toneAlterationsInMajor: IntArray,
    val toneChromaticInKey: BooleanArray,
    val toneChromaticInMajor: BooleanArray,
    val toneLabelsInKey: Array<String>,
    val toneLabelsInMajor: Array<String>,
    val rootMidiNote: Int?,
    val rootSemitonesFromKey: Int,
    val rootSemitonesFromMajor: Int,
    val rootDegreeInMajor: Int,
    val rootAlterationInKey: Int,
    val rootAlterationInMajor: Int,
    val rootLabelInKey: String,
    val rootLabelInMajor: String,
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
    val dispersion: Float,
    val nativeGeometry: ConoscopicModalGeometry,
    val majorLockedGeometry: ConoscopicModalGeometry
) {
    fun geometry(useRelativeIonianContext: Boolean): ConoscopicModalGeometry =
        if (useRelativeIonianContext) majorLockedGeometry else nativeGeometry
}

@Immutable
internal data class ConoscopicMelodySnapshot(
    val startBeat: Double,
    val endBeat: Double,
    val key: KeyInfo,
    val midiNote: Int,
    val scaleDegreeNum: Int,
    val scaleDegreeLabel: String,
    val modalAlterationInKey: Int,
    val majorScaleDegreeNum: Int,
    val majorScaleDegreeLabel: String,
    val modalAlterationInMajor: Int,
    val isChromatic: Boolean,
    val isChromaticInMajor: Boolean,
    val isModalCharacteristic: Boolean,
    val semitonesFromKey: Int,
    val semitonesFromMajor: Int,
    val intervalFromPrevSemitones: Int,
    val prevMidiNote: Int?,
    val prevSemitonesFromKey: Int?,
    val prevSemitonesFromMajor: Int?,
    val prevScaleDegreeNum: Int?,
    val prevMajorScaleDegreeNum: Int?,
    val prevIsChromatic: Boolean,
    val prevEndBeat: Double?
)

@Immutable
internal class ConoscopicSectionData(
    val chords: List<ConoscopicChordSnapshot>,
    val melodyNotes: List<ConoscopicMelodySnapshot>,
    val openingKey: KeyInfo,
    val keys: List<KeyInfoWithBeat> = listOf(KeyInfoWithBeat(openingKey, 1.0)),
    val ionianContextKey: KeyInfo = relativeIonianKey(openingKey)
) {
    fun keyAtBeat(beat: Double): KeyInfo = keys.keyAtBeat(beat)
    fun chordAtBeat(beat: Double): ConoscopicChordSnapshot? {
        val idx = chordIndexAtBeat(beat, -1)
        return if (idx >= 0) chords[idx] else null
    }

    fun melodyAtBeat(beat: Double): ConoscopicMelodySnapshot? {
        val idx = melodyIndexAtBeat(beat, -1)
        return if (idx >= 0) melodyNotes[idx] else null
    }

    internal fun chordIndexAtBeat(beat: Double, hintIndex: Int): Int {
        if (hintIndex in chords.indices) {
            val h = chords[hintIndex]
            if (h.startBeat <= beat && beat < h.endBeat &&
                (hintIndex == chords.lastIndex || chords[hintIndex + 1].startBeat > beat)
            ) {
                return hintIndex
            }
            val next = hintIndex + 1
            if (next in chords.indices) {
                val n = chords[next]
                if (n.startBeat <= beat && beat < n.endBeat &&
                    (next == chords.lastIndex || chords[next + 1].startBeat > beat)
                ) {
                    return next
                }
            }
        }
        val idx = lastChordIndexAtOrBefore(beat)
        for (i in idx downTo 0) {
            if (beat < chords[i].endBeat) return i
        }
        return -1
    }

    internal fun melodyIndexAtBeat(beat: Double, hintIndex: Int): Int {
        if (hintIndex in melodyNotes.indices) {
            val h = melodyNotes[hintIndex]
            if (h.startBeat <= beat && beat < h.endBeat &&
                (hintIndex == melodyNotes.lastIndex || melodyNotes[hintIndex + 1].startBeat > beat)
            ) {
                return hintIndex
            }
            val next = hintIndex + 1
            if (next in melodyNotes.indices) {
                val n = melodyNotes[next]
                if (n.startBeat <= beat && beat < n.endBeat &&
                    (next == melodyNotes.lastIndex || melodyNotes[next + 1].startBeat > beat)
                ) {
                    return next
                }
            }
        }
        val idx = lastMelodyIndexAtOrBefore(beat)
        for (i in idx downTo 0) {
            if (beat < melodyNotes[i].endBeat) return i
        }
        return -1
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

internal enum class ConoscopicMusicSource(val label: String) {
    BOTH("Both"),
    MELODY("Melody"),
    CHORDS("Chords")
}

@Immutable
internal data class ConoscopicVisualPreferences(
    val frequencyMode: ConoscopicFrequencyMode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
    val colorScheme: ConoscopicColorScheme = ConoscopicColorScheme.CONSONANCE,
    val compensator: ConoscopicCompensator = ConoscopicCompensator.TENTH_WAVE,
    val parallelPolars: Boolean = false,
    val musicSource: ConoscopicMusicSource = ConoscopicMusicSource.BOTH,
    val includeMelody: Boolean = true,
    val splitChordAndMelody: Boolean = true,
    val crispDiscreteBands: Boolean = true,
    val stageMode: ConoscopicStageMode = ConoscopicStageMode.OPTICS,
    val crystalStyle: CrystalVisualStyle = CrystalVisualStyle.GEM_3D,
    val showCrystalIndicatrix: Boolean = false,
    val showCrystalCutPlate: Boolean = false,
    val showCrystalOpticAxes: Boolean = false,
    val showCrosshairs: Boolean = true,
    val showHud: Boolean = true
) {
    val effectiveMusicSource: ConoscopicMusicSource
        get() = if (!includeMelody && musicSource == ConoscopicMusicSource.BOTH) {
            ConoscopicMusicSource.CHORDS
        } else {
            musicSource
        }

    val isDualEntityLayout: Boolean
        get() = effectiveMusicSource == ConoscopicMusicSource.BOTH && splitChordAndMelody

    val needsMelodyEvaluator: Boolean
        get() = effectiveMusicSource == ConoscopicMusicSource.MELODY || isDualEntityLayout

    val needsChordEvaluator: Boolean
        get() = effectiveMusicSource == ConoscopicMusicSource.CHORDS || isDualEntityLayout

    val needsCombinedEvaluator: Boolean
        get() = effectiveMusicSource == ConoscopicMusicSource.BOTH && !splitChordAndMelody

    val hasAnyCrystalGuide: Boolean
        get() = showCrystalIndicatrix || showCrystalCutPlate || showCrystalOpticAxes
}

@Immutable
internal data class ConoscopicHarmonicFrame(
    val opticalState: ConoscopicOpticalState,
    /** Sounding musical pitch lines for HUD display (kept distinct from broadband Michel-Levy bands). */
    val hudLines: List<ConoscopicSpectralLine>,
    val activeChord: ConoscopicChordSnapshot?,
    val activeMelody: ConoscopicMelodySnapshot?,
    val activeRomanDisplay: RomanNumeralDisplay?,
    val activeMelodyDegreeLabel: String? = null,
    val stageAngleDeg: Float,
    val opticAxialAngle2VDeg: Float,
    val birefringence: Float,
    val opticSign: Float,
    val cutTiltDeg: Float,
    val opticalActivityDeg: Float,
    val peakConsonanceLcm: Int? = null,
    /** Effective instantaneous scale (`"major"` when locked in Major; active mode when unlocked). */
    val effectiveScale: String = "major"
)

internal object ConoscopicHarmonicMapper {
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    private const val RAD_TO_DEG = (180.0 / PI).toFloat()

    // Major-scale reference intervals and chromatic mapping for semitones 0..11
    private val MAJOR_INTERVALS = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    // Published Krumhansl & Kessler (1982) listener probe-tone stability ratings (1..7) indexed by semitones 0..11
    private val KK_MAJOR_STABILITY = floatArrayOf(
        6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f
    )
    private val KK_MINOR_STABILITY = floatArrayOf(
        6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f
    )
    private val MAJOR_DEGREE_BY_SEMITONE = intArrayOf(1, 2, 2, 3, 3, 4, 4, 5, 6, 6, 7, 7)
    private val MAJOR_ALTERATION_BY_SEMITONE = intArrayOf(0, -1, 0, -1, 0, 0, 1, 0, -1, 0, -1, 0)
    private val MAJOR_CHROMATIC_BY_SEMITONE = booleanArrayOf(
        false, true, false, true, false, false, true, false, true, false, true, false
    )
    private val MAJOR_DEGREE_LABEL_BY_SEMITONE = arrayOf(
        "1\u0302", "♭2\u0302", "2\u0302", "♭3\u0302", "3\u0302", "4\u0302",
        "♯4\u0302", "5\u0302", "♭6\u0302", "6\u0302", "♭7\u0302", "7\u0302"
    )

    private data class ModalDegreeInfo(
        val degree: Int,
        val modalAlteration: Int,
        val isChromatic: Boolean,
        val label: String
    )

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

    private fun formatModalDegreeLabel(degree: Int, modalAlteration: Int): String {
        val prefix = when {
            modalAlteration < 0 -> "♭"
            modalAlteration > 0 -> "♯"
            else -> ""
        }
        return "$prefix$degree\u0302"
    }

    private fun analyzeDegreeInScale(semitones: Int, scaleIntervals: List<Int>): ModalDegreeInfo {
        val semi = Math.floorMod(semitones, 12)
        val exactIdx = scaleIntervals.indexOf(semi)
        if (exactIdx >= 0) {
            val degree = exactIdx + 1
            val alt = (semi - MAJOR_INTERVALS[exactIdx]).coerceIn(-1, 1)
            return ModalDegreeInfo(
                degree = degree,
                modalAlteration = alt,
                isChromatic = false,
                label = formatModalDegreeLabel(degree, alt)
            )
        }
        val degree = MAJOR_DEGREE_BY_SEMITONE[semi]
        val alt = MAJOR_ALTERATION_BY_SEMITONE[semi]
        return ModalDegreeInfo(
            degree = degree,
            modalAlteration = alt,
            isChromatic = true,
            label = MAJOR_DEGREE_LABEL_BY_SEMITONE[semi]
        )
    }

    /**
     * Combines tonic consonance and worst pairwise interval consonance against simultaneously
     * sounding partner pitches (`50%` tonic Tenney height + `50%` worst pairwise interval Tenney
     * height), returning `(effectiveNormalizedT, displayMaxLcm)`.
     */
    private fun effectiveConsonanceForPitch(
        midiNote: Int,
        semitonesFromTonic: Int,
        partnerMidis: List<Int>
    ): Pair<Float, Int> {
        val tonicLcm = ConoscopicOptics.justIntonationLcm(semitonesFromTonic)
        val tTonic = ConoscopicOptics.consonanceNormalized(tonicLcm)
        var worstPairLcm = 0
        for (partner in partnerMidis) {
            val diff = abs(partner - midiNote) % 12
            if (diff == 0) continue
            val pairLcm = ConoscopicOptics.justIntonationLcm(diff)
            if (pairLcm > worstPairLcm) worstPairLcm = pairLcm
        }
        if (worstPairLcm == 0) {
            return tTonic to tonicLcm
        }
        val tPair = ConoscopicOptics.consonanceNormalized(worstPairLcm)
        val tEffective = (0.50f * tTonic + 0.50f * tPair).coerceIn(0f, 1f)
        return tEffective to maxOf(tonicLcm, worstPairLcm)
    }

    private fun applyDiscreteBandStagger(
        lines: List<ConoscopicSpectralLine>,
        preferences: ConoscopicVisualPreferences
    ): Pair<List<ConoscopicSpectralLine>, Float> {
        val useCrisp = preferences.crispDiscreteBands &&
            preferences.colorScheme != ConoscopicColorScheme.MICHEL_LEVY
        if (!useCrisp) {
            return lines.map { it.copy(phaseOffsetRad = 0f) } to CONOSCOPIC_BLEND_BAND_SHARPNESS
        }
        val count = lines.size.coerceAtLeast(1)
        val step = (PI / count.toDouble()).toFloat()
        val staggered = lines.mapIndexed { idx, line ->
            line.copy(phaseOffsetRad = idx * step)
        }
        return staggered to CONOSCOPIC_CRISP_BAND_SHARPNESS
    }

    private fun formatScaleDegreeBadge(sd: String): String {
        val trimmed = sd.trim()
        if (trimmed.isEmpty()) return "1\u0302"
        val normalized = trimmed.replace('b', '♭').replace('#', '♯')
        return "$normalized\u0302"
    }

    /**
     * Precomputes all chord and melody harmonic descriptors — including scale degrees, tonic-relative
     * semitones (for Just Intonation LCM consonance and Sacred Ring colors), and melodic interval
     * links — once per section so the 60 Hz visualizer loop performs zero JSON parsing.
     */
    fun buildSectionData(
        section: ExtractedSection,
        melody: List<MelodyNote>,
        songIonianKey: KeyInfo? = null
    ): ConoscopicSectionData {
        val keys = section.getKeys()
        val openingKey = keys.keyAtBeat(1.0)
        val ionianContextKey = songIonianKey ?: relativeIonianKey(openingKey)
        val ionianTonicPc = tonicPitchClass(ionianContextKey)
        val majorIntervals = MusicTheory.SCALE_INTERVALS["major"]!!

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
                val signedMajorFifths = signedFifthsDistance(ionianTonicPc, rootPc)

                val chordPcs = fullNotes.map { Math.floorMod(it, 12) }.distinct().toIntArray()
                val triadPcs = (voicing?.tones
                    ?.filter { it.degree == 1 || it.degree == 3 || it.degree == 5 }
                    ?.map { Math.floorMod(it.midi, 12) }
                    ?.distinct()
                    ?.takeIf { it.isNotEmpty() }
                    ?: chordPcs.take(3))
                    .toIntArray()

                val scaleIntervals = MusicTheory.SCALE_INTERVALS[canonicalScaleName(key.scale)] ?: majorIntervals
                val scalePcSet = scaleIntervals.map { Math.floorMod(keyTonicPc + it, 12) }.toSet()
                val majorPcSet = majorIntervals.map { Math.floorMod(ionianTonicPc + it, 12) }.toSet()

                val toneSemiKey = IntArray(fullNotes.size)
                val toneSemiMajor = IntArray(fullNotes.size)
                val toneDegKey = IntArray(fullNotes.size)
                val toneDegMajor = IntArray(fullNotes.size)
                val toneAltKey = IntArray(fullNotes.size)
                val toneAltMajor = IntArray(fullNotes.size)
                val toneChromKey = BooleanArray(fullNotes.size)
                val toneChromMajor = BooleanArray(fullNotes.size)
                val toneLblKey = Array(fullNotes.size) { "1\u0302" }
                val toneLblMajor = Array(fullNotes.size) { "1\u0302" }
                for (i in fullNotes.indices) {
                    val pc = Math.floorMod(fullNotes[i], 12)
                    val sKey = Math.floorMod(pc - keyTonicPc, 12)
                    val sMaj = Math.floorMod(pc - ionianTonicPc, 12)
                    toneSemiKey[i] = sKey
                    toneSemiMajor[i] = sMaj
                    val keyInfo = analyzeDegreeInScale(sKey, scaleIntervals)
                    toneDegKey[i] = keyInfo.degree
                    toneAltKey[i] = keyInfo.modalAlteration
                    toneChromKey[i] = keyInfo.isChromatic
                    toneLblKey[i] = keyInfo.label
                    toneDegMajor[i] = MAJOR_DEGREE_BY_SEMITONE[sMaj]
                    toneAltMajor[i] = MAJOR_ALTERATION_BY_SEMITONE[sMaj]
                    toneChromMajor[i] = MAJOR_CHROMATIC_BY_SEMITONE[sMaj]
                    toneLblMajor[i] = MAJOR_DEGREE_LABEL_BY_SEMITONE[sMaj]
                }

                val rootSemiKey = Math.floorMod(rootPc - keyTonicPc, 12)
                val rootSemiMajor = Math.floorMod(rootPc - ionianTonicPc, 12)
                val rootKeyInfo = analyzeDegreeInScale(rootSemiKey, scaleIntervals)
                val rootDegMajor = MAJOR_DEGREE_BY_SEMITONE[rootSemiMajor]
                val rootAltMajor = MAJOR_ALTERATION_BY_SEMITONE[rootSemiMajor]
                val rootLblMajor = MAJOR_DEGREE_LABEL_BY_SEMITONE[rootSemiMajor]

                val rootDegree = ((chord["root"] as? JsonPrimitive)?.intOrNull ?: rootKeyInfo.degree).coerceIn(1, 7)
                val hasTritone = containsTritone(chordPcs)
                val inversion = ((chord["inversion"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 3)
                val pedal = (chord["pedal"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                val hasPedal = pedal != null

                val nativeGeom = buildModalGeometry(
                    chord = chord,
                    keyScale = key.scale,
                    tonicPc = keyTonicPc,
                    scalePcSet = scalePcSet,
                    chordPcs = chordPcs,
                    voicedNoteCount = fullNotes.size,
                    rootDegree = rootDegree,
                    signedFifths = signedKeyFifths,
                    hasTritone = hasTritone,
                    inversion = inversion,
                    hasPedal = hasPedal,
                    chordQuality = resolvedRoot?.chordQuality,
                    isMajorLocked = false
                )
                val majorLockedGeom = buildModalGeometry(
                    chord = chord,
                    keyScale = "major",
                    tonicPc = ionianTonicPc,
                    scalePcSet = majorPcSet,
                    chordPcs = chordPcs,
                    voicedNoteCount = fullNotes.size,
                    rootDegree = rootDegMajor,
                    signedFifths = signedMajorFifths,
                    hasTritone = hasTritone,
                    inversion = inversion,
                    hasPedal = hasPedal,
                    chordQuality = resolvedRoot?.chordQuality,
                    isMajorLocked = true
                )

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
                        triadPitchClasses = triadPcs,
                        toneSemitonesFromKey = toneSemiKey,
                        toneSemitonesFromMajor = toneSemiMajor,
                        toneDegreesInKey = toneDegKey,
                        toneDegreesInMajor = toneDegMajor,
                        toneAlterationsInKey = toneAltKey,
                        toneAlterationsInMajor = toneAltMajor,
                        toneChromaticInKey = toneChromKey,
                        toneChromaticInMajor = toneChromMajor,
                        toneLabelsInKey = toneLblKey,
                        toneLabelsInMajor = toneLblMajor,
                        rootMidiNote = rootMidi,
                        rootSemitonesFromKey = rootSemiKey,
                        rootSemitonesFromMajor = rootSemiMajor,
                        rootDegreeInMajor = rootDegMajor,
                        rootAlterationInKey = rootKeyInfo.modalAlteration,
                        rootAlterationInMajor = rootAltMajor,
                        rootLabelInKey = rootKeyInfo.label,
                        rootLabelInMajor = rootLblMajor,
                        bassMidiNote = bassMidi,
                        rootScaleDegree = rootDegree,
                        signedFifthsFromKey = signedKeyFifths,
                        signedFifthsFromMajor = signedMajorFifths,
                        inversion = inversion,
                        hasPedal = hasPedal,
                        hasLeadingTone = nativeGeom.hasLeadingTone,
                        hasSubdominantFour = nativeGeom.hasSubdominantFour,
                        hasTritone = hasTritone,
                        chromaticToneCount = nativeGeom.chromaticToneCount,
                        harmonicTension = nativeGeom.harmonicTension,
                        opticHalfAngleDeg = nativeGeom.opticHalfAngleDeg,
                        opticSign = nativeGeom.opticSign,
                        birefringence = nativeGeom.birefringence,
                        cutTiltDeg = nativeGeom.cutTiltDeg,
                        cutAzimuthRad = nativeGeom.cutAzimuthRad,
                        baseOpticalActivityRad = nativeGeom.baseOpticalActivityRad,
                        dispersion = nativeGeom.dispersion,
                        nativeGeometry = nativeGeom,
                        majorLockedGeometry = majorLockedGeom
                    )
                )
            }
        }.sortedBy { it.startBeat }

        val rawMelody = melody
            .filter { !it.isRest && it.duration.isFinite() && it.duration > 0.0 }
            .sortedBy { normalizePlaybackBeat(it.beat) }

        var previousSnap: ConoscopicMelodySnapshot? = null
        val melodySnapshots = buildList {
            rawMelody.forEach { note ->
                val startBeat = normalizePlaybackBeat(note.beat)
                val key = keys.keyAtBeat(startBeat)
                val midi = MusicTheory.getMidiNote(note.sd, note.octave, key)
                if (midi > 0) {
                    val keyTonicPc = tonicPitchClass(key)
                    val semiKey = Math.floorMod(midi - keyTonicPc, 12)
                    val semiMaj = Math.floorMod(midi - ionianTonicPc, 12)
                    val scaleIntervals = MusicTheory.SCALE_INTERVALS[canonicalScaleName(key.scale)] ?: majorIntervals
                    val keyInfo = analyzeDegreeInScale(semiKey, scaleIntervals)
                    val profile = ConoscopicOptics.modalProfileForScale(key.scale)
                    val hasExplicitAccidental = note.sd.any { it == 'b' || it == '#' || it == '♭' || it == '♯' }
                    val isChrom = keyInfo.isChromatic || hasExplicitAccidental
                    val majDeg = MAJOR_DEGREE_BY_SEMITONE[semiMaj]
                    val majAlt = MAJOR_ALTERATION_BY_SEMITONE[semiMaj]
                    val majChrom = MAJOR_CHROMATIC_BY_SEMITONE[semiMaj]
                    val isModalChar = profile.characteristicSemitones.any { it == semiKey }
                    val prev = previousSnap
                    val snap = ConoscopicMelodySnapshot(
                        startBeat = startBeat,
                        endBeat = startBeat + note.duration,
                        key = key,
                        midiNote = midi,
                        scaleDegreeNum = keyInfo.degree,
                        scaleDegreeLabel = keyInfo.label,
                        modalAlterationInKey = keyInfo.modalAlteration,
                        majorScaleDegreeNum = majDeg,
                        majorScaleDegreeLabel = MAJOR_DEGREE_LABEL_BY_SEMITONE[semiMaj],
                        modalAlterationInMajor = majAlt,
                        isChromatic = isChrom,
                        isChromaticInMajor = majChrom,
                        isModalCharacteristic = isModalChar,
                        semitonesFromKey = semiKey,
                        semitonesFromMajor = semiMaj,
                        intervalFromPrevSemitones = prev?.let { midi - it.midiNote } ?: 0,
                        prevMidiNote = prev?.midiNote,
                        prevSemitonesFromKey = prev?.semitonesFromKey,
                        prevSemitonesFromMajor = prev?.semitonesFromMajor,
                        prevScaleDegreeNum = prev?.scaleDegreeNum,
                        prevMajorScaleDegreeNum = prev?.majorScaleDegreeNum,
                        prevIsChromatic = prev?.isChromatic ?: false,
                        prevEndBeat = prev?.endBeat
                    )
                    previousSnap = snap
                    add(snap)
                }
            }
        }

        return ConoscopicSectionData(
            chords = chordSnapshots,
            melodyNotes = melodySnapshots,
            openingKey = openingKey,
            keys = keys,
            ionianContextKey = ionianContextKey
        )
    }

    private fun buildModalGeometry(
        chord: JsonObject,
        keyScale: String,
        tonicPc: Int,
        scalePcSet: Set<Int>,
        chordPcs: IntArray,
        voicedNoteCount: Int,
        rootDegree: Int,
        signedFifths: Int,
        hasTritone: Boolean,
        inversion: Int,
        hasPedal: Boolean,
        chordQuality: String?,
        isMajorLocked: Boolean
    ): ConoscopicModalGeometry {
        val profile = ConoscopicOptics.modalProfileForScale(keyScale)
        val leadingTonePc = Math.floorMod(tonicPc + 11, 12)
        val fourthPc = Math.floorMod(tonicPc + 5, 12)
        val hasLeadingTone = chordPcs.any { it == leadingTonePc }
        val hasSubdominantFour = chordPcs.any { it == fourthPc }
        val hasModalChar = chordPcs.any { pc ->
            val semi = Math.floorMod(pc - tonicPc, 12)
            profile.characteristicSemitones.any { it == semi }
        }
        val chromaticToneCount = chordPcs.count { it !in scalePcSet }

        val harmonicTension = computeHarmonicTension(
            chord = chord,
            rootDegree = rootDegree,
            signedFifths = signedFifths,
            hasLeadingTone = hasLeadingTone,
            hasSubdominantFour = hasSubdominantFour,
            hasModalCharacteristicTone = hasModalChar,
            hasTritone = hasTritone,
            chromaticToneCount = chromaticToneCount,
            inversion = inversion
        )
        val opticSign = computeOpticSign(chordQuality, keyScale)
        val borrowedMode = if (isMajorLocked) null else borrowedModeName(chord["borrowed"], keyScale)
        val isThirdlessDyad = isPowerDyadChord(chord, hasTritone, chromaticToneCount, borrowedMode != null)

        val opticHalfAngleDeg = computeOpticHalfAngleDeg(
            chord = chord,
            keyScale = keyScale,
            rootDegree = rootDegree,
            hasLeadingTone = hasLeadingTone,
            hasSubdominantFour = hasSubdominantFour,
            hasModalCharacteristicTone = hasModalChar,
            hasTritone = hasTritone,
            chromaticToneCount = chromaticToneCount,
            isMajorLocked = isMajorLocked,
            chordQuality = chordQuality,
            inversion = inversion,
            opticSign = opticSign
        )

        // Authoritative forward CrystalSystem from harmonic function & quality ONLY (never cutTilt!)
        val twoVDeg = opticHalfAngleDeg * 2f
        val crystalSystem = when {
            isThirdlessDyad && rootDegree == 1 -> CrystalSystem.TETRAGONAL
            twoVDeg < 4f && opticSign >= 0f -> CrystalSystem.TETRAGONAL
            twoVDeg < 4f && opticSign < 0f -> CrystalSystem.HEXAGONAL
            twoVDeg >= 52f -> CrystalSystem.TRICLINIC
            twoVDeg >= 38f -> CrystalSystem.MONOCLINIC
            else -> CrystalSystem.ORTHORHOMBIC
        }

        // Intrinsic birefringence stays physically steady; extensions add plate thickness layers (1 per note)
        val birefringence = CONOSCOPIC_BASE_BIREFRINGENCE
        val plateThicknessScale = computePlateThicknessScale(chord, voicedNoteCount)

        // Inversion -> cut tilt ONLY, always perpendicular to the crystal eye line (cutAzimuth = +90 deg)
        val cutTiltDeg = computeCutTiltDeg(inversion = inversion, hasPedal = hasPedal)
        val cutAzimuthRad = (PI / 2.0).toFloat()

        // Optic-axis dispersion: Dorian = 0; borrowed chords take the borrowed mode's dispersion
        val effectiveDispersion = if (borrowedMode != null) {
            ConoscopicOptics.modalProfileForScale(borrowedMode).opticAxisDispersion
        } else {
            profile.opticAxisDispersion
        }

        // Chords keep rho = 0 so biaxial melatope eyes remain crisp and dark (rho is melody-only)
        val baseOpticalActivityRad = 0f
        val stageAngleDeg = stageRotationDegForFifths(signedFifths)

        val crystalSpec = HarmonicCrystalSpec(
            system = crystalSystem,
            opticSign = opticSign,
            opticHalfAngleDeg = opticHalfAngleDeg,
            birefringence = birefringence,
            opticAxisDispersion = effectiveDispersion,
            plateThicknessScale = plateThicknessScale,
            cutTiltDeg = cutTiltDeg,
            stageAngleDeg = stageAngleDeg,
            opticalActivityRad = baseOpticalActivityRad,
            isThirdlessDyad = isThirdlessDyad
        )

        return ConoscopicModalGeometry(
            rootScaleDegree = rootDegree,
            signedFifths = signedFifths,
            hasLeadingTone = hasLeadingTone,
            hasSubdominantFour = hasSubdominantFour,
            hasModalCharacteristicTone = hasModalChar,
            chromaticToneCount = chromaticToneCount,
            harmonicTension = harmonicTension,
            opticHalfAngleDeg = opticHalfAngleDeg,
            opticSign = opticSign,
            birefringence = birefringence,
            plateThicknessScale = plateThicknessScale,
            cutTiltDeg = cutTiltDeg,
            cutAzimuthRad = cutAzimuthRad,
            baseOpticalActivityRad = baseOpticalActivityRad,
            dispersion = effectiveDispersion,
            crystalSpec = crystalSpec
        )
    }

    internal fun activeArpeggioToneIndex(
        chord: ConoscopicChordSnapshot?,
        beat: Double,
        isSimpleMode: Boolean,
        arpeggiateCycles: Double
    ): Int {
        if (chord == null || isSimpleMode || arpeggiateCycles <= 0.0 || chord.fullMidiNotes.size <= 1) {
            return -1
        }
        val elapsedBeats = (beat - chord.startBeat).coerceAtLeast(0.0)
        return arpeggioToneIndex(elapsedBeats, chord.fullMidiNotes.size, arpeggiateCycles)
    }

    /**
     * Evaluates the instantaneous target [ConoscopicHarmonicFrame] at [beat] in Combined mode.
     */
    fun targetFrameAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences,
        isPlaying: Boolean = false,
        arpeggiateCycles: Double = 0.0
    ): ConoscopicHarmonicFrame = evaluateHarmonicFrame(
        sectionData = sectionData,
        beat = beat,
        globalTranspose = globalTranspose,
        isSimpleMode = isSimpleMode,
        useRelativeIonianContext = useRelativeIonianContext,
        melodyChordBalance = melodyChordBalance,
        preferences = preferences,
        includeMelodyOverlay = preferences.includeMelody,
        isPlaying = isPlaying,
        arpeggiateCycles = arpeggiateCycles
    )

    /**
     * Evaluates the dedicated pure-harmony [ConoscopicHarmonicFrame] for the Chord aperture in Split mode
     * (strictly invariant to melody notes).
     */
    fun targetChordFrameAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences,
        isPlaying: Boolean = false,
        arpeggiateCycles: Double = 0.0
    ): ConoscopicHarmonicFrame = evaluateHarmonicFrame(
        sectionData = sectionData,
        beat = beat,
        globalTranspose = globalTranspose,
        isSimpleMode = isSimpleMode,
        useRelativeIonianContext = useRelativeIonianContext,
        melodyChordBalance = melodyChordBalance,
        preferences = preferences,
        includeMelodyOverlay = false,
        isPlaying = isPlaying,
        arpeggiateCycles = arpeggiateCycles
    )

    /**
     * Evaluates the dedicated pure-melody [ConoscopicHarmonicFrame] for the Melody aperture in Split mode:
     * - Strictly monochromatic single optical frequency `nu_mel` for the currently playing melody note
     * - Scale-degree azimuth `alpha_stage` (`1 = 0 deg`, `5 = +42 deg`, `4 = -34 deg`, `7 = +48 deg`)
     * - Chord-tone vs non-chord-tone biaxial `2V` split (triad tones stay uniaxial; passing tones split)
     * - Pitch-height & leap-driven birefringence/breathing and contour-chirality SU(2) Airy spirals
     */
    fun targetMelodyFrameAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        useRelativeIonianContext: Boolean,
        preferences: ConoscopicVisualPreferences,
        isPlaying: Boolean = false,
        arpeggiateCycles: Double = 0.0
    ): ConoscopicHarmonicFrame {
        val melody = sectionData.melodyAtBeat(beat)
        val chord = sectionData.chordAtBeat(beat)
        val analyzerAngle = if (preferences.parallelPolars) 0f else (PI / 2.0).toFloat()
        val instantaneousKey = melody?.key ?: chord?.key ?: sectionData.keyAtBeat(beat)
        val effectiveKey = if (useRelativeIonianContext) sectionData.ionianContextKey else instantaneousKey
        val effectiveScale = effectiveKey.scale
        val modalProfile = ConoscopicOptics.modalProfileForScale(effectiveScale)
        val effectiveTonicPc = tonicPitchClass(effectiveKey)
        val openingTonicPc = tonicPitchClass(sectionData.openingKey)
        val viewRotationDeg = if (useRelativeIonianContext) {
            0f
        } else {
            15f * signedFifthsDistance(openingTonicPc, effectiveTonicPc)
        }

        if (melody == null) {
            val defaultSign = chord?.geometry(useRelativeIonianContext)?.opticSign
                ?: modalProfile.defaultOpticSign
            val restSpec = HarmonicCrystalSpec(
                system = CrystalSystem.ISOMETRIC,
                opticSign = defaultSign,
                opticHalfAngleDeg = 0f,
                birefringence = 0f,
                opticAxisDispersion = 0f,
                plateThicknessScale = 1f,
                cutTiltDeg = 0f,
                stageAngleDeg = 45f,
                viewRotationDeg = viewRotationDeg,
                opticalActivityRad = 0f
            )
            val restingState = ConoscopicOpticalState(
                stageAngleRad = 45f * DEG_TO_RAD,
                opticHalfAngleRad = 0f,
                birefringence = 0f,
                opticSign = defaultSign,
                cutTiltRad = 0f,
                cutAzimuthRad = (PI / 2.0).toFloat(),
                polarizerAngleRad = 0f,
                analyzerAngleRad = analyzerAngle,
                compensatorNm = preferences.compensator.retardationNm,
                opticalActivityRad = 0f,
                dispersion = 0f,
                thicknessScale = 1f,
                bandSharpness = CONOSCOPIC_BLEND_BAND_SHARPNESS,
                overallIntensity = 0.14f,
                lines = emptyList(),
                viewRotationRad = viewRotationDeg * DEG_TO_RAD,
                crystalSpec = restSpec
            )
            return ConoscopicHarmonicFrame(
                opticalState = restingState,
                hudLines = emptyList(),
                activeChord = chord,
                activeMelody = null,
                activeRomanDisplay = null,
                activeMelodyDegreeLabel = null,
                stageAngleDeg = 45f,
                opticAxialAngle2VDeg = 0f,
                birefringence = 0f,
                opticSign = defaultSign,
                cutTiltDeg = 0f,
                opticalActivityDeg = 0f,
                peakConsonanceLcm = null,
                effectiveScale = effectiveScale
            )
        }

        val melDuration = (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)
        val melProgress = ((beat - melody.startBeat) / melDuration).toFloat().coerceIn(0f, 1f)
        val melEnv = exp(-3.2f * melProgress)

        val degNum = if (useRelativeIonianContext) melody.majorScaleDegreeNum else melody.scaleDegreeNum
        val degLabel = if (useRelativeIonianContext) melody.majorScaleDegreeLabel else melody.scaleDegreeLabel
        val modalAlt = if (useRelativeIonianContext) melody.modalAlterationInMajor else melody.modalAlterationInKey
        val isChrom = if (useRelativeIonianContext) melody.isChromaticInMajor else melody.isChromatic
        val semitones = if (useRelativeIonianContext) melody.semitonesFromMajor else melody.semitonesFromKey

        // Build strictly single monochromatic melody spectral line with unfolded octave-doubling ring frequency
        val rawLines = mutableListOf<ConoscopicSpectralLine>()
        val arpChordIdx = activeArpeggioToneIndex(chord, beat, isSimpleMode = false, arpeggiateCycles = arpeggiateCycles)
        val partnerMidis = buildList {
            if (chord != null) {
                if (arpChordIdx >= 0) {
                    add(chord.fullMidiNotes[arpChordIdx])
                } else {
                    chord.fullMidiNotes.forEach { add(it) }
                }
            }
        }
        val (melConsT, melConsLcm) = effectiveConsonanceForPitch(melody.midiNote, semitones, partnerMidis)
        val melodyAnchorMidi = 60 + effectiveTonicPc + globalTranspose
        val unfoldedRingFreq = ConoscopicOptics.midiToUnfoldedRingFrequencyTHz(
            midiNote = melody.midiNote + globalTranspose,
            anchorTonicMidi = melodyAnchorMidi
        )
        rawLines += ConoscopicOptics.makeSpectralLine(
            midiNote = melody.midiNote + globalTranspose,
            weight = 1.0f,
            mode = preferences.frequencyMode,
            isMelody = true,
            scheme = preferences.colorScheme,
            semitonesFromTonic = semitones,
            tonicAnchorMidi = melodyAnchorMidi,
            scaleDegreeNum = degNum,
            scaleDegreeLabel = degLabel,
            modalAlteration = modalAlt,
            isChromatic = isChrom,
            modalBrightness = modalProfile.brightnessNormalized,
            consonanceNormalizedOverride = melConsT,
            consonanceLcmOverride = melConsLcm,
            ringFrequencyTHzOverride = if (preferences.frequencyMode == ConoscopicFrequencyMode.OCTAVE_FOLDED) {
                unfoldedRingFreq
            } else {
                null
            }
        )

        val normalizedHudLines = normalizeAndMergeLines(rawLines)
        val (shaderLines, bandSharpness) = if (preferences.colorScheme == ConoscopicColorScheme.MICHEL_LEVY) {
            ConoscopicOptics.buildMichelLevyContinuum(
                normalizedHudLines,
                modalBrightness = modalProfile.brightnessNormalized
            ) to CONOSCOPIC_BLEND_BAND_SHARPNESS
        } else {
            applyDiscreteBandStagger(normalizedHudLines, preferences)
        }

        // Krumhansl-Kessler (1982) listener stability ratings -> 2V; non-chord tone drops one level (+14 deg);
        // completely independent of how the note was approached
        val melPc = Math.floorMod(melody.midiNote, 12)
        val isChordTone = chord?.chordPitchClasses?.any { it == melPc } ?: (degNum == 1 || degNum == 3 || degNum == 5)
        val twoVDeg = computeMelodyStabilityTwoVDeg(
            semitonesFromTonic = semitones,
            effectiveScale = effectiveScale,
            isChromatic = isChrom,
            isChordTone = isChordTone
        )
        val halfAngleDeg = (twoVDeg * 0.5f).coerceIn(0f, 30f)

        // Clock-hand stage azimuth: 45 deg + 15 deg per fifth from tonic, wobble capped at ±5 deg
        val melFifths = signedFifthsDistance(effectiveTonicPc, melPc)
        val baseStageDeg = stageRotationDegForFifths(melFifths)
        val precessionDeg = if (isPlaying) {
            val amp = (1.2f + 3.8f * (twoVDeg / 60f)).coerceIn(0f, 5f)
            (sin((beat - 1.0) * PI) * amp).toFloat()
        } else {
            0f
        }

        // Intrinsic birefringence & steady plate thickness (octave doubling comes from ringFrequencyTHz;
        // beat & attack modulate brightness ONLY)
        val birefringence = CONOSCOPIC_BASE_BIREFRINGENCE
        val thicknessScale = 1.0f

        // Direction -> handedness, leap size -> amount (melody only; visible via λ/10 compensator plate)
        val opticalActivityRad = computeMelodyOpticalActivityRad(melody = melody)
        val cutTiltDeg = 0f
        val cutAzimuthRad = (PI / 2.0).toFloat()

        val opticSign = when {
            isChrom -> -1f
            modalAlt < 0 -> -1f
            chord != null -> chord.geometry(useRelativeIonianContext).opticSign
            else -> modalProfile.defaultOpticSign
        }
        val dispersion = modalProfile.opticAxisDispersion
        val beatPulse = if (isPlaying) cos((beat - 1.0) * 2.0 * PI).toFloat() * 0.08f else 0f
        val intensity = (0.86f + 0.18f * melEnv + beatPulse).coerceIn(0.68f, 1.16f)

        val melSystem = when {
            twoVDeg < 5f && abs(opticalActivityRad) >= 0.10f -> CrystalSystem.TRIGONAL
            twoVDeg < 5f && opticSign >= 0f -> CrystalSystem.TETRAGONAL
            twoVDeg < 5f && opticSign < 0f -> CrystalSystem.HEXAGONAL
            twoVDeg >= 52f -> CrystalSystem.TRICLINIC
            twoVDeg >= 38f -> CrystalSystem.MONOCLINIC
            else -> CrystalSystem.ORTHORHOMBIC
        }
        val melSpec = HarmonicCrystalSpec(
            system = melSystem,
            opticSign = opticSign,
            opticHalfAngleDeg = halfAngleDeg,
            birefringence = birefringence,
            opticAxisDispersion = dispersion,
            plateThicknessScale = thicknessScale,
            cutTiltDeg = cutTiltDeg,
            stageAngleDeg = baseStageDeg,
            viewRotationDeg = viewRotationDeg,
            opticalActivityRad = opticalActivityRad
        )

        val opticalState = ConoscopicOpticalState(
            stageAngleRad = (baseStageDeg + precessionDeg) * DEG_TO_RAD,
            opticHalfAngleRad = halfAngleDeg * DEG_TO_RAD,
            birefringence = birefringence,
            opticSign = opticSign,
            cutTiltRad = 0f,
            cutAzimuthRad = cutAzimuthRad,
            polarizerAngleRad = 0f,
            analyzerAngleRad = analyzerAngle,
            compensatorNm = preferences.compensator.retardationNm,
            opticalActivityRad = opticalActivityRad,
            dispersion = dispersion,
            thicknessScale = thicknessScale,
            bandSharpness = bandSharpness,
            overallIntensity = intensity,
            lines = shaderLines,
            viewRotationRad = viewRotationDeg * DEG_TO_RAD,
            crystalSpec = melSpec
        )
        val peakLcm = if (preferences.colorScheme == ConoscopicColorScheme.CONSONANCE) {
            normalizedHudLines.mapNotNull { it.consonanceLcm }.maxOrNull()
        } else {
            null
        }
        return ConoscopicHarmonicFrame(
            opticalState = opticalState,
            hudLines = normalizedHudLines,
            activeChord = chord,
            activeMelody = melody,
            activeRomanDisplay = null,
            activeMelodyDegreeLabel = degLabel,
            stageAngleDeg = baseStageDeg + precessionDeg,
            opticAxialAngle2VDeg = halfAngleDeg * 2f,
            birefringence = birefringence,
            opticSign = opticSign,
            cutTiltDeg = cutTiltDeg,
            opticalActivityDeg = opticalState.opticalActivityRad * RAD_TO_DEG,
            peakConsonanceLcm = peakLcm,
            effectiveScale = effectiveScale
        )
    }

    private fun evaluateHarmonicFrame(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences,
        includeMelodyOverlay: Boolean,
        isPlaying: Boolean,
        arpeggiateCycles: Double = 0.0
    ): ConoscopicHarmonicFrame {
        val chord = sectionData.chordAtBeat(beat)
        val melody = if (includeMelodyOverlay) sectionData.melodyAtBeat(beat) else null
        val analyzerAngle = if (preferences.parallelPolars) 0f else (PI / 2.0).toFloat()
        val instantaneousKey = chord?.key ?: melody?.key ?: sectionData.keyAtBeat(beat)
        val effectiveKey = if (useRelativeIonianContext) sectionData.ionianContextKey else instantaneousKey
        val effectiveScale = effectiveKey.scale
        val modalProfile = ConoscopicOptics.modalProfileForScale(effectiveScale)
        val effectiveTonicPc = tonicPitchClass(effectiveKey)
        val openingTonicPc = tonicPitchClass(sectionData.openingKey)
        val viewRotationDeg = if (useRelativeIonianContext) {
            0f
        } else {
            15f * signedFifthsDistance(openingTonicPc, effectiveTonicPc)
        }

        val hudLines = buildSpectralLines(
            chord = chord,
            melody = melody,
            beat = beat,
            globalTranspose = globalTranspose,
            isSimpleMode = isSimpleMode,
            useRelativeIonianContext = useRelativeIonianContext,
            effectiveTonicPc = effectiveTonicPc,
            modalBrightness = modalProfile.brightnessNormalized,
            melodyChordBalance = melodyChordBalance,
            mode = preferences.frequencyMode,
            scheme = preferences.colorScheme,
            arpeggiateCycles = arpeggiateCycles
        )
        val (shaderLines, bandSharpness) = if (preferences.colorScheme == ConoscopicColorScheme.MICHEL_LEVY) {
            ConoscopicOptics.buildMichelLevyContinuum(
                hudLines,
                modalBrightness = modalProfile.brightnessNormalized
            ) to CONOSCOPIC_BLEND_BAND_SHARPNESS
        } else {
            applyDiscreteBandStagger(hudLines, preferences)
        }
        val peakLcm = if (preferences.colorScheme == ConoscopicColorScheme.CONSONANCE) {
            hudLines.mapNotNull { it.consonanceLcm }.maxOrNull()
        } else {
            null
        }

        if (chord == null) {
            val defaultSign = modalProfile.defaultOpticSign
            val melodyRho = melody?.let { computeMelodyOpticalActivityRad(melody = it) } ?: 0f
            val hasSound = hudLines.isNotEmpty()
            val restBirefringence = if (hasSound) CONOSCOPIC_BASE_BIREFRINGENCE else 0f
            val restHalfDeg = if (melody != null) {
                val semi = if (useRelativeIonianContext) melody.semitonesFromMajor else melody.semitonesFromKey
                val isChrom = if (useRelativeIonianContext) melody.isChromaticInMajor else melody.isChromatic
                computeMelodyStabilityTwoVDeg(semi, effectiveScale, isChrom, isChordTone = true) * 0.5f
            } else {
                0f
            }
            val restSystem = if (!hasSound) {
                CrystalSystem.ISOMETRIC
            } else if (restHalfDeg * 2f < 5f && abs(melodyRho) >= 0.10f) {
                CrystalSystem.TRIGONAL
            } else if (restHalfDeg * 2f < 5f) {
                if (defaultSign >= 0f) CrystalSystem.TETRAGONAL else CrystalSystem.HEXAGONAL
            } else if (restHalfDeg * 2f >= 52f) {
                CrystalSystem.TRICLINIC
            } else if (restHalfDeg * 2f >= 38f) {
                CrystalSystem.MONOCLINIC
            } else {
                CrystalSystem.ORTHORHOMBIC
            }
            val restSpec = HarmonicCrystalSpec(
                system = restSystem,
                opticSign = defaultSign,
                opticHalfAngleDeg = restHalfDeg,
                birefringence = restBirefringence,
                opticAxisDispersion = if (hasSound) modalProfile.opticAxisDispersion else 0f,
                plateThicknessScale = 1f,
                cutTiltDeg = 0f,
                stageAngleDeg = 45f,
                viewRotationDeg = viewRotationDeg,
                opticalActivityRad = melodyRho
            )
            val restingState = ConoscopicOpticalState(
                stageAngleRad = 45f * DEG_TO_RAD,
                opticHalfAngleRad = restHalfDeg * DEG_TO_RAD,
                birefringence = restBirefringence,
                opticSign = defaultSign,
                cutTiltRad = 0f,
                cutAzimuthRad = (PI / 2.0).toFloat(),
                polarizerAngleRad = 0f,
                analyzerAngleRad = analyzerAngle,
                compensatorNm = preferences.compensator.retardationNm,
                opticalActivityRad = melodyRho,
                dispersion = if (hasSound) modalProfile.opticAxisDispersion else 0f,
                thicknessScale = 1f,
                bandSharpness = bandSharpness,
                overallIntensity = if (hasSound) 0.84f else 0.14f,
                lines = shaderLines,
                viewRotationRad = viewRotationDeg * DEG_TO_RAD,
                crystalSpec = restSpec
            )
            return ConoscopicHarmonicFrame(
                opticalState = restingState,
                hudLines = hudLines,
                activeChord = null,
                activeMelody = melody,
                activeRomanDisplay = null,
                activeMelodyDegreeLabel = melody?.let {
                    if (useRelativeIonianContext) it.majorScaleDegreeLabel else it.scaleDegreeLabel
                },
                stageAngleDeg = 45f,
                opticAxialAngle2VDeg = restHalfDeg * 2f,
                birefringence = restBirefringence,
                opticSign = defaultSign,
                cutTiltDeg = 0f,
                opticalActivityDeg = melodyRho * RAD_TO_DEG,
                peakConsonanceLcm = peakLcm,
                effectiveScale = effectiveScale
            )
        }

        val geom = chord.geometry(useRelativeIonianContext)
        val baseStageDeg = stageRotationDegForFifths(geom.signedFifths)

        val chordDuration = (chord.endBeat - chord.startBeat).coerceAtLeast(0.25)
        val chordProgress = ((beat - chord.startBeat) / chordDuration).toFloat().coerceIn(0f, 1f)
        val livePhase = (beat - 1.0) * PI
        // Playing wobble strictly capped at ±5 deg so the clock-hand root direction stays crisp
        val precessionDeg = if (isPlaying) {
            val amp = (1.2f + 3.8f * geom.harmonicTension).coerceIn(0f, 5f)
            (sin(livePhase) * amp).toFloat()
        } else {
            0f
        }

        val melodyRhoRad = melody?.let { computeMelodyOpticalActivityRad(melody = it) } ?: 0f

        val arpIdx = activeArpeggioToneIndex(chord, beat, isSimpleMode, arpeggiateCycles)
        val arpSlotProgress = if (arpIdx >= 0) {
            arpeggioSlotProgress(
                (beat - chord.startBeat).coerceAtLeast(0.0),
                chord.fullMidiNotes.size,
                arpeggiateCycles
            ).toFloat()
        } else {
            1f
        }

        // Extensions define plate thickness (1 equal layer per note); beat & attack modulate brightness ONLY
        val thicknessScale = geom.plateThicknessScale
        val onsetBrightness = if (arpIdx >= 0) {
            0.14f * exp(-5.0f * arpSlotProgress)
        } else {
            0.14f * exp(-4.5f * chordProgress)
        }
        val beatBrightness = if (isPlaying) {
            cos((beat - 1.0) * 2.0 * PI).toFloat() * (0.06f + 0.04f * geom.harmonicTension)
        } else {
            0f
        }
        val attackBrightness = (0.88f + onsetBrightness + beatBrightness).coerceIn(0.70f, 1.18f)

        val stageAngleDeg = baseStageDeg + precessionDeg
        val effectiveHalfAngleDeg = geom.opticHalfAngleDeg
        val effectiveCutTiltDeg = geom.cutTiltDeg
        val effectiveOpticalActivityRad = (geom.baseOpticalActivityRad + melodyRhoRad).coerceIn(-0.95f, 0.95f)
        val activeSpec = if (viewRotationDeg == 0f && effectiveOpticalActivityRad == 0f) {
            geom.crystalSpec
        } else {
            geom.crystalSpec.copy(
                viewRotationDeg = viewRotationDeg,
                opticalActivityRad = effectiveOpticalActivityRad
            )
        }

        val opticalState = ConoscopicOpticalState(
            stageAngleRad = stageAngleDeg * DEG_TO_RAD,
            opticHalfAngleRad = effectiveHalfAngleDeg * DEG_TO_RAD,
            birefringence = geom.birefringence,
            opticSign = geom.opticSign,
            cutTiltRad = effectiveCutTiltDeg * DEG_TO_RAD,
            cutAzimuthRad = geom.cutAzimuthRad,
            polarizerAngleRad = 0f,
            analyzerAngleRad = analyzerAngle,
            compensatorNm = preferences.compensator.retardationNm,
            opticalActivityRad = effectiveOpticalActivityRad,
            dispersion = geom.dispersion,
            thicknessScale = thicknessScale,
            bandSharpness = bandSharpness,
            overallIntensity = attackBrightness,
            lines = shaderLines,
            viewRotationRad = viewRotationDeg * DEG_TO_RAD,
            crystalSpec = activeSpec
        )
        return ConoscopicHarmonicFrame(
            opticalState = opticalState,
            hudLines = hudLines,
            activeChord = chord,
            activeMelody = melody,
            activeRomanDisplay = if (useRelativeIonianContext) {
                chord.relativeIonianRomanDisplay
            } else {
                chord.romanDisplay
            },
            activeMelodyDegreeLabel = melody?.let {
                if (useRelativeIonianContext) it.majorScaleDegreeLabel else it.scaleDegreeLabel
            },
            stageAngleDeg = stageAngleDeg,
            opticAxialAngle2VDeg = effectiveHalfAngleDeg * 2f,
            birefringence = geom.birefringence,
            opticSign = geom.opticSign,
            cutTiltDeg = effectiveCutTiltDeg,
            opticalActivityDeg = effectiveOpticalActivityRad * RAD_TO_DEG,
            peakConsonanceLcm = peakLcm,
            effectiveScale = effectiveScale
        )
    }

    /**
     * Exact 15-degree circle-of-fifths stage rotation starting at 45 degrees for Tonic:
     * twelve 15 deg steps span 180 deg (exact periodicity of the optical indicatrix):
     * I = 45°, V = 60°, IV = 30° (mirror pair), ii = 75°, bVII = 15°, vi = 90° (vertical cross),
     * III = 0° (horizontal cross), tritone = 135° (widest opening).
     */
    internal fun stageRotationDegForFifths(signedFifths: Int): Float =
        45f + 15f * signedFifths

    private fun borrowedModeName(borrowedEl: JsonElement?, keyScale: String): String? {
        if (borrowedEl == null) return null
        if (borrowedEl is JsonArray && borrowedEl.isNotEmpty()) return "locrian"
        val mode = (borrowedEl as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (mode.isEmpty() || mode.equals(keyScale, ignoreCase = true)) return null
        return mode
    }

    private fun isPowerDyadChord(
        chord: JsonObject,
        hasTritone: Boolean,
        chromaticToneCount: Int,
        hasBorrowedMode: Boolean
    ): Boolean {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val omitsThird = (chord["omits"] as? JsonArray)?.any {
            (it as? JsonPrimitive)?.intOrNull == 3
        } == true
        return omitsThird &&
            type <= 5 &&
            !hasTritone &&
            chromaticToneCount == 0 &&
            applied == 0 &&
            !hasBorrowedMode
    }

    private fun isPhrygianNeapolitan(
        keyScale: String,
        rootDegree: Int,
        chordQuality: String?,
        isMajorLocked: Boolean
    ): Boolean {
        if (isMajorLocked || rootDegree != 2 || chordQuality != "major") return false
        val canonical = canonicalScaleName(keyScale)
        return canonical == "phrygian" || canonical == "phrygianDominant"
    }

    /**
     * Authoritative chord tension -> optic half-angle `V` (`2V = 2 * V`):
     * - Tonic (`I`, `i`, `I5`): `0°` (2V = 0°, Tetragonal/Hexagonal)
     * - Tonic prolongation (`iii`, `vi`, `III`, `VI`, `sus`, `Imaj7`, `Iadd9`): `8°` (2V = 16°, Orthorhombic)
     * - Subdominant / predominant (`ii`, `IV`, `iv`, `bVII`, `v`): `15°` (2V = 30°, Orthorhombic)
     * - Dominant / leading-tone (`V`, `V7`, `vii°`, `bII`, applied `V/x`): `22.5°–24.5°` (2V = 45–49°, Monoclinic)
     * - Extreme (`dim7`, `ø7`, `aug`, Locrian `i°`, altered, tritone-sub): `29°` (2V = 58°, Triclinic)
     *
     * Inversion (`cutTilt`) NEVER alters `2V` or crystal identity.
     * Borrowed chords keep their functional tier's crystal & `2V` and take the borrowed mode's dispersion.
     * Applied chords use the applied function's crystal turned to their actual root's 15°/fifth angle.
     */
    internal fun computeOpticHalfAngleDeg(
        chord: JsonObject,
        keyScale: String,
        rootDegree: Int = 1,
        hasLeadingTone: Boolean = false,
        hasSubdominantFour: Boolean = false,
        hasModalCharacteristicTone: Boolean = false,
        hasTritone: Boolean = false,
        chromaticToneCount: Int = 0,
        isMajorLocked: Boolean = false,
        chordQuality: String? = null,
        inversion: Int = 0,
        opticSign: Float = computeOpticSign(chordQuality, keyScale)
    ): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val addsCount = (chord["adds"] as? JsonArray)?.size ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val susCount = (chord["suspensions"] as? JsonArray)?.size ?: 0
        val substitutions = chord["substitutions"] as? JsonArray
        val hasTriSub = substitutions?.any { (it as? JsonPrimitive)?.contentOrNull == "tri" } == true
        val hasBorrowedMode = !isMajorLocked && borrowedModeName(chord["borrowed"], keyScale) != null

        val isDiminished = chordQuality == "diminished"
        val isAugmented = chordQuality == "augmented"
        val isPowerDyad = isPowerDyadChord(chord, hasTritone, chromaticToneCount, hasBorrowedMode)

        // 1. Extreme asymmetry -> Triclinic (2V = 58 deg)
        if (hasTriSub || altersCount > 0 || isAugmented || (isDiminished && (type >= 7 || rootDegree == 1))) {
            return 29f
        }

        // 2. Applied chords -> applied function's crystal turned to chord's own root fifths angle
        if (applied != 0) {
            return when (applied) {
                7 -> if (type >= 7) 29f else 24f // vii°7/x -> Triclinic, vii°/x -> Monoclinic
                5 -> if (hasTritone || type >= 7) 24.5f else 22.5f // V7/x -> 49°, V/x -> 45°
                4, 2 -> 15f // Predominant applied -> 30° Orthorhombic
                else -> 22.5f
            }
        }

        // 3. Tonic root (`I`, `i`, `I5`, `Imaj7`, `i7`, `Isus`)
        if (rootDegree == 1 && !hasTritone && !isDiminished) {
            return when {
                isPowerDyad -> 0f // I5 / i5 -> Tetragonal Apophyllite (2V = 0°)
                susCount > 0 -> 8f // Isus2 / Isus4 -> 16° Orthorhombic (suspended resolution)
                else -> 0f // Tonic I / i / Imaj7 / i7 -> 0° Tetragonal / Hexagonal (extensions add plate layers)
            }
        }

        // 4. Dominant / tritone / leading-tone / Phrygian bII -> Monoclinic (2V = 45°–49°)
        if (hasTritone) return 24.5f
        if ((hasLeadingTone && (rootDegree == 5 || rootDegree == 7)) ||
            isPhrygianNeapolitan(keyScale, rootDegree, chordQuality, isMajorLocked)
        ) {
            return 22.5f
        }

        // 5. Tonic prolongation mediants (`iii`, `vi`, `III`, `VI`) -> 2V = 16° Orthorhombic (clock-hand visible!)
        if (rootDegree == 3 || rootDegree == 6) {
            return 8f
        }

        // 6. Subdominant / predominant (`ii`, `IV`, `iv`, `bVII`, `v`, Lydian `II`) -> 2V = 30° Orthorhombic
        return 15f
    }

    /**
     * Maps a melody pitch to its optic axial angle `2V` using the published Krumhansl-Kessler (1982)
     * listener probe-tone stability profile for the active mode, dropping one stability level (`+14°`)
     * when the note is a non-chord tone against the sounding harmony.
     * Completely independent of how the note was approached.
     */
    internal fun computeMelodyStabilityTwoVDeg(
        semitonesFromTonic: Int,
        effectiveScale: String,
        isChromatic: Boolean,
        isChordTone: Boolean
    ): Float {
        val semi = Math.floorMod(semitonesFromTonic, 12)
        val profile = ConoscopicOptics.modalProfileForScale(effectiveScale)
        val kkTable = if (profile.defaultOpticSign >= 0f) KK_MAJOR_STABILITY else KK_MINOR_STABILITY
        var rating = kkTable[semi]
        // In modal scales (Lydian #4, Dorian nat6, Mixolydian b7, Phrygian b2), diatonic tones rank above foreign chromatics
        if (!isChromatic && rating < 2.85f) {
            rating = 2.95f
        }
        val maxRating = kkTable[0]
        val minRating = 2.23f
        val instability = ((maxRating - rating) / (maxRating - minRating)).coerceIn(0f, 1f)
        // Base 2V: 1̂ = 0°, 5̂ ≈ 14°, 3̂ ≈ 20° (minor b3 ≈ 12°), 4̂/6̂/2̂ ≈ 28–36°, 7̂ ≈ 44°, chromatic ≈ 54–58°
        val baseTwoV = if (semi == 0 && !isChromatic) 0f else (instability * 56f).coerceIn(10f, 58f)
        val chordTonePenalty = if (isChordTone) 0f else 14f
        return (baseTwoV + chordTonePenalty).coerceIn(0f, 60f)
    }

    private fun computeHarmonicTension(
        chord: JsonObject,
        rootDegree: Int,
        signedFifths: Int,
        hasLeadingTone: Boolean,
        hasSubdominantFour: Boolean,
        hasModalCharacteristicTone: Boolean,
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
        if (hasModalCharacteristicTone && rootDegree != 1) t += 0.10f
        if (hasTritone) t += 0.28f
        if (applied != 0) t += 0.22f
        t += chromaticToneCount * 0.16f
        t += ((type - 5).coerceAtLeast(0) / 8f) * 0.22f
        t += altersCount * 0.14f + susCount * 0.10f
        t += inversion * 0.08f
        return t.coerceIn(0f, 1f)
    }

    /**
     * Melody-only optical rotation `rho`: melodic direction -> handedness (`+` ascending, `-` descending),
     * melodic leap size -> rotation magnitude (`0` on repeated note).
     * Combined with the λ/10 plate, `+rho` and `-rho` spin in visibly opposite directions.
     */
    private fun computeMelodyOpticalActivityRad(
        melody: ConoscopicMelodySnapshot
    ): Float {
        val delta = melody.intervalFromPrevSemitones
        if (delta == 0) return 0f
        val leapNorm = abs(delta).coerceAtMost(12) / 12f
        val magnitude = 0.20f + 0.52f * leapNorm
        val chirality = if (delta > 0) 1f else -1f
        return (chirality * magnitude).coerceIn(-0.85f, 0.85f)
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
            else -> ConoscopicOptics.modalProfileForScale(keyScale).defaultOpticSign
        }
    }

    /**
     * One equal crystal plate layer per sounding chord note:
     * 2-note power dyad = 0.67, 3-note triad = 1.00, 4-note 7th = 1.33, 5-note 9th = 1.67, 6-note 11th/13th = 2.00.
     */
    internal fun computePlateThicknessScale(
        chord: JsonObject,
        voicedNoteCount: Int
    ): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        val typeMinLayers = when {
            type >= 13 -> 6
            type >= 11 -> 6
            type >= 9 -> 5
            type >= 7 -> 4
            else -> 3
        }
        val omitsCount = (chord["omits"] as? JsonArray)?.size ?: 0
        val addsCount = (chord["adds"] as? JsonArray)?.size ?: 0
        val effectiveLayers = if (voicedNoteCount > 0) {
            voicedNoteCount
        } else {
            (typeMinLayers + addsCount - omitsCount)
        }.coerceIn(2, 6)
        return effectiveLayers / 3.0f
    }

    /**
     * Inversion -> cut tilt ONLY (always across the eye line at `cutAzimuth = +90 deg`), keeping both
     * melatope eyes visible inside the pupil even on 3rd-inversion `V4/2` and never altering crystal identity.
     */
    internal fun computeCutTiltDeg(
        inversion: Int,
        hasPedal: Boolean
    ): Float {
        val invTilt = when (inversion.coerceIn(0, 3)) {
            0 -> 0f
            1 -> 7f
            2 -> 13f
            else -> 19f
        }
        val extra = if (hasPedal) 3f else 0f
        return (invTilt + extra).coerceIn(0f, 22f)
    }

    private fun buildSpectralLines(
        chord: ConoscopicChordSnapshot?,
        melody: ConoscopicMelodySnapshot?,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        effectiveTonicPc: Int,
        modalBrightness: Float,
        melodyChordBalance: Float,
        mode: ConoscopicFrequencyMode,
        scheme: ConoscopicColorScheme,
        arpeggiateCycles: Double = 0.0
    ): List<ConoscopicSpectralLine> {
        val rawLines = mutableListOf<ConoscopicSpectralLine>()
        val chordGain = (1f - melodyChordBalance).coerceIn(0.18f, 1f)
        val melodyGain = melodyChordBalance.coerceIn(0.18f, 1f)
        val arpIndex = activeArpeggioToneIndex(chord, beat, isSimpleMode, arpeggiateCycles)
        val tonicAnchorMidi = 60 + effectiveTonicPc + globalTranspose
        val chordRingAnchorMidi = 48 + effectiveTonicPc + globalTranspose
        val useUnfoldedRings = mode == ConoscopicFrequencyMode.OCTAVE_FOLDED

        // Collect all simultaneously sounding pitches for pairwise Just Intonation interval consonance
        val allSoundingMidis = buildList {
            if (chord != null) {
                if (isSimpleMode) {
                    (chord.rootMidiNote ?: chord.fullMidiNotes.firstOrNull())?.let { add(it) }
                } else if (arpIndex >= 0) {
                    add(chord.fullMidiNotes[arpIndex])
                } else {
                    chord.fullMidiNotes.take(CONOSCOPIC_MAX_SPECTRAL_LINES - 1).forEach { add(it) }
                }
            }
            if (melody != null) add(melody.midiNote)
        }

        if (chord != null) {
            val chordProgress = ((beat - chord.startBeat) /
                (chord.endBeat - chord.startBeat).coerceAtLeast(0.25)).toFloat().coerceIn(0f, 1f)
            if (isSimpleMode) {
                val rootMidi = chord.rootMidiNote ?: chord.fullMidiNotes.firstOrNull()
                if (rootMidi != null) {
                    val semi = if (useRelativeIonianContext) chord.rootSemitonesFromMajor else chord.rootSemitonesFromKey
                    val deg = if (useRelativeIonianContext) chord.rootDegreeInMajor else chord.rootScaleDegree
                    val alt = if (useRelativeIonianContext) chord.rootAlterationInMajor else chord.rootAlterationInKey
                    val isChrom = if (useRelativeIonianContext) {
                        MAJOR_CHROMATIC_BY_SEMITONE[Math.floorMod(semi, 12)]
                    } else {
                        chord.nativeGeometry.chromaticToneCount > 0 &&
                            Math.floorMod(rootMidi, 12) !in chord.chordPitchClasses
                    }
                    val degLbl = if (useRelativeIonianContext) chord.rootLabelInMajor else chord.rootLabelInKey
                    val (consT, consLcm) = effectiveConsonanceForPitch(rootMidi, semi, allSoundingMidis)
                    rawLines += ConoscopicOptics.makeSpectralLine(
                        midiNote = rootMidi + globalTranspose,
                        weight = chordGain * (0.85f + 0.30f * exp(-5.0f * chordProgress)),
                        mode = mode,
                        isMelody = false,
                        scheme = scheme,
                        semitonesFromTonic = semi,
                        tonicAnchorMidi = tonicAnchorMidi,
                        scaleDegreeNum = deg,
                        scaleDegreeLabel = degLbl,
                        modalAlteration = alt,
                        isChromatic = isChrom,
                        modalBrightness = modalBrightness,
                        consonanceNormalizedOverride = consT,
                        consonanceLcmOverride = consLcm,
                        ringFrequencyTHzOverride = if (useUnfoldedRings) {
                            ConoscopicOptics.midiToUnfoldedRingFrequencyTHz(rootMidi + globalTranspose, chordRingAnchorMidi)
                        } else {
                            null
                        }
                    )
                }
            } else if (arpIndex >= 0) {
                val midi = chord.fullMidiNotes[arpIndex]
                val semi = if (useRelativeIonianContext) {
                    chord.toneSemitonesFromMajor[arpIndex]
                } else {
                    chord.toneSemitonesFromKey[arpIndex]
                }
                val deg = if (useRelativeIonianContext) {
                    chord.toneDegreesInMajor[arpIndex]
                } else {
                    chord.toneDegreesInKey[arpIndex]
                }
                val alt = if (useRelativeIonianContext) {
                    chord.toneAlterationsInMajor[arpIndex]
                } else {
                    chord.toneAlterationsInKey[arpIndex]
                }
                val isChrom = if (useRelativeIonianContext) {
                    chord.toneChromaticInMajor[arpIndex]
                } else {
                    chord.toneChromaticInKey[arpIndex]
                }
                val degLbl = if (useRelativeIonianContext) {
                    chord.toneLabelsInMajor[arpIndex]
                } else {
                    chord.toneLabelsInKey[arpIndex]
                }
                val (consT, consLcm) = effectiveConsonanceForPitch(midi, semi, allSoundingMidis)
                val slotProgress = arpeggioSlotProgress(
                    (beat - chord.startBeat).coerceAtLeast(0.0),
                    chord.fullMidiNotes.size,
                    arpeggiateCycles
                ).toFloat()
                val arpBloom = 0.85f + 0.30f * exp(-5.0f * slotProgress)
                rawLines += ConoscopicOptics.makeSpectralLine(
                    midiNote = midi + globalTranspose,
                    weight = chordGain * arpBloom,
                    mode = mode,
                    isMelody = false,
                    scheme = scheme,
                    semitonesFromTonic = semi,
                    tonicAnchorMidi = tonicAnchorMidi,
                    scaleDegreeNum = deg,
                    scaleDegreeLabel = degLbl,
                    modalAlteration = alt,
                    isChromatic = isChrom,
                    modalBrightness = modalBrightness,
                    consonanceNormalizedOverride = consT,
                    consonanceLcmOverride = consLcm,
                    ringFrequencyTHzOverride = if (useUnfoldedRings) {
                        ConoscopicOptics.midiToUnfoldedRingFrequencyTHz(midi + globalTranspose, chordRingAnchorMidi)
                    } else {
                        null
                    }
                )
            } else {
                val count = chord.fullMidiNotes.size.coerceAtLeast(1)
                val perToneBase = chordGain / count.toFloat().coerceAtMost(4f)
                val limit = minOf(chord.fullMidiNotes.size, CONOSCOPIC_MAX_SPECTRAL_LINES - 1)
                for (idx in 0 until limit) {
                    val midi = chord.fullMidiNotes[idx]
                    val semi = if (useRelativeIonianContext) {
                        chord.toneSemitonesFromMajor[idx]
                    } else {
                        chord.toneSemitonesFromKey[idx]
                    }
                    val deg = if (useRelativeIonianContext) {
                        chord.toneDegreesInMajor[idx]
                    } else {
                        chord.toneDegreesInKey[idx]
                    }
                    val alt = if (useRelativeIonianContext) {
                        chord.toneAlterationsInMajor[idx]
                    } else {
                        chord.toneAlterationsInKey[idx]
                    }
                    val isChrom = if (useRelativeIonianContext) {
                        chord.toneChromaticInMajor[idx]
                    } else {
                        chord.toneChromaticInKey[idx]
                    }
                    val degLbl = if (useRelativeIonianContext) {
                        chord.toneLabelsInMajor[idx]
                    } else {
                        chord.toneLabelsInKey[idx]
                    }
                    val (consT, consLcm) = effectiveConsonanceForPitch(midi, semi, allSoundingMidis)
                    val staggerDelay = idx * 0.06f
                    val toneBloom = 0.80f + 0.35f * exp(-5.0f * (chordProgress - staggerDelay).coerceAtLeast(0f))
                    val rootBoost = if (idx == 0) 1.20f else 1.0f
                    // In Consonance mode, give dissonant tritone/m2 tones subtle salience so blue accents pop
                    val consonanceAccent = if (scheme == ConoscopicColorScheme.CONSONANCE) {
                        1f + 0.16f * consT
                    } else {
                        1f
                    }
                    rawLines += ConoscopicOptics.makeSpectralLine(
                        midiNote = midi + globalTranspose,
                        weight = perToneBase * rootBoost * toneBloom * consonanceAccent,
                        mode = mode,
                        isMelody = false,
                        scheme = scheme,
                        semitonesFromTonic = semi,
                        tonicAnchorMidi = tonicAnchorMidi,
                        scaleDegreeNum = deg,
                        scaleDegreeLabel = degLbl,
                        modalAlteration = alt,
                        isChromatic = isChrom,
                        modalBrightness = modalBrightness,
                        consonanceNormalizedOverride = consT,
                        consonanceLcmOverride = consLcm,
                        ringFrequencyTHzOverride = if (useUnfoldedRings) {
                            ConoscopicOptics.midiToUnfoldedRingFrequencyTHz(midi + globalTranspose, chordRingAnchorMidi)
                        } else {
                            null
                        }
                    )
                }
            }
        }

        if (melody != null) {
            val progress = ((beat - melody.startBeat) /
                (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)).toFloat().coerceIn(0f, 1f)
            val melodyEnv = 0.65f + 0.70f * exp(-4.0f * progress)
            val semi = if (useRelativeIonianContext) melody.semitonesFromMajor else melody.semitonesFromKey
            val deg = if (useRelativeIonianContext) melody.majorScaleDegreeNum else melody.scaleDegreeNum
            val alt = if (useRelativeIonianContext) melody.modalAlterationInMajor else melody.modalAlterationInKey
            val degLbl = if (useRelativeIonianContext) melody.majorScaleDegreeLabel else melody.scaleDegreeLabel
            val isChrom = if (useRelativeIonianContext) melody.isChromaticInMajor else melody.isChromatic
            val (consT, consLcm) = effectiveConsonanceForPitch(melody.midiNote, semi, allSoundingMidis)
            rawLines += ConoscopicOptics.makeSpectralLine(
                midiNote = melody.midiNote + globalTranspose,
                weight = melodyGain * 1.15f * melodyEnv,
                mode = mode,
                isMelody = true,
                scheme = scheme,
                semitonesFromTonic = semi,
                tonicAnchorMidi = tonicAnchorMidi,
                scaleDegreeNum = deg,
                scaleDegreeLabel = degLbl,
                modalAlteration = alt,
                isChromatic = isChrom,
                modalBrightness = modalBrightness,
                consonanceNormalizedOverride = consT,
                consonanceLcmOverride = consLcm,
                ringFrequencyTHzOverride = if (useUnfoldedRings) {
                    ConoscopicOptics.midiToUnfoldedRingFrequencyTHz(melody.midiNote + globalTranspose, tonicAnchorMidi)
                } else {
                    null
                }
            )
        }

        return normalizeAndMergeLines(rawLines)
    }

    private fun normalizeAndMergeLines(rawLines: List<ConoscopicSpectralLine>): List<ConoscopicSpectralLine> {
        if (rawLines.isEmpty()) return emptyList()
        val merged = mutableListOf<ConoscopicSpectralLine>()
        for (candidate in rawLines) {
            val existingIdx = merged.indexOfFirst {
                abs(it.opticalFrequencyTHz - candidate.opticalFrequencyTHz) < 1.5f &&
                    abs(it.ringFrequencyTHz - candidate.ringFrequencyTHz) < 1.5f
            }
            if (existingIdx >= 0) {
                val prev = merged[existingIdx]
                val mergedLcm = when {
                    prev.consonanceLcm == null -> candidate.consonanceLcm
                    candidate.consonanceLcm == null -> prev.consonanceLcm
                    else -> maxOf(prev.consonanceLcm, candidate.consonanceLcm)
                }
                merged[existingIdx] = prev.copy(
                    weight = prev.weight + candidate.weight,
                    isMelody = prev.isMelody || candidate.isMelody,
                    scaleDegreeLabel = prev.scaleDegreeLabel.ifEmpty { candidate.scaleDegreeLabel },
                    consonanceLcm = mergedLcm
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
 * Lightly underdamped BPM-coupled spring smoother (`zeta ~= 0.76`) so chord and melody transitions
 * sweep stage rotation, split/fuse melatopes, breathe rings, and swirl Airy spirals with fluid
 * optical inertia — while settling cleanly within ~0.6 s when paused.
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

    private var dispersion = 0f
    private var viewRotationRad = 0f

    private var thicknessScale = 1f
    private var thicknessVel = 0f

    private var bandSharpness = CONOSCOPIC_BLEND_BAND_SHARPNESS
    private var overallIntensity = 1f

    fun isSettling(target: ConoscopicOpticalState): Boolean {
        if (!initialized) return true
        return abs(shortestAngleDelta(stageAngleRad, target.stageAngleRad)) > 0.003f ||
            abs(stageVel) > 0.01f ||
            abs(shortestAngleDelta(viewRotationRad, target.viewRotationRad)) > 0.003f ||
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
            abs(bandSharpness - target.bandSharpness) > 0.01f ||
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
            snapTo(
                stageAngleRad = target.stageAngleRad,
                opticHalfAngleRad = target.opticHalfAngleRad,
                birefringence = target.birefringence,
                opticSign = target.opticSign,
                cutTiltRad = target.cutTiltRad,
                cutAzimuthRad = target.cutAzimuthRad,
                compensatorNm = target.compensatorNm,
                analyzerAngleRad = target.analyzerAngleRad,
                opticalActivityRad = target.opticalActivityRad,
                dispersion = target.dispersion,
                thicknessScale = target.thicknessScale,
                bandSharpness = target.bandSharpness,
                overallIntensity = target.overallIntensity,
                viewRotationRad = target.viewRotationRad,
                nowNanos = nowNanos
            )
            return target
        }

        advanceSpring(
            targetStageAngleRad = target.stageAngleRad,
            targetOpticHalfAngleRad = target.opticHalfAngleRad,
            targetBirefringence = target.birefringence,
            targetOpticSign = target.opticSign,
            targetCutTiltRad = target.cutTiltRad,
            targetCutAzimuthRad = target.cutAzimuthRad,
            targetCompensatorNm = target.compensatorNm,
            targetAnalyzerAngleRad = target.analyzerAngleRad,
            targetOpticalActivityRad = target.opticalActivityRad,
            targetDispersion = target.dispersion,
            targetThicknessScale = target.thicknessScale,
            targetBandSharpness = target.bandSharpness,
            targetOverallIntensity = target.overallIntensity,
            targetViewRotationRad = target.viewRotationRad,
            nowNanos = nowNanos,
            bpm = bpm
        )
        return currentCopy(target)
    }

    /**
     * Zero-allocation per-frame spring step writing directly into [out] (SR-11).
     */
    fun stepInto(
        target: ConoscopicMutableOpticalState,
        nowNanos: Long,
        bpm: Double,
        immediate: Boolean = false,
        out: ConoscopicMutableOpticalState
    ): ConoscopicMutableOpticalState {
        if (!initialized || immediate || lastNanos == 0L) {
            snapTo(
                stageAngleRad = target.stageAngleRad,
                opticHalfAngleRad = target.opticHalfAngleRad,
                birefringence = target.birefringence,
                opticSign = target.opticSign,
                cutTiltRad = target.cutTiltRad,
                cutAzimuthRad = target.cutAzimuthRad,
                compensatorNm = target.compensatorNm,
                analyzerAngleRad = target.analyzerAngleRad,
                opticalActivityRad = target.opticalActivityRad,
                dispersion = target.dispersion,
                thicknessScale = target.thicknessScale,
                bandSharpness = target.bandSharpness,
                overallIntensity = target.overallIntensity,
                viewRotationRad = target.viewRotationRad,
                nowNanos = nowNanos
            )
        } else {
            advanceSpring(
                targetStageAngleRad = target.stageAngleRad,
                targetOpticHalfAngleRad = target.opticHalfAngleRad,
                targetBirefringence = target.birefringence,
                targetOpticSign = target.opticSign,
                targetCutTiltRad = target.cutTiltRad,
                targetCutAzimuthRad = target.cutAzimuthRad,
                targetCompensatorNm = target.compensatorNm,
                targetAnalyzerAngleRad = target.analyzerAngleRad,
                targetOpticalActivityRad = target.opticalActivityRad,
                targetDispersion = target.dispersion,
                targetThicknessScale = target.thicknessScale,
                targetBandSharpness = target.bandSharpness,
                targetOverallIntensity = target.overallIntensity,
                targetViewRotationRad = target.viewRotationRad,
                nowNanos = nowNanos,
                bpm = bpm
            )
        }
        out.stageAngleRad = stageAngleRad
        out.opticHalfAngleRad = opticHalfAngleRad
        out.birefringence = birefringence
        out.opticSign = opticSign
        out.cutTiltRad = cutTiltRad
        out.cutAzimuthRad = cutAzimuthRad
        out.polarizerAngleRad = target.polarizerAngleRad
        out.analyzerAngleRad = analyzerAngleRad
        out.compensatorNm = compensatorNm
        out.opticalActivityRad = opticalActivityRad
        out.dispersion = dispersion
        out.thicknessScale = thicknessScale
        out.bandSharpness = bandSharpness
        out.overallIntensity = overallIntensity
        out.lines = target.lines
        out.viewRotationRad = viewRotationRad
        out.crystalSpec = target.crystalSpec
        return out
    }

    private fun snapTo(
        stageAngleRad: Float,
        opticHalfAngleRad: Float,
        birefringence: Float,
        opticSign: Float,
        cutTiltRad: Float,
        cutAzimuthRad: Float,
        compensatorNm: Float,
        analyzerAngleRad: Float,
        opticalActivityRad: Float,
        dispersion: Float,
        thicknessScale: Float,
        bandSharpness: Float,
        overallIntensity: Float,
        viewRotationRad: Float,
        nowNanos: Long
    ) {
        initialized = true
        lastNanos = nowNanos
        this.stageAngleRad = stageAngleRad
        stageVel = 0f
        this.opticHalfAngleRad = opticHalfAngleRad
        opticHalfVel = 0f
        this.birefringence = birefringence
        birefringenceVel = 0f
        this.opticSign = opticSign
        this.cutTiltRad = cutTiltRad
        cutTiltVel = 0f
        this.cutAzimuthRad = cutAzimuthRad
        this.compensatorNm = compensatorNm
        this.analyzerAngleRad = analyzerAngleRad
        this.opticalActivityRad = opticalActivityRad
        opticalActivityVel = 0f
        this.dispersion = dispersion
        this.thicknessScale = thicknessScale
        thicknessVel = 0f
        this.bandSharpness = bandSharpness
        this.overallIntensity = overallIntensity
        this.viewRotationRad = viewRotationRad
    }

    private fun advanceSpring(
        targetStageAngleRad: Float,
        targetOpticHalfAngleRad: Float,
        targetBirefringence: Float,
        targetOpticSign: Float,
        targetCutTiltRad: Float,
        targetCutAzimuthRad: Float,
        targetCompensatorNm: Float,
        targetAnalyzerAngleRad: Float,
        targetOpticalActivityRad: Float,
        targetDispersion: Float,
        targetThicknessScale: Float,
        targetBandSharpness: Float,
        targetOverallIntensity: Float,
        targetViewRotationRad: Float,
        nowNanos: Long,
        bpm: Double
    ) {
        val dt = ((nowNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.05).toFloat()
        lastNanos = nowNanos
        if (dt <= 0f) return

        val clampedBpm = bpm.coerceIn(55.0, 210.0).toFloat()
        val omega = (clampedBpm * 0.135f).coerceIn(10.5f, 24f)
        val zeta = 0.76f
        val fastAlpha = 1f - exp(-dt * omega * 0.85f)

        val stageErr = shortestAngleDelta(stageAngleRad, targetStageAngleRad)
        stageVel += (omega * omega * stageErr - 2f * zeta * omega * stageVel) * dt
        stageAngleRad += stageVel * dt

        val vErr = targetOpticHalfAngleRad - opticHalfAngleRad
        opticHalfVel += (omega * omega * vErr - 2f * zeta * omega * opticHalfVel) * dt
        opticHalfAngleRad = (opticHalfAngleRad + opticHalfVel * dt).coerceIn(0f, 0.62f)

        val dnErr = targetBirefringence - birefringence
        birefringenceVel += (omega * omega * dnErr - 2f * 0.92f * omega * birefringenceVel) * dt
        birefringence = (birefringence + birefringenceVel * dt).coerceIn(0f, 0.105f)

        if (cutTiltRad < 0.005f && targetCutTiltRad >= 0.005f) {
            cutAzimuthRad = targetCutAzimuthRad
        } else {
            cutAzimuthRad += shortestAngleDelta(cutAzimuthRad, targetCutAzimuthRad) * fastAlpha
        }
        val tiltErr = targetCutTiltRad - cutTiltRad
        cutTiltVel += (omega * omega * tiltErr - 2f * 0.82f * omega * cutTiltVel) * dt
        cutTiltRad = (cutTiltRad + cutTiltVel * dt).coerceIn(0f, 0.52f)

        val rhoOmega = omega * 1.25f
        val rhoErr = targetOpticalActivityRad - opticalActivityRad
        opticalActivityVel += (rhoOmega * rhoOmega * rhoErr - 2f * 0.78f * rhoOmega * opticalActivityVel) * dt
        opticalActivityRad = (opticalActivityRad + opticalActivityVel * dt).coerceIn(-1.6f, 1.6f)

        val thOmega = omega * 1.3f
        val thErr = targetThicknessScale - thicknessScale
        thicknessVel += (thOmega * thOmega * thErr - 2f * 0.74f * thOmega * thicknessVel) * dt
        thicknessScale = (thicknessScale + thicknessVel * dt).coerceIn(0.60f, 2.20f)

        opticSign += (targetOpticSign - opticSign) * fastAlpha
        compensatorNm += (targetCompensatorNm - compensatorNm) * fastAlpha
        analyzerAngleRad += shortestAngleDelta(analyzerAngleRad, targetAnalyzerAngleRad) * fastAlpha
        viewRotationRad += shortestAngleDelta(viewRotationRad, targetViewRotationRad) * fastAlpha
        dispersion += (targetDispersion - dispersion) * fastAlpha
        bandSharpness += (targetBandSharpness - bandSharpness) * fastAlpha
        overallIntensity += (targetOverallIntensity - overallIntensity) * fastAlpha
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
        bandSharpness = bandSharpness,
        overallIntensity = overallIntensity,
        viewRotationRad = viewRotationRad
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
internal class ConoscopicTargetCache(
    private val layerTarget: ConoscopicLayerTarget = ConoscopicLayerTarget.COMBINED
) {
    private var lastSection: ConoscopicSectionData? = null
    private var lastChordIdx: Int = -1
    private var lastMelodyIdx: Int = -1
    private var lastChord: ConoscopicChordSnapshot? = null
    private var lastMelody: ConoscopicMelodySnapshot? = null
    private var lastKey: KeyInfo? = null
    private var lastTranspose: Int = Int.MIN_VALUE
    private var lastSimpleMode: Boolean = false
    private var lastLockInMajor: Boolean = false
    private var lastBalance: Float = Float.NaN
    private var lastPrefs: ConoscopicVisualPreferences? = null
    private var lastPlaying: Boolean = false
    private var lastArpeggiateCycles: Double = Double.NaN
    private var lastArpToneIndex: Int = -1
    private var cachedLines: List<ConoscopicSpectralLine> = emptyList()
    private var cachedBaseState: ConoscopicOpticalState? = null
    private val scratchOut = ConoscopicMutableOpticalState()

    fun targetStateAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences,
        isPlaying: Boolean,
        arpeggiateCycles: Double = 0.0
    ): ConoscopicOpticalState {
        fillTargetStateAtBeat(
            sectionData = sectionData,
            beat = beat,
            globalTranspose = globalTranspose,
            isSimpleMode = isSimpleMode,
            useRelativeIonianContext = useRelativeIonianContext,
            melodyChordBalance = melodyChordBalance,
            preferences = preferences,
            isPlaying = isPlaying,
            arpeggiateCycles = arpeggiateCycles,
            out = scratchOut
        )
        return scratchOut.toImmutable()
    }

    /**
     * Zero-allocation target state lookup writing directly into [out] (SR-11), with O(1)
     * index-hinted chord/melody resolution during sequential playback.
     */
    fun fillTargetStateAtBeat(
        sectionData: ConoscopicSectionData,
        beat: Double,
        globalTranspose: Int,
        isSimpleMode: Boolean,
        useRelativeIonianContext: Boolean,
        melodyChordBalance: Float,
        preferences: ConoscopicVisualPreferences,
        isPlaying: Boolean,
        arpeggiateCycles: Double = 0.0,
        out: ConoscopicMutableOpticalState
    ): ConoscopicMutableOpticalState {
        if (sectionData !== lastSection) {
            lastChordIdx = -1
            lastMelodyIdx = -1
        }
        val chordIdx = sectionData.chordIndexAtBeat(beat, lastChordIdx)
        lastChordIdx = chordIdx
        val chord = if (chordIdx >= 0) sectionData.chords[chordIdx] else null

        val melody = when (layerTarget) {
            ConoscopicLayerTarget.CHORD_ONLY -> null
            ConoscopicLayerTarget.MELODY_ONLY -> {
                val mIdx = sectionData.melodyIndexAtBeat(beat, lastMelodyIdx)
                lastMelodyIdx = mIdx
                if (mIdx >= 0) sectionData.melodyNotes[mIdx] else null
            }
            ConoscopicLayerTarget.COMBINED -> if (preferences.includeMelody) {
                val mIdx = sectionData.melodyIndexAtBeat(beat, lastMelodyIdx)
                lastMelodyIdx = mIdx
                if (mIdx >= 0) sectionData.melodyNotes[mIdx] else null
            } else {
                null
            }
        }
        val activeKey = chord?.key ?: melody?.key ?: sectionData.keyAtBeat(beat)
        val arpToneIndex = ConoscopicHarmonicMapper.activeArpeggioToneIndex(
            chord = chord,
            beat = beat,
            isSimpleMode = if (layerTarget == ConoscopicLayerTarget.MELODY_ONLY) false else isSimpleMode,
            arpeggiateCycles = arpeggiateCycles
        )

        val hit = cachedBaseState != null &&
            sectionData === lastSection &&
            chord === lastChord &&
            melody === lastMelody &&
            activeKey == lastKey &&
            globalTranspose == lastTranspose &&
            isSimpleMode == lastSimpleMode &&
            useRelativeIonianContext == lastLockInMajor &&
            melodyChordBalance == lastBalance &&
            preferences == lastPrefs &&
            isPlaying == lastPlaying &&
            arpeggiateCycles == lastArpeggiateCycles &&
            arpToneIndex == lastArpToneIndex

        if (!hit) {
            val frame = when (layerTarget) {
                ConoscopicLayerTarget.COMBINED -> ConoscopicHarmonicMapper.targetFrameAtBeat(
                    sectionData = sectionData,
                    beat = beat,
                    globalTranspose = globalTranspose,
                    isSimpleMode = isSimpleMode,
                    useRelativeIonianContext = useRelativeIonianContext,
                    melodyChordBalance = melodyChordBalance,
                    preferences = preferences,
                    isPlaying = isPlaying,
                    arpeggiateCycles = arpeggiateCycles
                )

                ConoscopicLayerTarget.CHORD_ONLY -> ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                    sectionData = sectionData,
                    beat = beat,
                    globalTranspose = globalTranspose,
                    isSimpleMode = isSimpleMode,
                    useRelativeIonianContext = useRelativeIonianContext,
                    melodyChordBalance = melodyChordBalance,
                    preferences = preferences,
                    isPlaying = isPlaying,
                    arpeggiateCycles = arpeggiateCycles
                )

                ConoscopicLayerTarget.MELODY_ONLY -> ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
                    sectionData = sectionData,
                    beat = beat,
                    globalTranspose = globalTranspose,
                    useRelativeIonianContext = useRelativeIonianContext,
                    preferences = preferences,
                    isPlaying = isPlaying,
                    arpeggiateCycles = arpeggiateCycles
                )
            }
            lastSection = sectionData
            lastChord = chord
            lastMelody = melody
            lastKey = activeKey
            lastTranspose = globalTranspose
            lastSimpleMode = isSimpleMode
            lastLockInMajor = useRelativeIonianContext
            lastBalance = melodyChordBalance
            lastPrefs = preferences
            lastPlaying = isPlaying
            lastArpeggiateCycles = arpeggiateCycles
            lastArpToneIndex = arpToneIndex
            cachedBaseState = frame.opticalState
            cachedLines = frame.opticalState.lines
            out.copyFrom(frame.opticalState)
            return out
        }

        val base = cachedBaseState!!
        out.copyFrom(base)
        if (!isPlaying) return out

        val degToRad = (PI / 180.0).toFloat()
        if (layerTarget == ConoscopicLayerTarget.MELODY_ONLY) {
            if (melody == null) return out
            val melDuration = (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)
            val melProgress = ((beat - melody.startBeat) / melDuration).toFloat().coerceIn(0f, 1f)
            val melEnv = exp(-3.2f * melProgress)
            val beatPulse = cos((beat - 1.0) * 2.0 * PI).toFloat() * 0.08f
            // Beat & attack modulate brightness ONLY (thicknessScale stays steady)
            out.overallIntensity = (0.86f + 0.18f * melEnv + beatPulse).coerceIn(0.68f, 1.16f)
            out.lines = cachedLines
            return out
        }

        if (chord == null) return out
        val geom = chord.geometry(useRelativeIonianContext)
        val baseStageDeg = ConoscopicHarmonicMapper.stageRotationDegForFifths(geom.signedFifths)
        val livePhase = (beat - 1.0) * PI
        val precessionDeg = (sin(livePhase) * (1.2f + 3.8f * geom.harmonicTension).coerceIn(0f, 5f)).toFloat()

        val chordDuration = (chord.endBeat - chord.startBeat).coerceAtLeast(0.25)
        val chordProgress = ((beat - chord.startBeat) / chordDuration).toFloat().coerceIn(0f, 1f)
        val arpSlotProgress = if (arpToneIndex >= 0) {
            arpeggioSlotProgress(
                (beat - chord.startBeat).coerceAtLeast(0.0),
                chord.fullMidiNotes.size,
                arpeggiateCycles
            ).toFloat()
        } else {
            1f
        }
        val onsetBrightness = if (arpToneIndex >= 0) {
            0.14f * exp(-5.0f * arpSlotProgress)
        } else {
            0.14f * exp(-4.5f * chordProgress)
        }
        val beatBrightness = cos((beat - 1.0) * 2.0 * PI).toFloat() * (0.06f + 0.04f * geom.harmonicTension)

        out.stageAngleRad = (baseStageDeg + precessionDeg) * degToRad
        out.thicknessScale = geom.plateThicknessScale
        out.overallIntensity = (0.88f + onsetBrightness + beatBrightness).coerceIn(0.70f, 1.18f)
        out.lines = cachedLines
        return out
    }
}
