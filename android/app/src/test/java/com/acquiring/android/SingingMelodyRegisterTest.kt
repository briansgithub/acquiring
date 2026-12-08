package com.acquiring.android

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SingingMelodyRegisterTest {
    @Test
    fun timelinePlaysExactWrittenMelodyNotesEvenAboveB4AndBelowC2() {
        // Maple Leaf Rag Intro opening (Ab4 -> Eb5 -> Ab4 -> C5 -> Eb5 -> G4 -> Eb5)
        // plus the 5-octave ascending Abm arpeggio (Ab1 -> Ab6).
        val section = ExtractedSection(
            songId = kotlinx.serialization.json.JsonPrimitive("nvgy-kVrgkA"),
            sectionName = "Intro",
            chords = listOf(
                buildJsonObject { put("root", 1); put("beat", 1.0); put("duration", 32.0); put("type", 5) }
            ),
            metadata = buildJsonObject {
                put("keys", buildJsonArray {
                    add(buildJsonObject { put("beat", 1.0); put("tonic", "Ab"); put("scale", "major") })
                })
            }
        )
        val melody = listOf(
            MelodyNote(sd = "1", beat = 1.5, duration = 0.5, octave = 0),   // Ab4 (68)
            MelodyNote(sd = "5", beat = 2.0, duration = 0.5, octave = 0),   // Eb5 (75)
            MelodyNote(sd = "1", beat = 2.5, duration = 0.5, octave = 0),   // Ab4 (68)
            MelodyNote(sd = "3", beat = 3.0, duration = 0.5, octave = 0),   // C5 (72)
            MelodyNote(sd = "5", beat = 3.5, duration = 1.0, octave = 0),   // Eb5 (75)
            MelodyNote(sd = "7", beat = 4.5, duration = 0.5, octave = -1),  // G4 (67)
            MelodyNote(sd = "1", beat = 25.0, duration = 0.5, octave = -3), // Ab1 (32)
            MelodyNote(sd = "b3", beat = 32.0, duration = 0.5, octave = 1), // Cb6 / B5 (83)
            MelodyNote(sd = "1", beat = 32.5, duration = 0.5, octave = 2)   // Ab6 (92)
        )

        val timeline = buildPlaybackTimeline(section, melody, endBeat = 34.0)
        val melodyEvents = timeline.events.filter { it.layer == PlaybackAudioLayer.MELODY }

        assertEquals(
            listOf(68, 75, 68, 72, 75, 67, 32, 83, 92),
            melodyEvents.map { it.fullMidiNotes.single() }
        )

        // Read-aloud voice cue stays strictly inside the pre-baked C3..B4 bank (no runtime pitch shift).
        assertTrue(melodyEvents.all { event ->
            val cue = event.melodyCueMidi
            cue != null && cue in SPOKEN_ROOT_DEGREE_PITCHES
        })

        // Melody interval interpretation preserves the written ascending P5 on beat 2.0 (Ab4 -> Eb5).
        val firstInterval = resolveMelodyIntervalState(melody, currentBeat = 2.0, section::getKeyAtBeat)
        assertNotNull(firstInterval)
        assertEquals(IntervalDirection.ASCENDING, firstInterval!!.interval.direction)
        assertEquals(7, firstInterval.interval.directedSemitones)
        assertEquals("P", firstInterval.interval.quality)
        assertEquals(5, firstInterval.interval.number)
    }

    @Test
    fun spokenRegisterUsesWholeSectionOctaveShiftInsideSweetSpot() {
        // C4, E4, D4 (60, 64, 62) already sits squarely inside C3..B4 (and E3..E4 sweet spot).
        assertEquals(listOf<Int?>(60, 64, 62), spokenMelodyRegister(listOf(60, 64, 62)))
        // High line C5, E5, D5 (72, 76, 74) shifts cleanly down one octave to C4, E4, D4.
        assertEquals(listOf<Int?>(60, 64, 62), spokenMelodyRegister(listOf(72, 76, 74)))
        // Low line C2, E2, D2 (36, 40, 38) shifts cleanly up two octaves to C4, E4, D4.
        assertEquals(listOf<Int?>(60, 64, 62), spokenMelodyRegister(listOf(36, 40, 38)))
    }

    @Test
    fun spokenRegisterDoesNotPlungeFourteenSemitonesOnWholeStepDescentAboveB3() {
        // Previously E5(76) -> D5(74) plunged -14 semitones from E4(64) to D3(50).
        val spoken = spokenMelodyRegister(listOf(69, 71, 76, 74, 72))
        assertEquals(listOf<Int?>(57, 59, 64, 62, 60), spoken)
        assertTrue(spoken.filterNotNull().all { it in SPOKEN_ROOT_DEGREE_PITCHES })
    }

    @Test
    fun spokenRegisterKeepsDirectionAcrossRestsAndRepeatedPitches() {
        assertEquals(listOf<Int?>(60, null, 64), spokenMelodyRegister(listOf(60, null, 64)))
        assertEquals(listOf<Int?>(60, 60), spokenMelodyRegister(listOf(60, 60)))
        assertEquals(listOf<Int?>(55, 62), spokenMelodyRegister(listOf(67, 74)))
    }

    @Test
    fun spokenRegisterHandlesWideFiveOctaveSpanInsidePrebakedBankWithoutPlunges() {
        // Wide line spanning >2 octaves (Ab1 -> Ab4 -> Eb5 -> Ab6) stays strictly in 48..71.
        val wide = listOf<Int?>(32, 44, 56, 68, 75, 68, 80, 92)
        val spoken = spokenMelodyRegister(wide)
        assertTrue(spoken.filterNotNull().all { it in SPOKEN_ROOT_DEGREE_PITCHES })
        // Opening Ab4 -> Eb5 -> Ab4 segment preserves exact +7 / -7 contour (56 -> 63 -> 56).
        assertEquals(7, spoken[4]!! - spoken[3]!!)
        assertEquals(-7, spoken[5]!! - spoken[4]!!)
    }

    @Test
    fun chordSpokenOctaveShiftKeepsProgressionInsidePrebakedBank() {
        // C3, G3, A3, F3 (48, 55, 57, 53) stays at shift 0 (inside 48..71).
        assertEquals(0, chooseChordSpokenOctaveShift(listOf(48, 55, 57, 53)))
        // High transposed roots (65, 72, 74, 70) shift cleanly down -12 as a unit.
        assertEquals(-12, chooseChordSpokenOctaveShift(listOf(65, 72, 74, 70)))
    }

    @Test
    fun cardTextUsesTheShortFunctionWords() {
        val passing = describeMelodyFunction(
            MelodyFunctionInput(
                currentPitch = SpelledPitch.parse("D", 4),
                scaleDegreeLabel = "2\u0302",
                key = KeyInfo("C", "major"),
                chordTones = listOf(
                    MelodyFunctionChordTone(0, "1\u0302"),
                    MelodyFunctionChordTone(4, "3\u0302"),
                    MelodyFunctionChordTone(7, "5\u0302")
                ),
                previousPitch = SpelledPitch.parse("C", 4),
                nextPitch = SpelledPitch.parse("E", 4),
                previousIsCurrentChordTone = true,
                nextIsCurrentChordTone = true
            )
        )

        assertEquals("Passing", melodyFunctionCardText(passing))
        assertEquals(
            "Rest",
            melodyFunctionCardText(describeMelodyFunction(MelodyFunctionInput(
                currentPitch = null,
                scaleDegreeLabel = "",
                key = KeyInfo("C", "major"),
                chordTones = emptyList()
            )))
        )
    }
}
