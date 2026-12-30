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
    val cutTiltDeg: Float,
    val cutAzimuthRad: Float,
    val baseOpticalActivityRad: Float,
    val dispersion: Float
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

@Immutable
internal data class ConoscopicVisualPreferences(
    val frequencyMode: ConoscopicFrequencyMode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
    val colorScheme: ConoscopicColorScheme = ConoscopicColorScheme.CONSONANCE,
    val compensator: ConoscopicCompensator = ConoscopicCompensator.OFF,
    val parallelPolars: Boolean = false,
    val includeMelody: Boolean = true,
    val splitChordAndMelody: Boolean = true,
    val crispDiscreteBands: Boolean = true,
    val stageMode: ConoscopicStageMode = ConoscopicStageMode.OPTICS,
    val crystalStyle: CrystalVisualStyle = CrystalVisualStyle.GEM_3D,
    val showCrosshairs: Boolean = true,
    val showHud: Boolean = true
)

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
                    rootDegree = rootDegree,
                    signedFifths = signedKeyFifths,
                    hasTritone = hasTritone,
                    inversion = inversion,
                    hasPedal = hasPedal,
                    rootMidi = rootMidi,
                    bassMidi = bassMidi,
                    chordQuality = resolvedRoot?.chordQuality,
                    isMajorLocked = false
                )
                val majorLockedGeom = buildModalGeometry(
                    chord = chord,
                    keyScale = "major",
                    tonicPc = ionianTonicPc,
                    scalePcSet = majorPcSet,
                    chordPcs = chordPcs,
                    rootDegree = rootDegMajor,
                    signedFifths = signedMajorFifths,
                    hasTritone = hasTritone,
                    inversion = inversion,
                    hasPedal = hasPedal,
                    rootMidi = rootMidi,
                    bassMidi = bassMidi,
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
        rootDegree: Int,
        signedFifths: Int,
        hasTritone: Boolean,
        inversion: Int,
        hasPedal: Boolean,
        rootMidi: Int?,
        bassMidi: Int?,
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
        val birefringence = computeBirefringence(
            chord = chord,
            hasTritone = hasTritone,
            chromaticToneCount = chromaticToneCount,
            rootDegree = rootDegree,
            keyScale = keyScale,
            isMajorLocked = isMajorLocked,
            modalBrightness = profile.brightnessNormalized
        )
        val harmonicLeanDeg = computeHarmonicLeanDeg(
            chord = chord,
            keyScale = keyScale,
            rootDegree = rootDegree,
            hasLeadingTone = hasLeadingTone,
            hasTritone = hasTritone,
            chromaticToneCount = chromaticToneCount,
            chordQuality = chordQuality,
            isMajorLocked = isMajorLocked
        )
        val cutTiltDeg = computeCutTiltDeg(
            inversion = inversion,
            hasPedal = hasPedal,
            chromaticToneCount = chromaticToneCount,
            harmonicLeanDeg = harmonicLeanDeg
        )
        val cutAzimuthRad = computeCutAzimuthRad(inversion, rootMidi, bassMidi, hasPedal, signedFifths)
        val baseOpticalActivityRad = computeChordOpticalActivityRad(
            chord = chord,
            keyScale = keyScale,
            rootDegree = rootDegree,
            hasTritone = hasTritone,
            hasLeadingTone = hasLeadingTone,
            hasModalCharacteristicTone = hasModalChar && rootDegree != 1,
            chromaticToneCount = chromaticToneCount,
            signedFifths = signedFifths,
            modalBrightness = profile.brightnessNormalized,
            chordQuality = chordQuality,
            opticSign = opticSign,
            inversion = inversion,
            isMajorLocked = isMajorLocked
        )
        val dispersion = (0.10f + 0.14f * harmonicTension + chromaticToneCount * 0.03f +
            (if (hasModalChar && rootDegree != 1) 0.02f else 0f) +
            profile.brightnessNormalized * 0.015f)
            .coerceIn(0.08f, 0.30f)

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
            cutTiltDeg = cutTiltDeg,
            cutAzimuthRad = cutAzimuthRad,
            baseOpticalActivityRad = baseOpticalActivityRad,
            dispersion = dispersion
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

        if (melody == null) {
            val defaultSign = chord?.geometry(useRelativeIonianContext)?.opticSign
                ?: modalProfile.defaultOpticSign
            val restingState = ConoscopicOpticalState(
                stageAngleRad = 0f,
                opticHalfAngleRad = 0f,
                birefringence = 0.012f,
                opticSign = defaultSign,
                cutTiltRad = 0f,
                cutAzimuthRad = 0f,
                polarizerAngleRad = 0f,
                analyzerAngleRad = analyzerAngle,
                compensatorNm = preferences.compensator.retardationNm,
                opticalActivityRad = 0f,
                dispersion = 0.12f,
                thicknessScale = 1f,
                overallIntensity = 0.14f,
                lines = emptyList()
            )
            return ConoscopicHarmonicFrame(
                opticalState = restingState,
                hudLines = emptyList(),
                activeChord = chord,
                activeMelody = null,
                activeRomanDisplay = null,
                activeMelodyDegreeLabel = null,
                stageAngleDeg = 0f,
                opticAxialAngle2VDeg = 0f,
                birefringence = restingState.birefringence,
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
        val isModalChar = if (useRelativeIonianContext) {
            semitones == 11 || semitones == 5
        } else {
            melody.isModalCharacteristic
        }

        // Build strictly single monochromatic melody spectral line for the currently playing note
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
        val primaryWeight = 0.80f + 0.55f * melEnv
        rawLines += ConoscopicOptics.makeSpectralLine(
            midiNote = melody.midiNote + globalTranspose,
            weight = primaryWeight,
            mode = preferences.frequencyMode,
            isMelody = true,
            scheme = preferences.colorScheme,
            semitonesFromTonic = semitones,
            tonicAnchorMidi = 60 + effectiveTonicPc + globalTranspose,
            scaleDegreeNum = degNum,
            scaleDegreeLabel = degLabel,
            modalAlteration = modalAlt,
            isChromatic = isChrom,
            modalBrightness = modalProfile.brightnessNormalized,
            consonanceNormalizedOverride = melConsT,
            consonanceLcmOverride = melConsLcm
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

        // Scale-degree & chord-tone relationship -> 7-step crystallographic symmetry ladder:
        // 1̂/5̂ steady pillar -> uniaxial (Tetragonal/Hexagonal); 3̂/6̂ or expressive triad leap -> chiral Trigonal;
        // 4̂/2̂ or extension -> upright Orthorhombic; 7̂/tendency/passing -> leaning Monoclinic; chromatic/tritone -> Triclinic
        val melPc = Math.floorMod(melody.midiNote, 12)
        val isTriadTone = chord?.triadPitchClasses?.any { it == melPc } ?: (degNum == 1 || degNum == 5 || degNum == 3)
        val isChordTone = chord?.chordPitchClasses?.any { it == melPc } ?: isTriadTone
        val absInterval = abs(melody.intervalFromPrevSemitones)
        val isTritoneDegree = semitones == 6
        val isLocrianTritone = isTritoneDegree && canonicalScaleName(effectiveScale) == "locrian"
        val isLeadingOrPhrygianTendency = degNum == 7 ||
            (isModalChar && (semitones == 1 || semitones == 6 || semitones == 11))

        val halfAngleDeg = when {
            isChrom || isLocrianTritone -> 27.5f
            !isChordTone -> if (isLeadingOrPhrygianTendency || isTritoneDegree) 23f else 20.5f
            !isTriadTone -> 14.5f // chord 7th/9th extension -> Orthorhombic
            degNum == 7 -> 21f // leading tone even inside V/vii° -> leaning Monoclinic
            (degNum == 1 || degNum == 5) && absInterval <= 2 && !isModalChar -> 0f // pure uniaxial pillar
            degNum == 1 || degNum == 5 || degNum == 3 || degNum == 6 -> 3.0f // expressive triad/mediant -> chiral Trigonal
            else -> 14.0f // 4̂ / 2̂ diatonic predominant pillar -> upright Orthorhombic
        }

        // Melody scale-degree stage azimuth + gentle beat precession while playing
        val baseStageDeg = melodyStageRotationDeg(degNum, isChrom || modalAlt != 0)
        val precessionDeg = if (isPlaying) {
            val amp = if (isTriadTone && !isChrom) 3f else 11f
            (sin((beat - 1.0) * PI) * amp).toFloat()
        } else {
            0f
        }

        // Pitch height -> birefringence (low notes = calm 2.5 rings, high notes = 7+ crisp rings)
        val heightT = ((melody.midiNote - 48f) / 36f).coerceIn(0f, 1f)
        val birefringence = (0.020f + 0.036f * heightT + if (isChrom || isLocrianTritone) 0.012f else 0f)
            .coerceIn(0.018f, 0.076f)

        // Ascending melodic leaps expand rings outward; descending steps contract inward
        val leapFactor = (melody.intervalFromPrevSemitones.coerceIn(-12, 12) / 12f)
        val beatPulse = if (isPlaying) cos((beat - 1.0) * 2.0 * PI).toFloat() * 0.045f else 0f
        val thicknessScale = (1f + 0.14f * melEnv + 0.24f * leapFactor * melEnv + beatPulse)
            .coerceIn(0.74f, 1.44f)

        // Contour chirality -> SU(2) Airy spiral aligned with crystal symmetry tier
        val opticalActivityRad = computeMelodyOpticalActivityRad(
            melody = melody,
            chord = chord,
            beat = beat,
            useRelativeIonianContext = useRelativeIonianContext,
            halfAngleDeg = halfAngleDeg
        )

        // Melodic tension & leaps tilt the crystal cleanly along the symmetry ladder
        val cutTiltDeg = when {
            halfAngleDeg <= 0.5f -> 0f
            isChrom || isLocrianTritone -> (16f + abs(leapFactor) * 6f).coerceIn(16f, 22f)
            halfAngleDeg >= 19f -> (10f + abs(leapFactor) * 4f).coerceIn(10f, 15f)
            halfAngleDeg <= 5f -> (abs(leapFactor) * 5f * (0.4f + 0.6f * melEnv)).coerceIn(0f, 5.5f)
            else -> (abs(leapFactor) * 6f * (0.4f + 0.6f * melEnv)).coerceIn(0f, 6.5f)
        }
        val cutAzimuthRad = if (melody.intervalFromPrevSemitones >= 0) {
            (40f + degNum * 25f) * DEG_TO_RAD
        } else {
            (-140f + degNum * 25f) * DEG_TO_RAD
        }

        val opticSign = when {
            isChrom -> -1f
            modalAlt < 0 -> -1f
            chord != null -> chord.geometry(useRelativeIonianContext).opticSign
            else -> modalProfile.defaultOpticSign
        }
        val dispersion = (0.12f + (if (!isChordTone) 0.08f else 0f) + (if (isChrom) 0.06f else 0f) +
            modalProfile.brightnessNormalized * 0.015f)
            .coerceIn(0.10f, 0.28f)
        val intensity = 0.90f + 0.22f * melEnv

        val opticalState = ConoscopicOpticalState(
            stageAngleRad = (baseStageDeg + precessionDeg) * DEG_TO_RAD,
            opticHalfAngleRad = halfAngleDeg * DEG_TO_RAD,
            birefringence = birefringence,
            opticSign = opticSign,
            cutTiltRad = cutTiltDeg * DEG_TO_RAD,
            cutAzimuthRad = cutAzimuthRad,
            polarizerAngleRad = 0f,
            analyzerAngleRad = analyzerAngle,
            compensatorNm = preferences.compensator.retardationNm,
            opticalActivityRad = opticalActivityRad.coerceIn(-1.45f, 1.45f),
            dispersion = dispersion,
            thicknessScale = thicknessScale,
            bandSharpness = bandSharpness,
            overallIntensity = intensity,
            lines = shaderLines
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
            val melodyOnlyIntensity = if (hudLines.isNotEmpty()) 0.80f else 0.14f
            val defaultSign = modalProfile.defaultOpticSign
            val melodyRho = melody?.let {
                computeMelodyOpticalActivityRad(
                    melody = it,
                    chord = null,
                    beat = beat,
                    useRelativeIonianContext = useRelativeIonianContext
                )
            } ?: 0f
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
                bandSharpness = bandSharpness,
                overallIntensity = melodyOnlyIntensity,
                lines = shaderLines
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
                stageAngleDeg = 0f,
                opticAxialAngle2VDeg = if (melody != null) 16f else 0f,
                birefringence = restingState.birefringence,
                opticSign = defaultSign,
                cutTiltDeg = 0f,
                opticalActivityDeg = melodyRho * RAD_TO_DEG,
                peakConsonanceLcm = peakLcm,
                effectiveScale = effectiveScale
            )
        }

        val geom = chord.geometry(useRelativeIonianContext)
        val baseStageDeg = stageRotationDegForFifths(
            signedFifths = geom.signedFifths,
            hasTritone = chord.hasTritone,
            hasLeadingTone = geom.hasLeadingTone
        )

        val chordDuration = (chord.endBeat - chord.startBeat).coerceAtLeast(0.25)
        val chordProgress = ((beat - chord.startBeat) / chordDuration).toFloat().coerceIn(0f, 1f)
        val livePhase = (beat - 1.0) * PI
        val precessionDeg = if (isPlaying) {
            val amp = 2.5f + 13.5f * geom.harmonicTension
            (sin(livePhase) * amp).toFloat()
        } else {
            0f
        }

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

            val leapFactor = (melody.intervalFromPrevSemitones.coerceIn(-12, 12) / 12f)
            val pitchHeightFactor = ((melody.midiNote - 64f) / 18f).coerceIn(-0.6f, 0.8f)
            melodyThicknessOffset = (leapFactor * 0.22f * melEnvelope) + (pitchHeightFactor * 0.12f)

            val melIsChrom = if (useRelativeIonianContext) melody.isChromaticInMajor else melody.isChromatic
            val melDegNum = if (useRelativeIonianContext) melody.majorScaleDegreeNum else melody.scaleDegreeNum
            val melIsChar = if (useRelativeIonianContext) {
                melody.semitonesFromMajor == 11 || melody.semitonesFromMajor == 5
            } else {
                melody.isModalCharacteristic
            }
            val isTendencyDegree = melIsChar || melDegNum == 7 || melDegNum == 4
            if (!isChordTone || melIsChrom) {
                melodySplitBoostDeg = (5.5f + if (melIsChrom) 4.5f else 0f) * (0.5f + 0.5f * melEnvelope)
                melodyTiltBoostDeg = 3.5f * melEnvelope
            } else if (isTendencyDegree) {
                melodySplitBoostDeg = 3.0f * melEnvelope
            }
            melodyRhoRad = computeMelodyOpticalActivityRad(
                melody = melody,
                chord = chord,
                beat = beat,
                useRelativeIonianContext = useRelativeIonianContext
            )
        }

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
        val onsetSurge = if (arpIdx >= 0) {
            0.12f * exp(-5.0f * arpSlotProgress)
        } else {
            0.16f * exp(-4.0f * chordProgress)
        }
        val beatPulse = if (isPlaying) {
            val beatWave = cos((beat - 1.0) * 2.0 * PI).toFloat()
            beatWave * (0.035f + 0.065f * geom.harmonicTension)
        } else {
            0f
        }
        val thicknessScale = (1f + onsetSurge + beatPulse + melodyThicknessOffset).coerceIn(0.76f, 1.42f)

        val stageAngleDeg = baseStageDeg + precessionDeg
        val effectiveHalfAngleDeg = (geom.opticHalfAngleDeg + melodySplitBoostDeg).coerceIn(0f, 34f)
        val effectiveCutTiltDeg = (geom.cutTiltDeg + melodyTiltBoostDeg).coerceIn(0f, 28f)
        val effectiveOpticalActivityRad = (geom.baseOpticalActivityRad + melodyRhoRad).coerceIn(-1.45f, 1.45f)
        val attackBrightness = if (arpIdx >= 0) {
            0.90f + 0.16f * exp(-5.0f * arpSlotProgress) + 0.06f * geom.harmonicTension
        } else {
            0.92f + 0.14f * exp(-4.5f * chordProgress) + 0.08f * geom.harmonicTension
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
            lines = shaderLines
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

    private fun melodyStageRotationDeg(scaleDegreeNum: Int, isChromatic: Boolean): Float {
        val base = when (scaleDegreeNum.coerceIn(1, 7)) {
            1 -> 0f
            5 -> 42f
            4 -> -34f
            2 -> 68f
            6 -> -56f
            3 -> 104f
            7 -> 48f
            else -> 0f
        }
        return if (isChromatic) base + 22f else base
    }

    internal fun stageRotationDegForFifths(
        signedFifths: Int,
        hasTritone: Boolean = false,
        hasLeadingTone: Boolean = false
    ): Float {
        if (signedFifths == 0 && !hasTritone) return 0f
        return when (signedFifths) {
            0 -> 28f
            1 -> if (hasTritone) 45f else 42f
            -1 -> -36f
            2 -> 74f
            -2 -> -62f
            3 -> 112f
            -3 -> -102f
            4 -> 132f
            -4 -> -128f
            5 -> if (hasLeadingTone) 46f else 148f
            -5 -> -144f
            else -> 135f
        }
    }

    private fun isPowerDyadChord(
        chord: JsonObject,
        hasTritone: Boolean,
        chromaticToneCount: Int,
        borrowedContribution: Float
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
            borrowedContribution == 0f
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
        inversion: Int = ((chord["inversion"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 3),
        opticSign: Float = computeOpticSign(chordQuality, keyScale)
    ): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val borrowedEl = chord["borrowed"]
        val addsCount = (chord["adds"] as? JsonArray)?.size ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val susCount = (chord["suspensions"] as? JsonArray)?.size ?: 0
        val substitutions = chord["substitutions"] as? JsonArray
        val hasTriSub = substitutions?.any { (it as? JsonPrimitive)?.contentOrNull == "tri" } == true
        val borrowedContribution = if (isMajorLocked) 0f else borrowedHalfAngleDeg(borrowedEl, keyScale)

        val isDiminished = chordQuality == "diminished"
        val isAugmented = chordQuality == "augmented"
        val isPowerDyad = isPowerDyadChord(chord, hasTritone, chromaticToneCount, borrowedContribution)
        val isCleanTonicRoot = rootDegree == 1 &&
            !hasTritone &&
            !isDiminished &&
            !isAugmented &&
            applied == 0 &&
            borrowedContribution == 0f &&
            chromaticToneCount == 0 &&
            altersCount == 0 &&
            !hasTriSub
        val isTonicMediantProlongation = (rootDegree == 3 || rootDegree == 6) &&
            !hasTritone &&
            !isDiminished &&
            !isAugmented &&
            applied == 0 &&
            borrowedContribution == 0f &&
            chromaticToneCount == 0 &&
            altersCount == 0 &&
            !hasTriSub &&
            inversion == 0

        var halfAngle = when {
            // 1. Extreme asymmetry: Locrian i°, dim7/half-dim7, augmented (e.g. Harmonic Minor III+)
            isDiminished && rootDegree == 1 -> 28f
            isDiminished && type >= 7 -> 27.5f
            isAugmented -> 27f

            // 2. Clean tonic root (I / i): Isometric power dyad, cadential I64 dominant,
            //    chiral Trigonal color (Isus, Imaj7, Iadd9), Calcite minor i7/i9, or pure uniaxial I/i
            isCleanTonicRoot -> when {
                isPowerDyad -> 0f
                inversion == 2 -> 20.5f // Cadential 6/4 functions as dominant
                susCount > 0 -> 2.5f // Isus2 / Isus4 -> Trigonal chiral Airy spiral
                opticSign < 0f && (type >= 7 || addsCount > 0) && !hasLeadingTone && !hasSubdominantFour -> 0f // Minor i7/i9 -> Hexagonal Calcite 3̄m
                type >= 7 || addsCount > 0 || hasSubdominantFour -> 2.5f // Imaj7 / Iadd9 -> Trigonal chiral
                else -> 0f // Pure I (Tetragonal) or i (Hexagonal)
            }

            // 3. Tonic-function mediants (iii, vi in Major; III, VI in Minor/modes) -> Chiral Trigonal Quartz
            isTonicMediantProlongation -> 3.2f

            // 4. Tritone chords (V7, vii°, iiø) -> Dominant Monoclinic (or Triclinic with alterations/inversions)
            hasTritone -> 24f

            // 5. Dominant & Phrygian Neapolitan pull -> Monoclinic
            hasLeadingTone && (rootDegree == 5 || rootDegree == 7) -> 21f
            isPhrygianNeapolitan(keyScale, rootDegree, chordQuality, isMajorLocked) -> 20.5f

            // 6. Subdominant / Predominant & modal plagal departure -> Upright Orthorhombic
            hasSubdominantFour && (rootDegree == 2 || rootDegree == 4) -> 15f
            hasModalCharacteristicTone && (rootDegree == 2 || rootDegree == 4 || rootDegree == 5 || rootDegree == 7) -> 16f
            rootDegree == 3 || rootDegree == 6 -> 10f // Inverted mediant/submediant -> Monoclinic via cutTilt
            hasSubdominantFour -> 13.5f
            hasLeadingTone -> 14.5f
            hasModalCharacteristicTone -> 13f
            else -> 14f // Diatonic bVII / natural minor v -> Orthorhombic
        }

        if (applied != 0) {
            val appliedBoost = when (applied) {
                7 -> 27f // Secondary diminished -> Triclinic
                5 -> 21f
                2 -> 21f
                4 -> 18f
                else -> 19f
            }
            halfAngle = maxOf(halfAngle + 4f, appliedBoost)
        }

        if (borrowedContribution > 0f) {
            halfAngle = maxOf(halfAngle + borrowedContribution * 0.30f, borrowedContribution + 5f)
        }

        if (chromaticToneCount > 0) {
            halfAngle += chromaticToneCount * 3.0f
        }

        if (altersCount > 0) {
            halfAngle = maxOf(halfAngle + altersCount * 4.0f, 27.5f)
        }

        if (hasTriSub) {
            halfAngle = maxOf(halfAngle + 8f, 28.5f)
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
            "minor", "major" -> 16f
            "mixolydian", "dorian" -> 17f
            "lydian", "harmonicMinor" -> 20f
            "phrygian", "phrygianDominant" -> 23f
            "locrian" -> 26f
            else -> 18f
        }
    }

    private fun computeHarmonicLeanDeg(
        chord: JsonObject,
        keyScale: String,
        rootDegree: Int,
        hasLeadingTone: Boolean,
        hasTritone: Boolean,
        chromaticToneCount: Int,
        chordQuality: String?,
        isMajorLocked: Boolean
    ): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val substitutions = chord["substitutions"] as? JsonArray
        val hasTriSub = substitutions?.any { (it as? JsonPrimitive)?.contentOrNull == "tri" } == true
        val borrowedContribution = if (isMajorLocked) 0f else borrowedHalfAngleDeg(chord["borrowed"], keyScale)
        val isDiminished = chordQuality == "diminished"
        val isAugmented = chordQuality == "augmented"

        return when {
            (isDiminished && (rootDegree == 1 || type >= 7)) ||
                isAugmented ||
                altersCount > 0 ||
                hasTriSub ||
                applied == 7 -> 16f

            hasTritone ||
                (hasLeadingTone && (rootDegree == 5 || rootDegree == 7)) ||
                isPhrygianNeapolitan(keyScale, rootDegree, chordQuality, isMajorLocked) ||
                applied != 0 ||
                borrowedContribution > 0f ||
                chromaticToneCount >= 2 -> 8f

            else -> 0f
        }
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

    private fun computeChordOpticalActivityRad(
        chord: JsonObject,
        keyScale: String = "major",
        rootDegree: Int = 1,
        hasTritone: Boolean,
        hasLeadingTone: Boolean,
        hasModalCharacteristicTone: Boolean,
        chromaticToneCount: Int,
        signedFifths: Int,
        modalBrightness: Float,
        chordQuality: String? = null,
        opticSign: Float = computeOpticSign(chordQuality, keyScale),
        inversion: Int = 0,
        isMajorLocked: Boolean = false
    ): Float {
        val type = (chord["type"] as? JsonPrimitive)?.intOrNull ?: 5
        val applied = (chord["applied"] as? JsonPrimitive)?.intOrNull ?: 0
        val addsCount = (chord["adds"] as? JsonArray)?.size ?: 0
        val altersCount = (chord["alterations"] as? JsonArray)?.size ?: 0
        val susArray = chord["suspensions"] as? JsonArray
        val susCount = susArray?.size ?: 0
        val hasSus4 = susArray?.any { (it as? JsonPrimitive)?.intOrNull == 4 } == true
        val borrowedContribution = if (isMajorLocked) 0f else borrowedHalfAngleDeg(chord["borrowed"], keyScale)
        val isDiminished = chordQuality == "diminished"
        val isAugmented = chordQuality == "augmented"
        val isPowerDyad = isPowerDyadChord(chord, hasTritone, chromaticToneCount, borrowedContribution)

        // Clean tonic root (I / i): achiral on pure triads, power dyads, and Calcite i7/i9;
        // chiral Airy spiral on tonic color (Isus2/4, Imaj7, Iadd9)
        val isCleanTonicRoot = rootDegree == 1 &&
            !hasTritone &&
            !isDiminished &&
            !isAugmented &&
            applied == 0 &&
            borrowedContribution == 0f &&
            chromaticToneCount == 0 &&
            altersCount == 0
        if (isCleanTonicRoot) {
            if (isPowerDyad) return 0f
            if (inversion == 2) return 0.22f // Cadential 6/4
            if (susCount > 0) return if (hasSus4) -0.34f else 0.34f
            if (opticSign < 0f && (type >= 7 || addsCount > 0) && !hasLeadingTone) return 0f // Calcite 3̄m
            if (type >= 7 || addsCount > 0) return 0.32f // Imaj7 / Iadd9 -> Right Quartz (32 R)
            return 0f // Pure I / i -> Tetragonal / Hexagonal
        }

        // Diatonic tonic-prolongation mediants -> Right Quartz (iii / III) vs Left Quartz (vi / VI)
        if ((rootDegree == 3 || rootDegree == 6) &&
            !hasTritone &&
            !isDiminished &&
            !isAugmented &&
            applied == 0 &&
            borrowedContribution == 0f &&
            chromaticToneCount == 0 &&
            altersCount == 0 &&
            inversion == 0
        ) {
            return if (rootDegree == 3) 0.36f else -0.36f
        }

        var magnitude = 0f
        if (hasTritone) magnitude += 0.34f
        if (isAugmented) magnitude += 0.44f
        if (hasLeadingTone && !hasTritone) magnitude += 0.18f
        if (hasModalCharacteristicTone && !hasTritone) magnitude += 0.12f
        if (applied != 0) magnitude += 0.26f
        if (borrowedContribution > 0f && !hasTritone) magnitude += 0.18f
        magnitude += chromaticToneCount * 0.20f
        magnitude += altersCount * 0.18f + susCount * 0.16f
        if (magnitude < 0.01f) return 0f

        val chirality = when {
            isPhrygianNeapolitan(keyScale, rootDegree, chordQuality, isMajorLocked) -> -1f
            signedFifths > 0 -> 1f
            signedFifths < 0 -> -1f
            else -> if (modalBrightness >= 0f) 1f else -1f
        }
        return (chirality * magnitude).coerceIn(-0.95f, 0.95f)
    }

    private fun computeMelodyOpticalActivityRad(
        melody: ConoscopicMelodySnapshot,
        chord: ConoscopicChordSnapshot?,
        beat: Double,
        useRelativeIonianContext: Boolean = false,
        halfAngleDeg: Float? = null
    ): Float {
        val melDuration = (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)
        val progress = ((beat - melody.startBeat) / melDuration).toFloat().coerceIn(0f, 1f)
        val env = 0.55f + 0.45f * exp(-3.0f * progress)

        val melPc = Math.floorMod(melody.midiNote, 12)
        val isChordTone = chord?.chordPitchClasses?.any { it == melPc } ?: false
        val leapMag = abs(melody.intervalFromPrevSemitones).coerceAtMost(12) / 12f
        val isChrom = if (useRelativeIonianContext) melody.isChromaticInMajor else melody.isChromatic
        val degNum = if (useRelativeIonianContext) melody.majorScaleDegreeNum else melody.scaleDegreeNum
        val modalAlt = if (useRelativeIonianContext) melody.modalAlterationInMajor else melody.modalAlterationInKey
        val isChar = if (useRelativeIonianContext) {
            melody.semitonesFromMajor == 11 || melody.semitonesFromMajor == 5
        } else {
            melody.isModalCharacteristic
        }

        // Pure uniaxial melody pillars (1̂ / 5̂ stepwise) stay achiral (zero flicker)
        if (halfAngleDeg != null && halfAngleDeg <= 0.5f && !isChrom) {
            return 0f
        }

        // Trigonal chiral triad/mediant melodies (3̂, 6̂, or expressive triad leaps) carry crisp R/L Airy spirals
        if (halfAngleDeg != null && halfAngleDeg in 1.0f..6.0f && !isChrom) {
            val chirality = when {
                melody.intervalFromPrevSemitones > 0 -> 1f
                melody.intervalFromPrevSemitones < 0 -> -1f
                modalAlt < 0 -> -1f
                degNum == 6 -> -1f
                else -> 1f
            }
            return (chirality * (0.34f + leapMag * 0.14f) * env).coerceIn(-0.60f, 0.60f)
        }

        // Keep upright Orthorhombic diatonic degrees (4̂, 2̂, extensions) gentle so they don't trip Monoclinic
        if (halfAngleDeg != null && halfAngleDeg in 10.0f..18.0f && !isChrom && isChordTone) {
            val chirality = if (melody.intervalFromPrevSemitones >= 0) 1f else -1f
            return (chirality * (0.08f + leapMag * 0.08f) * env).coerceIn(-0.20f, 0.20f)
        }

        var mag = leapMag * 0.34f
        if (!isChordTone) mag += 0.36f
        if (isChrom) mag += 0.38f
        if (degNum == 7 || isChar) mag += 0.18f

        val chirality = when {
            melody.intervalFromPrevSemitones > 0 -> 1f
            melody.intervalFromPrevSemitones < 0 -> -1f
            modalAlt < 0 -> -1f
            else -> if (degNum >= 5) 1f else -1f
        }
        return (chirality * mag * env).coerceIn(-0.95f, 0.95f)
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

    internal fun computeBirefringence(
        chord: JsonObject,
        hasTritone: Boolean = false,
        chromaticToneCount: Int = 0,
        rootDegree: Int = 1,
        keyScale: String = "major",
        isMajorLocked: Boolean = false,
        modalBrightness: Float = 0f
    ): Float {
        val borrowedContribution = if (isMajorLocked) 0f else borrowedHalfAngleDeg(chord["borrowed"], keyScale)
        if (rootDegree == 1 && isPowerDyadChord(chord, hasTritone, chromaticToneCount, borrowedContribution)) {
            return 0.013f // Open tonic 5th (I5 / i5) -> Isometric isotropic equilibrium
        }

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

        // Subtle modal optical-density nuance across parallel modes (Lydian/HarmonicMinor richer; Mixolydian softer)
        val canonical = canonicalScaleName(keyScale)
        val modalDelta = when (canonical) {
            "lydian", "harmonicMinor" -> 0.002f
            "mixolydian" -> -0.002f
            else -> modalBrightness * 0.001f
        }
        dn += modalDelta

        return dn.coerceIn(0.012f, 0.086f)
    }

    internal fun computeCutTiltDeg(
        inversion: Int,
        hasPedal: Boolean,
        chromaticToneCount: Int = 0,
        harmonicLeanDeg: Float = 0f
    ): Float {
        val inv = inversion.coerceIn(0, 3)
        val invTilt = when (inv) {
            0 -> 0f
            1 -> 10f
            2 -> 17f
            else -> 23f
        }
        val leanContrib = if (inv == 0) {
            harmonicLeanDeg.coerceIn(0f, 18f)
        } else {
            (harmonicLeanDeg * 0.25f).coerceIn(0f, 4f)
        }
        val extra = (if (hasPedal) 4f else 0f) +
            if (inv == 0 && chromaticToneCount >= 2 && harmonicLeanDeg < 6f) 5f else 0f
        return (invTilt + leanContrib + extra).coerceIn(0f, 27f)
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
                        consonanceLcmOverride = consLcm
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
                    consonanceLcmOverride = consLcm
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
                        consonanceLcmOverride = consLcm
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
                consonanceLcmOverride = consLcm
            )
        }

        return normalizeAndMergeLines(rawLines)
    }

    private fun normalizeAndMergeLines(rawLines: List<ConoscopicSpectralLine>): List<ConoscopicSpectralLine> {
        if (rawLines.isEmpty()) return emptyList()
        val merged = mutableListOf<ConoscopicSpectralLine>()
        for (candidate in rawLines) {
            val existingIdx = merged.indexOfFirst {
                abs(it.opticalFrequencyTHz - candidate.opticalFrequencyTHz) < 1.5f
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

    private var dispersion = 0.14f

    private var thicknessScale = 1f
    private var thicknessVel = 0f

    private var bandSharpness = CONOSCOPIC_CRISP_BAND_SHARPNESS
    private var overallIntensity = 1f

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
        birefringence = (birefringence + birefringenceVel * dt).coerceIn(0.012f, 0.105f)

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
        thicknessScale = (thicknessScale + thicknessVel * dt).coerceIn(0.70f, 1.50f)

        opticSign += (targetOpticSign - opticSign) * fastAlpha
        compensatorNm += (targetCompensatorNm - compensatorNm) * fastAlpha
        analyzerAngleRad += shortestAngleDelta(analyzerAngleRad, targetAnalyzerAngleRad) * fastAlpha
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
            val leapFactor = (melody.intervalFromPrevSemitones.coerceIn(-12, 12) / 12f)
            val beatPulse = cos((beat - 1.0) * 2.0 * PI).toFloat() * 0.045f
            out.thicknessScale = (1f + 0.14f * melEnv + 0.24f * leapFactor * melEnv + beatPulse)
                .coerceIn(0.74f, 1.44f)
            out.overallIntensity = 0.90f + 0.22f * melEnv
            out.lines = cachedLines
            return out
        }

        if (chord == null) return out
        val geom = chord.geometry(useRelativeIonianContext)
        val baseStageDeg = ConoscopicHarmonicMapper.stageRotationDegForFifths(
            signedFifths = geom.signedFifths,
            hasTritone = chord.hasTritone,
            hasLeadingTone = geom.hasLeadingTone
        )
        val livePhase = (beat - 1.0) * PI
        val precessionDeg = (sin(livePhase) * (2.5f + 13.5f * geom.harmonicTension)).toFloat()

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
        val onsetSurge = if (arpToneIndex >= 0) {
            0.12f * exp(-5.0f * arpSlotProgress)
        } else {
            0.16f * exp(-4.0f * chordProgress)
        }
        val beatPulse = cos((beat - 1.0) * 2.0 * PI).toFloat() * (0.035f + 0.065f * geom.harmonicTension)

        var melodyThicknessOffset = 0f
        if (melody != null) {
            val melProgress = ((beat - melody.startBeat) /
                (melody.endBeat - melody.startBeat).coerceAtLeast(0.18)).toFloat().coerceIn(0f, 1f)
            val melEnv = exp(-2.8f * melProgress)
            val leapFactor = (melody.intervalFromPrevSemitones.coerceIn(-12, 12) / 12f)
            val pitchHeightFactor = ((melody.midiNote - 64f) / 18f).coerceIn(-0.6f, 0.8f)
            melodyThicknessOffset = (leapFactor * 0.22f * melEnv) + (pitchHeightFactor * 0.12f)
        }
        out.stageAngleRad = (baseStageDeg + precessionDeg) * degToRad
        out.thicknessScale = (1f + onsetSurge + beatPulse + melodyThicknessOffset).coerceIn(0.76f, 1.42f)
        out.overallIntensity = if (arpToneIndex >= 0) {
            0.90f + 0.16f * exp(-5.0f * arpSlotProgress) + 0.06f * geom.harmonicTension
        } else {
            0.92f + 0.14f * exp(-4.5f * chordProgress) + 0.08f * geom.harmonicTension
        }
        out.lines = cachedLines
        return out
    }
}
