package com.acquiring.android

import android.database.sqlite.SQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ConoscopicHarmonicMapperTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun chordJson(
        root: Int,
        beat: Double,
        duration: Double = 4.0,
        type: Int = 5,
        inversion: Int = 0,
        applied: Int = 0,
        borrowed: String = "",
        adds: List<Int> = emptyList(),
        alterations: List<String> = emptyList(),
        suspensions: List<Int> = emptyList(),
        omits: List<Int> = emptyList(),
        substitutions: List<String> = emptyList(),
        pedal: String? = null,
        isRest: Boolean = false
    ): JsonObject = buildJsonObject {
        put("root", root)
        put("beat", beat)
        put("duration", duration)
        put("type", type)
        put("inversion", inversion)
        put("applied", applied)
        put("borrowed", borrowed)
        put("adds", buildJsonArray { adds.forEach { add(JsonPrimitive(it)) } })
        put("alterations", buildJsonArray { alterations.forEach { add(JsonPrimitive(it)) } })
        put("suspensions", buildJsonArray { suspensions.forEach { add(JsonPrimitive(it)) } })
        put("omits", buildJsonArray { omits.forEach { add(JsonPrimitive(it)) } })
        put("substitutions", buildJsonArray { substitutions.forEach { add(JsonPrimitive(it)) } })
        if (pedal != null) put("pedal", pedal)
        put("isRest", isRest)
    }

    private fun sectionInKey(
        tonic: String,
        scale: String,
        chords: List<JsonObject>,
        notes: JsonArray = buildJsonArray {}
    ): ExtractedSection {
        val metadata = buildJsonObject {
            put("keys", buildJsonArray {
                add(buildJsonObject {
                    put("beat", 1)
                    put("tonic", tonic)
                    put("scale", scale)
                })
            })
            put("tempos", buildJsonArray {
                add(buildJsonObject {
                    put("beat", 1)
                    put("bpm", 120)
                })
            })
            put("meters", buildJsonArray {
                add(buildJsonObject {
                    put("beat", 1)
                    put("numBeats", 4)
                    put("beatUnit", 1)
                })
            })
            put("endBeat", 33)
        }
        return ExtractedSection(
            sectionName = "Test",
            chords = chords,
            notes = notes,
            metadata = metadata
        )
    }

    @Test
    fun allFiveHarmonicMappingsBehaveAsSpecified() {
        val chords = listOf(
            // Beat 1..5: Diatonic I triad in root position (C major)
            chordJson(root = 1, beat = 1.0, type = 5, inversion = 0),
            // Beat 5..9: Dominant V7 in 1st inversion (G7/B)
            chordJson(root = 5, beat = 5.0, type = 7, inversion = 1),
            // Beat 9..13: Borrowed iv(min) in 2nd inversion (Fm/C)
            chordJson(root = 4, beat = 9.0, type = 5, inversion = 2, borrowed = "minor"),
            // Beat 13..17: Applied V9(#11)/V in 3rd inversion (D9#11/C)
            chordJson(root = 5, beat = 13.0, type = 9, inversion = 3, applied = 5, alterations = listOf("#11")),
            // Beat 17..21: Rest
            chordJson(root = 1, beat = 17.0, isRest = true)
        )
        val melody = listOf(
            MelodyNote(sd = "5", beat = 1.0, duration = 2.0, octave = 0, isRest = false)
        )
        val section = sectionInKey("C", "major", chords)
        val data = ConoscopicHarmonicMapper.buildSectionData(section, melody)
        val prefs = ConoscopicVisualPreferences()

        val tonicFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val domFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 5.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val borrowedFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 9.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val appliedExtFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 13.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val restFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 18.0, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )

        // 1. Musical frequency -> optical frequency spectral lines present & normalized
        assertTrue(tonicFrame.opticalState.lines.size >= 3)
        assertEquals(
            1f,
            tonicFrame.opticalState.lines.sumOf { it.weight.toDouble() }.toFloat(),
            1e-3f
        )

        // 2. Functional root -> stage rotation: 45 deg + 15 deg per fifth (I = 45, V = 60, IV = 30, V/V = 75)
        assertEquals(45f, tonicFrame.stageAngleDeg, 0.01f)
        assertEquals(60f, domFrame.stageAngleDeg, 0.01f)
        assertEquals(30f, borrowedFrame.stageAngleDeg, 0.01f)
        assertEquals(75f, appliedExtFrame.stageAngleDeg, 0.01f)

        // 3. Harmonic tension -> 2V & optic sign: Tonic I is uniaxial (2V=0, +), V7 splits wide (48 deg, +),
        // borrowed minor iv splits with negative optic sign (30 deg, -), applied V9#11/V splits wide
        assertEquals(0f, tonicFrame.opticAxialAngle2VDeg, 0.01f)
        assertEquals(1f, tonicFrame.opticSign, 0.01f) // Major triad -> positive
        assertTrue("V7 tritone should split melatopes widely", domFrame.opticAxialAngle2VDeg >= 45f)
        assertTrue("Borrowed minor iv should split melatopes", borrowedFrame.opticAxialAngle2VDeg >= 28f)
        assertEquals(-1f, borrowedFrame.opticSign, 0.01f) // Minor triad -> negative
        assertTrue("Applied altered dominant should split melatopes widely", appliedExtFrame.opticAxialAngle2VDeg >= 50f)

        // 4. Extensions -> plate thicknessScale grows monotonically (one equal layer per active note),
        // while birefringence stays constant across sounding chords and drops to 0 on rest
        assertEquals(CONOSCOPIC_BASE_BIREFRINGENCE, tonicFrame.activeChord!!.birefringence, 1e-4f)
        assertEquals(CONOSCOPIC_BASE_BIREFRINGENCE, domFrame.activeChord!!.birefringence, 1e-4f)
        assertTrue(tonicFrame.opticalState.thicknessScale < domFrame.opticalState.thicknessScale)
        assertTrue(domFrame.opticalState.thicknessScale < appliedExtFrame.opticalState.thicknessScale)

        // 5. Inversions -> perpendicular crystal cut tilt increases monotonically (0 < 7 < 13 < 19 deg)
        assertEquals(0f, tonicFrame.cutTiltDeg, 0.01f)
        assertEquals(7f, domFrame.cutTiltDeg, 0.5f)
        assertEquals(13f, borrowedFrame.cutTiltDeg, 0.5f)
        assertEquals(19f, appliedExtFrame.cutTiltDeg, 0.5f)
        assertEquals((kotlin.math.PI / 2.0).toFloat(), domFrame.opticalState.cutAzimuthRad, 1e-4f)

        // Rest decays intensity cleanly with no active chord and zero birefringence (cubic)
        assertNull(restFrame.activeChord)
        assertTrue(restFrame.opticalState.lines.isEmpty())
        assertEquals(0f, restFrame.opticalState.birefringence, 1e-4f)
        assertTrue(restFrame.opticalState.overallIntensity < 0.3f)
    }

    @Test
    fun rootOnlyModeAndTransposeUpdatePitchLabelsWhileKeepingTonicAnchoredOpticalSpectrum() {
        val section = sectionInKey(
            "C", "major",
            listOf(
                chordJson(root = 1, beat = 1.0, type = 7, inversion = 0),
                chordJson(root = 2, beat = 5.0, type = 5, inversion = 0)
            )
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())
        val prefs = ConoscopicVisualPreferences(
            frequencyMode = ConoscopicFrequencyMode.OCTAVE_FOLDED,
            includeMelody = false
        )

        val fullFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val rootFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = true,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val transposedRootFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 2, isSimpleMode = true,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val iiRootFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 5.5, globalTranspose = 0, isSimpleMode = true,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )

        assertTrue("Full Cmaj7 should emit multiple lines", fullFrame.opticalState.lines.size >= 4)
        assertEquals("Root-only should emit a single root optical line", 1, rootFrame.opticalState.lines.size)
        assertEquals("C", rootFrame.opticalState.lines.single().pitchLabel)
        assertEquals("D", transposedRootFrame.opticalState.lines.single().pitchLabel)
        // Vocal transposition preserves tonic-anchored functional optical frequency (1̂ stays at 405 THz)
        assertEquals(
            CONOSCOPIC_TONIC_ANCHOR_THZ,
            rootFrame.opticalState.lines.single().opticalFrequencyTHz,
            0.05f
        )
        assertEquals(
            rootFrame.opticalState.lines.single().opticalFrequencyTHz,
            transposedRootFrame.opticalState.lines.single().opticalFrequencyTHz,
            0.01f
        )
        // Moving to scale degree 2̂ (ii) raises optical frequency by exact 2^(2/12) ratio
        assertTrue(
            "Moving from 1̂ to 2̂ raises tonic-anchored optical frequency",
            iiRootFrame.opticalState.lines.single().opticalFrequencyTHz >
                rootFrame.opticalState.lines.single().opticalFrequencyTHz * 1.11f
        )
    }

    @Test
    fun lockInMajorShiftsTonicReferenceToRelativeMajor() {
        // In A minor, C major chord is III (signed fifths from A = -3); in relative C major, it is I (0 deg)
        val section = sectionInKey(
            "A", "minor",
            listOf(chordJson(root = 3, beat = 1.0, type = 5))
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())
        val prefs = ConoscopicVisualPreferences(includeMelody = false)

        val minorContext = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val majorLocked = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = true, melodyChordBalance = 0.5f, preferences = prefs
        )

        assertEquals("III in A minor (-3 fifths) should sit at 0 deg (45 - 45)", 0f, minorContext.stageAngleDeg, 0.01f)
        assertEquals("Lock in Major re-centers C major as I at 45 deg", 45f, majorLocked.stageAngleDeg, 0.01f)
    }

    @Test
    fun diatonicScaleDegreesAndMelodyLeapsDriveDynamicMotion() {
        val chords = listOf(
            chordJson(root = 1, beat = 1.0, type = 5), // I (1-3-5)
            chordJson(root = 4, beat = 5.0, type = 5), // IV (4-6-1)
            chordJson(root = 5, beat = 9.0, type = 7)  // V7 (5-7-2-4 tritone!)
        )
        val melody = listOf(
            MelodyNote(sd = "1", beat = 1.0, duration = 2.0, octave = 0, isRest = false),
            MelodyNote(sd = "#4", beat = 3.0, duration = 2.0, octave = 1, isRest = false), // chromatic ascending leap
            MelodyNote(sd = "3", beat = 5.0, duration = 2.0, octave = 0, isRest = false)  // descending resolution
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(sectionInKey("C", "major", chords), melody)
        val prefs = ConoscopicVisualPreferences(includeMelody = true)

        val iClean = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val iWithChromaticLeap = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 3.1, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val ivFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 5.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val v7PlayingA = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 9.05, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs, isPlaying = true
        )
        val v7PlayingB = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 9.50, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs, isPlaying = true
        )

        // Progressive scale-degree biaxial split: I (0) < IV (30) < V7 (48)
        assertEquals(0f, iClean.opticAxialAngle2VDeg, 0.01f)
        assertTrue("IV (4-6-1) should open twin melatopes", ivFrame.opticAxialAngle2VDeg >= 28f)
        assertTrue("V7 (tritone 4-7) should split wider than IV", v7PlayingA.opticAxialAngle2VDeg > ivFrame.opticAxialAngle2VDeg)

        // Ascending chromatic melody leap ignites positive Airy spiral on melody (while beat does not change thickness)
        assertTrue("Ascending chromatic leap should ignite positive optical activity", iWithChromaticLeap.opticalActivityDeg > 15f)
        assertEquals(
            "Beat pulse must modulate brightness only and keep chord thicknessScale constant",
            v7PlayingA.opticalState.thicknessScale,
            v7PlayingB.opticalState.thicknessScale,
            1e-4f
        )
        assertTrue(
            "Beat pulse must visibly modulate brightness (overallIntensity)",
            v7PlayingA.opticalState.overallIntensity > v7PlayingB.opticalState.overallIntensity
        )

        // Live playback caps stage wobble cleanly within +-5 deg around the 60 deg dominant angle
        assertTrue(
            "Held dominant chord wobble must stay capped within +-5 deg of 60 deg",
            kotlin.math.abs(v7PlayingA.stageAngleDeg - 60f) <= 5.05f &&
                kotlin.math.abs(v7PlayingB.stageAngleDeg - 60f) <= 5.05f
        )
        assertTrue(
            "Held dominant chord should gently breathe while playing",
            kotlin.math.abs(v7PlayingA.stageAngleDeg - v7PlayingB.stageAngleDeg) > 0.5f
        )
    }

    @Test
    fun smootherConvergesCleanlyAcrossTransitions() {
        val smoother = ConoscopicStateSmoother()
        val start = ConoscopicOpticalState(
            stageAngleRad = 0f,
            opticHalfAngleRad = 0f,
            birefringence = 0.022f,
            opticalActivityRad = 0f,
            thicknessScale = 1f
        )
        val target = ConoscopicOpticalState(
            stageAngleRad = 0.78f,
            opticHalfAngleRad = 0.42f,
            birefringence = 0.055f,
            opticalActivityRad = 0.65f,
            thicknessScale = 1.24f
        )

        var now = 1_000_000_000L
        smoother.step(start, now, bpm = 120.0, immediate = true)
        assertTrue(smoother.isSettling(target))

        var current = start
        repeat(90) {
            now += 16_666_667L // 60 fps
            current = smoother.step(target, now, bpm = 120.0)
        }
        assertEquals(target.stageAngleRad, current.stageAngleRad, 0.015f)
        assertEquals(target.opticHalfAngleRad, current.opticHalfAngleRad, 0.015f)
        assertEquals(target.birefringence, current.birefringence, 0.001f)
        assertEquals(target.opticalActivityRad, current.opticalActivityRad, 0.015f)
        assertEquals(target.thicknessScale, current.thicknessScale, 0.015f)
    }

    @Test
    fun splitChordAndMelodyEvaluatorsSeparateLayersAndProduceMelodicIntervalTrail() {
        val chords = listOf(
            chordJson(root = 1, beat = 1.0, duration = 8.0, type = 5) // Held C major I
        )
        val melody = listOf(
            MelodyNote(sd = "1", beat = 1.0, duration = 2.0, octave = 0, isRest = false),
            MelodyNote(sd = "#4", beat = 3.0, duration = 2.0, octave = 0, isRest = false)
            // Beat 5..9: melody rests while chord continues holding
        )
        val section = sectionInKey("C", "major", chords)
        val dataWithMelody = ConoscopicHarmonicMapper.buildSectionData(section, melody)
        val dataNoMelody = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())
        val prefs = ConoscopicVisualPreferences(splitChordAndMelody = true, includeMelody = true)

        // Chord-only evaluator must be strictly invariant to melody notes
        val chordWith = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            dataWithMelody, beat = 3.1, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val chordWithout = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            dataNoMelody, beat = 3.1, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        assertEquals(chordWithout.opticAxialAngle2VDeg, chordWith.opticAxialAngle2VDeg, 1e-4f)
        assertEquals(chordWithout.opticalActivityDeg, chordWith.opticalActivityDeg, 1e-4f)
        assertEquals(chordWithout.hudLines.size, chordWith.hudLines.size)

        // Melody-only evaluator: tonic chord tone is uniaxial; chromatic #4 splits wide + leaves decaying trail
        val melTonic = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
            dataWithMelody, beat = 1.5, globalTranspose = 0, useRelativeIonianContext = false, preferences = prefs
        )
        val melLeapStart = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
            dataWithMelody, beat = 3.05, globalTranspose = 0, useRelativeIonianContext = false, preferences = prefs
        )
        val melLeapSustained = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
            dataWithMelody, beat = 3.65, globalTranspose = 0, useRelativeIonianContext = false, preferences = prefs
        )
        val melRest = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
            dataWithMelody, beat = 6.0, globalTranspose = 0, useRelativeIonianContext = false, preferences = prefs
        )

        assertEquals(0f, melTonic.opticAxialAngle2VDeg, 0.01f)
        assertTrue("Chromatic #4 non-chord melody should split melatopes wide (>= 55 deg)", melLeapStart.opticAxialAngle2VDeg >= 55f)
        assertTrue("Ascending chromatic leap should ignite Airy spiral", melLeapStart.opticalActivityDeg > 15f)
        assertEquals("Chord layer itself must have zero optical activity", 0f, chordWith.opticalActivityDeg, 1e-4f)
        assertEquals("Melody visualizer must emit strictly 1 line immediately after leap", 1, melLeapStart.hudLines.size)
        assertEquals(1, melLeapStart.opticalState.lines.size)
        assertEquals("Sustained melody emits 1 pure optical line", 1, melLeapSustained.hudLines.size)
        assertNull("Melody rest should have no active melody while chord still holds", melRest.activeMelody)
        assertEquals(0f, melRest.opticalState.birefringence, 1e-4f)
        assertTrue("Melody rest should dim intensity cleanly", melRest.opticalState.overallIntensity < 0.25f)
    }

    @Test
    fun consonanceSchemeIsTransposeInvariantRespectsLockInMajorAndMichelLevySeparatesHudLines() {
        val section = sectionInKey(
            "A", "minor",
            listOf(
                chordJson(root = 3, beat = 1.0, type = 5), // C major (III in A minor; I in C major)
                chordJson(root = 5, beat = 5.0, type = 7, borrowed = "harmonicMinor") // E7 (contains G# = M7 above A)
            )
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())
        val consPrefs = ConoscopicVisualPreferences(
            colorScheme = ConoscopicColorScheme.CONSONANCE,
            includeMelody = false
        )

        val base = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = consPrefs
        )
        val transposed = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 5, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = consPrefs
        )
        val majorLocked = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = true, melodyChordBalance = 0.5f, preferences = consPrefs
        )

        // Transposition shifts optical frequencies but preserves exact JI LCM consonance values
        assertEquals(base.peakConsonanceLcm, transposed.peakConsonanceLcm)
        assertEquals(
            base.hudLines.mapNotNull { it.consonanceLcm }.sorted(),
            transposed.hudLines.mapNotNull { it.consonanceLcm }.sorted()
        )
        // Lock in Major turns C-E-G into I (tonic LCMs 1, 20, 6; worst pairwise E-G m3 = 30 -> peak 30)
        // vs III in A minor (C=30, E=6, G=45 relative to A -> peak 45)
        assertEquals(45, base.peakConsonanceLcm)
        assertEquals(30, majorLocked.peakConsonanceLcm)

        // Michel-Levy feeds 8 broadband continuum lines in pure additive Blend mode while keeping musical pitches on hudLines
        val mlPrefs = ConoscopicVisualPreferences(
            colorScheme = ConoscopicColorScheme.MICHEL_LEVY,
            includeMelody = false,
            crispDiscreteBands = true
        )
        val mlFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = mlPrefs
        )
        assertEquals(8, mlFrame.opticalState.lines.size)
        assertEquals(3, mlFrame.hudLines.size)
        assertEquals(CONOSCOPIC_BLEND_BAND_SHARPNESS, mlFrame.opticalState.bandSharpness, 1e-4f)
        assertTrue(mlFrame.opticalState.lines.all { it.phaseOffsetRad == 0f })
    }

    @Test
    fun pairwiseConsonanceTurnsV7TritoneColdBlueWhileTonicTriadStaysWarm() {
        val section = sectionInKey(
            "C", "major",
            listOf(
                chordJson(root = 1, beat = 1.0, type = 5), // I: C-E-G
                chordJson(root = 5, beat = 5.0, type = 7)  // V7: G-B-D-F (contains B-F tritone = 1440!)
            )
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())
        val prefs = ConoscopicVisualPreferences(
            colorScheme = ConoscopicColorScheme.CONSONANCE,
            includeMelody = false
        )

        val tonic = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )
        val dominant = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 5.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = prefs
        )

        // Tonic triad I stays warm across all tones (peak LCM = 30 from E-G minor 3rd)
        assertEquals(30, tonic.peakConsonanceLcm)
        assertTrue(
            "All tones in tonic triad I should glow warm (r > b)",
            tonic.hudLines.all { it.linearR > it.linearB }
        )

        // Dominant V7 exposes the B-F tritone (LCM 1440) and pulls both F and B sharply into cold blue
        assertEquals(1440, dominant.peakConsonanceLcm)
        val fLine = dominant.hudLines.first { it.pitchLabel == "F" }
        val bLine = dominant.hudLines.first { it.pitchLabel == "B" }
        val gLine = dominant.hudLines.first { it.pitchLabel == "G" }
        assertEquals(1440, fLine.consonanceLcm)
        assertEquals(1440, bLine.consonanceLcm)
        assertTrue("F participating in V7 tritone should turn blue (b > r)", fLine.linearB > fLine.linearR)
        assertTrue("B participating in V7 tritone should turn deep blue (b > r && b > g)", bLine.linearB > bLine.linearR && bLine.linearB > bLine.linearG)
        assertTrue("G (5̂ root of V7) should remain warmer than the tritone pair", gLine.linearR > gLine.linearB)
    }

    @Test
    fun crispDiscreteBandsStaggersPhaseOffsetsAndAssignsScaleDegreeLabels() {
        val section = sectionInKey(
            "C", "major",
            listOf(chordJson(root = 5, beat = 1.0, type = 7)) // V7: G-B-D-F (5̂, 7̂, 2̂, 4̂)
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())

        val crispFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f,
            preferences = ConoscopicVisualPreferences(
                colorScheme = ConoscopicColorScheme.SACRED_DEGREE,
                includeMelody = false,
                crispDiscreteBands = true
            )
        )
        val blendFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f,
            preferences = ConoscopicVisualPreferences(
                colorScheme = ConoscopicColorScheme.SACRED_DEGREE,
                includeMelody = false,
                crispDiscreteBands = false
            )
        )

        assertEquals(CONOSCOPIC_CRISP_BAND_SHARPNESS, crispFrame.opticalState.bandSharpness, 1e-4f)
        assertEquals(4, crispFrame.opticalState.lines.size)
        val expectedStep = (kotlin.math.PI / 4.0).toFloat()
        crispFrame.opticalState.lines.forEachIndexed { idx, line ->
            assertEquals(idx * expectedStep, line.phaseOffsetRad, 1e-4f)
            assertTrue("Expected non-empty scale degree badge on ${line.pitchLabel}", line.scaleDegreeLabel.isNotEmpty())
        }
        assertEquals(setOf("5̂", "7̂", "2̂", "4̂"), crispFrame.hudLines.map { it.scaleDegreeLabel }.toSet())

        assertEquals(CONOSCOPIC_BLEND_BAND_SHARPNESS, blendFrame.opticalState.bandSharpness, 1e-4f)
        assertTrue(blendFrame.opticalState.lines.all { it.phaseOffsetRad == 0f })
    }

    @Test
    fun arpeggiateShowsOnlyCurrentlyPlayingChordNoteInExactAudioOrderAndUpdatesCache() {
        val section = sectionInKey(
            "C", "major",
            listOf(chordJson(root = 5, beat = 1.0, duration = 4.0, type = 7)) // V7: 4 notes (G, B, D, F)
        )
        val melody = listOf(
            MelodyNote(sd = "1", beat = 1.0, duration = 4.0, octave = 1, isRest = false) // C5
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, melody)
        val chord = data.chords.single()
        assertEquals(4, chord.fullMidiNotes.size)

        val prefs = ConoscopicVisualPreferences(
            colorScheme = ConoscopicColorScheme.CONSONANCE,
            includeMelody = true
        )

        // arpeggiateCycles = 1.0 on a 4-note chord -> 1 note per 0.25 beats (slots at +0.05, +0.30, +0.55, +0.80)
        val chordCache = ConoscopicTargetCache(ConoscopicLayerTarget.CHORD_ONLY)
        val slotOffsets = listOf(0.05, 0.30, 0.55, 0.80)
        val seenChordMidis = mutableListOf<Int>()
        for ((expectedIdx, offset) in slotOffsets.withIndex()) {
            val beat = 1.0 + offset
            val expectedMidi = chord.fullMidiNotes[expectedIdx]
            val chordFrame = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                sectionData = data,
                beat = beat,
                globalTranspose = 0,
                isSimpleMode = false,
                useRelativeIonianContext = false,
                melodyChordBalance = 0.5f,
                preferences = prefs,
                isPlaying = true,
                arpeggiateCycles = 1.0
            )
            assertEquals("Arpeggiated chord frame must emit only 1 chord tone", 1, chordFrame.hudLines.size)
            assertEquals(1, chordFrame.opticalState.lines.size)
            assertEquals(expectedMidi, chordFrame.hudLines.single().midiNote)
            seenChordMidis += chordFrame.hudLines.single().midiNote

            // TargetCache must switch to the exact active arpeggio note on each slot
            val cachedState = chordCache.targetStateAtBeat(
                sectionData = data,
                beat = beat,
                globalTranspose = 0,
                isSimpleMode = false,
                useRelativeIonianContext = false,
                melodyChordBalance = 0.5f,
                preferences = prefs,
                isPlaying = true,
                arpeggiateCycles = 1.0
            )
            assertEquals(1, cachedState.lines.size)
            assertEquals(expectedMidi, cachedState.lines.single().midiNote)

            // Combined mode emits ONLY the 1 active arpeggio chord note + the 1 active melody note
            val combinedFrame = ConoscopicHarmonicMapper.targetFrameAtBeat(
                sectionData = data,
                beat = beat,
                globalTranspose = 0,
                isSimpleMode = false,
                useRelativeIonianContext = false,
                melodyChordBalance = 0.5f,
                preferences = prefs,
                isPlaying = true,
                arpeggiateCycles = 1.0
            )
            assertEquals(2, combinedFrame.hudLines.size)
            assertTrue(combinedFrame.hudLines.any { !it.isMelody && it.midiNote == expectedMidi })
            assertTrue(combinedFrame.hudLines.any { it.isMelody })
        }
        assertEquals(chord.fullMidiNotes.toList(), seenChordMidis)

        // When arpeggiate is OFF (0.0), all 4 chord tones emit simultaneously
        val fullChordFrame = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            sectionData = data,
            beat = 1.05,
            globalTranspose = 0,
            isSimpleMode = false,
            useRelativeIonianContext = false,
            melodyChordBalance = 0.5f,
            preferences = prefs,
            isPlaying = true,
            arpeggiateCycles = 0.0
        )
        assertEquals(4, fullChordFrame.hudLines.size)
    }

    @Test
    fun parallelModesUpdateColorsLabelsAndOpticalGeometryAcrossAllSchemes() {
        val cMajData = ConoscopicHarmonicMapper.buildSectionData(
            sectionInKey("C", "major", listOf(chordJson(root = 1, beat = 1.0, type = 5))),
            emptyList()
        )
        val cMinData = ConoscopicHarmonicMapper.buildSectionData(
            sectionInKey("C", "minor", listOf(chordJson(root = 1, beat = 1.0, type = 5))),
            emptyList()
        )
        val cLydData = ConoscopicHarmonicMapper.buildSectionData(
            sectionInKey("C", "lydian", listOf(chordJson(root = 2, beat = 1.0, type = 5))), // II = D-F#-A (#4)
            emptyList()
        )
        val cLocData = ConoscopicHarmonicMapper.buildSectionData(
            sectionInKey("C", "locrian", listOf(chordJson(root = 1, beat = 1.0, type = 5))), // i° = C-Eb-Gb (b5 tritone)
            emptyList()
        )

        val degreePrefs = ConoscopicVisualPreferences(
            colorScheme = ConoscopicColorScheme.SACRED_DEGREE,
            includeMelody = false
        )
        val majI = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            cMajData, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = degreePrefs
        )
        val minI = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            cMinData, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = degreePrefs
        )
        val lydII = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            cLydData, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = degreePrefs
        )
        val locI = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            cLocData, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = degreePrefs
        )

        // Modal degree badges reflect exact parallel-mode alterations
        assertEquals(setOf("1̂", "3̂", "5̂"), majI.hudLines.map { it.scaleDegreeLabel }.toSet())
        assertEquals(setOf("1̂", "♭3̂", "5̂"), minI.hudLines.map { it.scaleDegreeLabel }.toSet())
        assertTrue("Lydian II should carry ♯4̂ badge", lydII.hudLines.any { it.scaleDegreeLabel == "♯4̂" })
        assertTrue("Locrian i° should carry ♭5̂ badge", locI.hudLines.any { it.scaleDegreeLabel == "♭5̂" })

        // Parallel mode geometry: Major I (+1, 2V=0) vs Minor i (-1, 2V=0) vs Locrian i° (-1, wide 2V tritone split!)
        assertEquals(1f, majI.opticSign, 1e-4f)
        assertEquals(0f, majI.opticAxialAngle2VDeg, 0.01f)
        assertEquals(-1f, minI.opticSign, 1e-4f)
        assertEquals(0f, minI.opticAxialAngle2VDeg, 0.01f)
        assertEquals(-1f, locI.opticSign, 1e-4f)
        assertTrue("Locrian i° contains b5 tritone and must split melatopes widely", locI.opticAxialAngle2VDeg >= 46f)
        assertTrue("Lydian II (#4) must split melatopes wider than neutral triad", lydII.opticAxialAngle2VDeg >= 28f)

        // Parallel Major I vs Minor i must produce distinct 3rd colors across Consonance, Spectrum, Degree, Aurora
        for (scheme in listOf(
            ConoscopicColorScheme.CONSONANCE,
            ConoscopicColorScheme.SPECTRUM,
            ConoscopicColorScheme.SACRED_DEGREE,
            ConoscopicColorScheme.AURORA
        )) {
            val p = ConoscopicVisualPreferences(colorScheme = scheme, includeMelody = false)
            val majLine3 = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                cMajData, 1.5, 0, false, false, 0.5f, p
            ).hudLines.first { it.scaleDegreeLabel == "3̂" }
            val minLine3 = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                cMinData, 1.5, 0, false, false, 0.5f, p
            ).hudLines.first { it.scaleDegreeLabel == "♭3̂" }
            val rgbDiff = kotlin.math.abs(majLine3.linearR - minLine3.linearR) +
                kotlin.math.abs(majLine3.linearG - minLine3.linearG) +
                kotlin.math.abs(majLine3.linearB - minLine3.linearB)
            assertTrue("Expected parallel Major 3̂ vs Minor ♭3̂ to differ visibly in $scheme (diff=$rgbDiff)", rgbDiff > 0.08f)
        }
    }

    @Test
    fun relativeModesAndLockInMajorUpdateAllSixSchemesAndAllGeometryVariables() {
        val section = sectionInKey(
            "A", "minor",
            listOf(
                chordJson(root = 1, beat = 1.0, type = 5), // i = Am (vi in C major)
                chordJson(root = 3, beat = 5.0, type = 5)  // III = C (I in C major)
            )
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())
        val basePrefs = ConoscopicVisualPreferences(includeMelody = false)

        val amUnlocked = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = basePrefs
        )
        val amLocked = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            data, beat = 1.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = true, melodyChordBalance = 0.5f, preferences = basePrefs
        )
        val cUnlocked = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            data, beat = 5.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = false, melodyChordBalance = 0.5f, preferences = basePrefs
        )
        val cLocked = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
            data, beat = 5.5, globalTranspose = 0, isSimpleMode = false,
            useRelativeIonianContext = true, melodyChordBalance = 0.5f, preferences = basePrefs
        )

        // Effective scale switches from minor -> major
        assertEquals("minor", amUnlocked.effectiveScale)
        assertEquals("major", amLocked.effectiveScale)

        // Unlocked in A minor: Am (i) is uniaxial home (2V=0, alpha=45, rho=0);
        // C (III, -3 fifths) has small 2V=16 deg so eye-line direction (0 deg) is visible, with rho=0 on chords
        assertEquals(0f, amUnlocked.opticAxialAngle2VDeg, 0.01f)
        assertEquals(45f, amUnlocked.stageAngleDeg, 0.01f)
        assertEquals(0f, amUnlocked.opticalActivityDeg, 0.01f)
        assertEquals(16f, cUnlocked.opticAxialAngle2VDeg, 0.5f)
        assertEquals(0f, cUnlocked.opticalActivityDeg, 0.01f)
        assertEquals(0f, cUnlocked.stageAngleDeg, 0.01f)

        // Locked in Major (C major): C (I) snaps to uniaxial home (2V=0, alpha=45, rho=0);
        // Am (vi, +3 fifths) opens 2V=16 deg at 90 deg (calm cross alignment) with rho=0 on chords
        assertEquals(0f, cLocked.opticAxialAngle2VDeg, 0.01f)
        assertEquals(45f, cLocked.stageAngleDeg, 0.01f)
        assertEquals(0f, cLocked.opticalActivityDeg, 0.01f)
        assertEquals(16f, amLocked.opticAxialAngle2VDeg, 0.5f)
        assertEquals(0f, amLocked.opticalActivityDeg, 0.01f)
        assertEquals(90f, amLocked.stageAngleDeg, 0.01f)

        // Degree badges re-anchor cleanly (A: 1̂ -> 6̂; C: ♭3̂ -> 1̂)
        assertEquals("1̂", amUnlocked.hudLines.first { it.pitchLabel == "A" }.scaleDegreeLabel)
        assertEquals("6̂", amLocked.hudLines.first { it.pitchLabel == "A" }.scaleDegreeLabel)
        assertEquals("♭3̂", amUnlocked.hudLines.first { it.pitchLabel == "C" }.scaleDegreeLabel)
        assertEquals("1̂", amLocked.hudLines.first { it.pitchLabel == "C" }.scaleDegreeLabel)

        // ALL SIX color schemes must visibly respond to toggling Lock in Major!
        for (scheme in ConoscopicColorScheme.entries) {
            val prefs = ConoscopicVisualPreferences(colorScheme = scheme, includeMelody = false)
            val unlocked = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                data, 1.5, 0, false, false, 0.5f, prefs
            )
            val locked = ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                data, 1.5, 0, false, true, 0.5f, prefs
            )
            val delta = unlocked.opticalState.lines.zip(locked.opticalState.lines).sumOf { (u, l) ->
                (kotlin.math.abs(u.linearR - l.linearR) +
                    kotlin.math.abs(u.linearG - l.linearG) +
                    kotlin.math.abs(u.linearB - l.linearB) +
                    kotlin.math.abs(u.weight - l.weight) +
                    kotlin.math.abs(u.opticalFrequencyTHz - l.opticalFrequencyTHz) / 100f).toDouble()
            }
            assertTrue("Expected Lock in Major to update optical spectrum/colors in $scheme (delta=$delta)", delta > 0.05)
        }
    }

    @Test
    fun midSectionParallelAndRelativeModulationUpdatesInstantaneousModeAndCache() {
        val metadata = buildJsonObject {
            put("keys", buildJsonArray {
                add(buildJsonObject { put("beat", 1); put("tonic", "C"); put("scale", "major") })
                add(buildJsonObject { put("beat", 5); put("tonic", "C"); put("scale", "minor") })
                add(buildJsonObject { put("beat", 9); put("tonic", "Eb"); put("scale", "major") })
            })
            put("tempos", buildJsonArray { add(buildJsonObject { put("beat", 1); put("bpm", 120) }) })
            put("meters", buildJsonArray { add(buildJsonObject { put("beat", 1); put("numBeats", 4); put("beatUnit", 1) }) })
            put("endBeat", 13)
        }
        val section = ExtractedSection(
            sectionName = "Modulating",
            chords = listOf(
                chordJson(root = 1, beat = 1.0, duration = 4.0, type = 5), // C major I
                chordJson(root = 1, beat = 5.0, duration = 4.0, type = 5), // C minor i (parallel)
                chordJson(root = 1, beat = 9.0, duration = 4.0, type = 5)  // Eb major I (relative to C minor)
            ),
            notes = buildJsonArray {},
            metadata = metadata
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(section, emptyList())
        val prefs = ConoscopicVisualPreferences(colorScheme = ConoscopicColorScheme.SPECTRUM, includeMelody = false)
        val cache = ConoscopicTargetCache(ConoscopicLayerTarget.CHORD_ONLY)

        val fMaj = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 1.5, 0, false, false, 0.5f, prefs)
        val fMin = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 5.5, 0, false, false, 0.5f, prefs)
        val fEb = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 9.5, 0, false, false, 0.5f, prefs)

        assertEquals("major", fMaj.effectiveScale)
        assertEquals("minor", fMin.effectiveScale)
        assertEquals("major", fEb.effectiveScale)
        assertEquals(1f, fMaj.opticSign, 1e-4f)
        assertEquals(-1f, fMin.opticSign, 1e-4f)
        assertEquals(1f, fEb.opticSign, 1e-4f)

        // Key modulation rotates whole view 15 deg per fifth (C -> C minor = 0 deg; C -> Eb (-3 fifths) = -45 deg)
        assertEquals(0f, Math.toDegrees(fMaj.opticalState.viewRotationRad.toDouble()).toFloat(), 0.1f)
        assertEquals(0f, Math.toDegrees(fMin.opticalState.viewRotationRad.toDouble()).toFloat(), 0.1f)
        assertEquals(-45f, Math.toDegrees(fEb.opticalState.viewRotationRad.toDouble()).toFloat(), 0.1f)

        val sMaj = cache.targetStateAtBeat(data, 1.5, 0, false, false, 0.5f, prefs, isPlaying = true)
        val sMin = cache.targetStateAtBeat(data, 5.5, 0, false, false, 0.5f, prefs, isPlaying = true)
        val sEb = cache.targetStateAtBeat(data, 9.5, 0, false, false, 0.5f, prefs, isPlaying = true)
        assertEquals(1f, sMaj.opticSign, 1e-4f)
        assertEquals(-1f, sMin.opticSign, 1e-4f)
        assertEquals(1f, sEb.opticSign, 1e-4f)
        assertEquals(-45f, Math.toDegrees(sEb.viewRotationRad.toDouble()).toFloat(), 0.1f)
    }

    @Test
    fun ii7V7Imaj7UnwindsClockHandV42KeepsBothEyesInApertureAndMelodyDoublesRingsPerOctave() {
        val chords = listOf(
            chordJson(root = 2, beat = 1.0, type = 7),                // ii7 (+2 fifths = 75 deg, 2V=30, -)
            chordJson(root = 5, beat = 5.0, type = 7, inversion = 3), // V4/2 (+1 fifth = 60 deg, 2V=48, +, tilt=19)
            chordJson(root = 1, beat = 9.0, type = 7)                 // Imaj7 (0 fifths = 45 deg, 2V=16, +)
        )
        val melody = listOf(
            MelodyNote(sd = "1", beat = 1.0, duration = 2.0, octave = 0, isRest = false), // C4
            MelodyNote(sd = "7", beat = 3.0, duration = 2.0, octave = 0, isRest = false), // B4
            MelodyNote(sd = "1", beat = 5.0, duration = 2.0, octave = 1, isRest = false)  // C5
        )
        val data = ConoscopicHarmonicMapper.buildSectionData(sectionInKey("C", "major", chords), melody)
        val prefs = ConoscopicVisualPreferences(includeMelody = false)

        val fIi7 = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 1.5, 0, false, false, 0.5f, prefs)
        val fV42 = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 5.5, 0, false, false, 0.5f, prefs)
        val fImaj7 = ConoscopicHarmonicMapper.targetChordFrameAtBeat(data, 9.5, 0, false, false, 0.5f, prefs)

        // Clock-hand unwinding: ii7 (75 deg, 2V=30, -) -> V7 (60 deg, 2V=49, +) -> Imaj7 (45 deg, 2V=0, +)
        assertEquals(75f, fIi7.stageAngleDeg, 0.1f)
        assertEquals(60f, fV42.stageAngleDeg, 0.1f)
        assertEquals(45f, fImaj7.stageAngleDeg, 0.1f)
        assertEquals(30f, fIi7.opticAxialAngle2VDeg, 0.5f)
        assertTrue(fV42.opticAxialAngle2VDeg in 45f..50f)
        assertEquals(0f, fImaj7.opticAxialAngle2VDeg, 0.1f)
        assertEquals(-1f, fIi7.opticSign, 1e-4f)
        assertEquals(1f, fV42.opticSign, 1e-4f)
        assertEquals(1f, fImaj7.opticSign, 1e-4f)
        assertEquals(4f / 3f, fImaj7.opticalState.thicknessScale, 0.02f)

        // Even 3rd-inversion V4/2 (2V = 48 deg, tilt = 19 deg perpendicular to eye line) keeps BOTH eyes inside unit pupil!
        val vRad = fV42.opticalState.opticHalfAngleRad
        val tiltRad = fV42.opticalState.cutTiltRad
        val sinV = kotlin.math.sin(vRad.toDouble())
        val cosV = kotlin.math.cos(vRad.toDouble())
        val sinT = kotlin.math.sin(tiltRad.toDouble())
        val cosT = kotlin.math.cos(tiltRad.toDouble())
        // OA in crystal space is (+-sinV, 0, cosV); after perpendicular tilt (around X) laboratory z-component is cosV * cosT
        val sinThetaLab = kotlin.math.sqrt((1.0 - (cosV * cosT) * (cosV * cosT)).coerceAtLeast(0.0))
        val pupilRadius = (sinThetaLab * CONOSCOPIC_MEAN_REFRACTIVE_INDEX / CONOSCOPIC_NUMERICAL_APERTURE).toFloat()
        assertTrue("Both V4/2 eyes must remain inside aperture (r < 0.96), got r=$pupilRadius", pupilRadius < 0.96f)

        // Melody ring count increases monotonically from B4 (7̂) up to C5 (1̂) and doubles per octave (C5 == 2 * C4)
        val melPrefs = ConoscopicVisualPreferences(splitChordAndMelody = true)
        val mC4 = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(data, 1.5, 0, false, melPrefs).opticalState.lines.single()
        val mB4 = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(data, 3.5, 0, false, melPrefs).opticalState.lines.single()
        val mC5 = ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(data, 5.5, 0, false, melPrefs).opticalState.lines.single()
        assertTrue("Rising from B4 (7̂) to C5 (1̂) must increase ring frequency instead of halving", mC5.ringFrequencyTHz > mB4.ringFrequencyTHz)
        assertEquals("One octave up (C4 -> C5) must double ring frequency", mC4.ringFrequencyTHz * 2f, mC5.ringFrequencyTHz, 0.5f)
        assertEquals("Color stays octave-folded for pitch class identity", mC4.opticalFrequencyTHz, mC5.opticalFrequencyTHz, 0.05f)
    }

    @Test
    fun sampledDatabaseSongsProduceFiniteConoscopicStatesWithoutErrors() {
        val candidates = listOf(
            File("../acquiring_data/catalog/harvested_songs.db"),
            File("../../acquiring_data/catalog/harvested_songs.db"),
            File("acquiring_data/catalog/harvested_songs.db")
        )
        val dbFile = candidates.firstOrNull { it.isFile }
        assumeTrue("harvested_songs.db not present locally", dbFile != null)

        val blobs = mutableListOf<Pair<String, ByteArray>>()
        SQLiteDatabase.openDatabase(dbFile!!.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT slug, data_blob FROM harvested_songs WHERE rowid % 500 = 0 LIMIT 40",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    blobs += cursor.getString(0) to cursor.getBlob(1)
                }
            }
        }
        assertTrue("Expected sampled catalog songs", blobs.isNotEmpty())

        val prefs = ConoscopicVisualPreferences()
        val scratchRay = FloatArray(3)
        var checkedChords = 0

        for ((slug, blob) in blobs) {
            val sections = json.decodeFromString<Map<String, ExtractedSection>>(DataUtils.decompress(blob))
            for (section in sections.values) {
                val facts = sectionPlaybackFacts(section)
                val data = ConoscopicHarmonicMapper.buildSectionData(section, facts.melody)
                for (chord in data.chords.take(8)) {
                    val frame = ConoscopicHarmonicMapper.targetFrameAtBeat(
                        sectionData = data,
                        beat = chord.startBeat + 0.05,
                        globalTranspose = 0,
                        isSimpleMode = false,
                        useRelativeIonianContext = false,
                        melodyChordBalance = 0.5f,
                        preferences = prefs
                    )
                    val s = frame.opticalState
                    assertNotNull("Expected active chord for $slug", frame.activeChord)
                    assertTrue(s.stageAngleRad.isFinite() && s.opticHalfAngleRad.isFinite())
                    assertTrue(s.birefringence.isFinite() && s.birefringence > 0f)
                    assertTrue(s.cutTiltRad.isFinite() && s.cutAzimuthRad.isFinite())
                    val argb = ConoscopicOptics.evaluatePixelArgb(0.3f, 0.25f, s, true, scratchRay)
                    assertTrue("Pixel inside unit circle must be opaque for $slug", (argb ushr 24) > 200)
                    checkedChords++
                }
            }
        }
        assertTrue("Expected to validate real catalog chords", checkedChords > 50)
    }

    @Test
    fun zeroAllocationCacheAndSmootherMatchImmutableApisAndHintLookupAcrossScrubsAndRests() {
        val metadata = buildJsonObject {
            put("keys", buildJsonArray {
                add(buildJsonObject { put("beat", 1); put("tonic", "C"); put("scale", "major") })
                add(buildJsonObject { put("beat", 9); put("tonic", "A"); put("scale", "minor") })
            })
            put("tempos", buildJsonArray { add(buildJsonObject { put("beat", 1); put("bpm", 120) }) })
            put("meters", buildJsonArray { add(buildJsonObject { put("beat", 1); put("numBeats", 4); put("beatUnit", 1) }) })
            put("endBeat", 17)
        }
        val section = ExtractedSection(
            sectionName = "Sweep",
            chords = listOf(
                chordJson(root = 1, beat = 1.0, duration = 4.0, type = 5),
                chordJson(root = 5, beat = 5.0, duration = 3.0, type = 7), // rest at [8, 9)
                chordJson(root = 1, beat = 9.0, duration = 4.0, type = 5),
                chordJson(root = 4, beat = 13.0, duration = 4.0, type = 7)
            ),
            notes = buildJsonArray {
                add(buildJsonObject { put("sd", "1"); put("octave", 0); put("beat", 1.0); put("duration", 1.5); put("isRest", false) })
                add(buildJsonObject { put("sd", "5"); put("octave", 0); put("beat", 3.0); put("duration", 2.5); put("isRest", false) })
                add(buildJsonObject { put("sd", "7"); put("octave", 0); put("beat", 9.0); put("duration", 2.0); put("isRest", false) })
                add(buildJsonObject { put("sd", "3"); put("octave", 1); put("beat", 13.5); put("duration", 2.0); put("isRest", false) })
            },
            metadata = metadata
        )
        val facts = sectionPlaybackFacts(section)
        val data = ConoscopicHarmonicMapper.buildSectionData(section, facts.melody)
        val prefs = ConoscopicVisualPreferences()

        // Forward sweep, backward scrub, rest jump, forward sweep
        val beatSequence = listOf(
            1.0, 1.25, 2.0, 2.8, 3.1, 4.9, 5.0, 6.5, 8.2, 8.9,
            9.0, 10.5, 12.1, 13.0, 14.0, 16.5,
            11.0, 8.5, 5.2, 1.5, 13.7, 9.2
        )

        // Verify O(1) hint-cached index lookup matches binary search on every beat
        var chordHint = -1
        var melHint = -1
        for (beat in beatSequence) {
            chordHint = data.chordIndexAtBeat(beat, chordHint)
            melHint = data.melodyIndexAtBeat(beat, melHint)
            val expectedChord = data.chordAtBeat(beat)
            val expectedMel = data.melodyAtBeat(beat)
            assertEquals("Chord hint mismatch at beat $beat", expectedChord, chordHint.takeIf { it >= 0 }?.let { data.chords[it] })
            assertEquals("Melody hint mismatch at beat $beat", expectedMel, melHint.takeIf { it >= 0 }?.let { data.melodyNotes[it] })
        }

        // Verify zero-allocation fillTargetStateAtBeat + stepInto matches immutable targetStateAtBeat + step
        for (targetLayer in ConoscopicLayerTarget.entries) {
            val immCache = ConoscopicTargetCache(targetLayer)
            val mutCache = ConoscopicTargetCache(targetLayer)
            val immSmoother = ConoscopicStateSmoother()
            val mutSmoother = ConoscopicStateSmoother()
            val targetBuf = ConoscopicMutableOpticalState()
            val outBuf = ConoscopicMutableOpticalState()
            var nowNanos = 1_000_000_000L

            for (beat in beatSequence) {
                nowNanos += 16_666_667L
                val immTarget = immCache.targetStateAtBeat(
                    sectionData = data,
                    beat = beat,
                    globalTranspose = 0,
                    isSimpleMode = false,
                    useRelativeIonianContext = false,
                    melodyChordBalance = 0.5f,
                    preferences = prefs,
                    isPlaying = true
                )
                val mutTargetRef = mutCache.fillTargetStateAtBeat(
                    sectionData = data,
                    beat = beat,
                    globalTranspose = 0,
                    isSimpleMode = false,
                    useRelativeIonianContext = false,
                    melodyChordBalance = 0.5f,
                    preferences = prefs,
                    isPlaying = true,
                    out = targetBuf
                )
                assertTrue("Expected fillTargetStateAtBeat to reuse caller buffer", mutTargetRef === targetBuf)

                val immSmoothed = immSmoother.step(immTarget, nowNanos, bpm = 120.0)
                val mutSmoothedRef = mutSmoother.stepInto(targetBuf, nowNanos, bpm = 120.0, out = outBuf)
                assertTrue("Expected stepInto to reuse caller buffer", mutSmoothedRef === outBuf)

                assertEquals(immSmoothed.stageAngleRad, outBuf.stageAngleRad, 1e-6f)
                assertEquals(immSmoothed.opticHalfAngleRad, outBuf.opticHalfAngleRad, 1e-6f)
                assertEquals(immSmoothed.birefringence, outBuf.birefringence, 1e-6f)
                assertEquals(immSmoothed.opticSign, outBuf.opticSign, 1e-6f)
                assertEquals(immSmoothed.cutTiltRad, outBuf.cutTiltRad, 1e-6f)
                assertEquals(immSmoothed.cutAzimuthRad, outBuf.cutAzimuthRad, 1e-6f)
                assertEquals(immSmoothed.opticalActivityRad, outBuf.opticalActivityRad, 1e-6f)
                assertEquals(immSmoothed.thicknessScale, outBuf.thicknessScale, 1e-6f)
                assertEquals(immSmoothed.bandSharpness, outBuf.bandSharpness, 1e-6f)
                assertEquals(immSmoothed.overallIntensity, outBuf.overallIntensity, 1e-6f)
                assertEquals(immSmoothed.lines, outBuf.lines)
            }
        }
    }
}
