package com.acquiring.android

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SpokenModePitchTest {
    @Test
    fun modeClipSelectsPrepitchedTakeForTheRequestedTonic() {
        val bank = List(SPOKEN_KEY_PITCH_COUNT) { index -> ShortArray(2_400) { (index + 1).toShort() } }
        val clips = SpokenRootDegreeClips(modes = mapOf("dorian" to bank))

        assertSame(bank[0], clips.modeClip("dorian", 60)) // C4 -> C3 (index 0)
        assertSame(bank[2], clips.modeClip("dorian", 62)) // D4 -> D3 (index 2)
        assertSame(bank[11], clips.modeClip("dorian", 47)) // B2 -> B3 (index 11)
        assertSame(bank[7], clips.modeClip("dorian", 31)) // G1 -> G3 (index 7)
    }

    @Test
    fun spokenKeyStaysOnTheTonicPitchClassInsideOctaveThree() {
        assertEquals(48, spokenKeyTonicMidi(60))
        assertEquals(50, spokenKeyTonicMidi(62))
        assertEquals(48, spokenKeyTonicMidi(36))
        assertEquals(59, spokenKeyTonicMidi(47))
        assertEquals(48, spokenKeyTonicMidi(84))
        assertEquals(59, spokenKeyTonicMidi(71 + 24))
        assertEquals(55, spokenKeyTonicMidi(31))
        assertEquals(Math.floorMod(67, 12), Math.floorMod(spokenKeyTonicMidi(31), 12))
    }

    @Test
    fun modeNameIsScheduledAtTheEndOfTheChordBeforeTheChange() {
        val major = chord(1, 1.0, 5.0, "major")
        val dorian = chord(2, 5.0, 9.0, "dorian")
        val chords = listOf(major, dorian)
        assertEquals(
            dorian.id,
            followingModeChord(chords, major, loops = false, PlaybackRootDegreeCue.SPOKEN_NUMBER, majorLocked = false)?.id
        )
        assertEquals(
            null,
            followingModeChord(chords, dorian, loops = false, PlaybackRootDegreeCue.SPOKEN_NUMBER, majorLocked = false)
        )
        assertEquals(
            null,
            followingModeChord(chords, major, loops = false, PlaybackRootDegreeCue.SPOKEN_NUMBER, majorLocked = true)
        )
        val window = modeAnnouncementWindow(
            hostStart = 1.0,
            hostEnd = 5.0,
            nextStart = 5.0,
            sampleCount = SPOKEN_ROOT_DEGREE_SAMPLE_RATE,
            samplesPerBeat = SPOKEN_ROOT_DEGREE_SAMPLE_RATE.toDouble()
        )
        assertEquals(4.0, window?.first)
        assertEquals(5.0, window?.second)
    }

    @Test
    fun timelineStoresTheNewKeyTonicForTheModeAnnouncement() {
        val section = Json.decodeFromString<ExtractedSection>(
            """
            {
              "chords":[{"beat":1,"root":1,"duration":1},{"beat":2,"root":1,"duration":1}],
              "metadata":{"keys":[
                {"beat":1,"tonic":"C","scale":"major"},
                {"beat":2,"tonic":"D","scale":"dorian"}
              ]}
            }
            """.trimIndent()
        )
        val events = buildPlaybackTimeline(section, emptyList(), 3.0).events
        assertEquals(listOf(60, 62), events.map { it.keyTonicMidi })
    }

    private fun chord(id: Long, start: Double, end: Double, scale: String) = PlaybackTimelineEvent(
        id = id,
        startBeat = start,
        endBeat = end,
        layer = PlaybackAudioLayer.CHORD,
        fullMidiNotes = intArrayOf(60),
        keyScale = scale
    )
}
