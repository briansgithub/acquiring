package com.acquiring.android

import android.database.sqlite.SQLiteDatabase
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class DatabaseMelodyPlaybackTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun locateHarvestedSongsDb(): File? {
        val candidates = listOf(
            File("../acquiring_data/catalog/harvested_songs.db"),
            File("../../acquiring_data/catalog/harvested_songs.db"),
            File("acquiring_data/catalog/harvested_songs.db")
        )
        return candidates.firstOrNull { it.isFile }
    }

    @Test
    fun mapleLeafRagIntroNotesAndChordsAreReadAndPlayedExactlyFromDatabase() {
        val dbFile = locateHarvestedSongsDb()
        assumeTrue("harvested_songs.db not present locally", dbFile != null)

        val blob = SQLiteDatabase.openDatabase(
            dbFile!!.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        ).use { db ->
            db.rawQuery(
                "SELECT data_blob FROM harvested_songs WHERE slug = ?",
                arrayOf("scott-joplin__maple-leaf-rag")
            ).use { cursor ->
                assertTrue("Maple Leaf Rag must exist in harvested_songs.db", cursor.moveToFirst())
                cursor.getBlob(0)
            }
        }

        val sections = json.decodeFromString<Map<String, ExtractedSection>>(DataUtils.decompress(blob))
        val intro = sections["nvgy-kVrgkA"] ?: sections.values.firstOrNull { it.sectionName == "Intro" }
        assertNotNull("Intro section must exist", intro)

        val facts = sectionPlaybackFacts(intro!!)
        val melodyEvents = facts.timeline.events.filter { it.layer == PlaybackAudioLayer.MELODY }
        assertEquals(94, facts.melody.size)
        assertEquals(94, melodyEvents.size)

        // Opening riff: Ab4(68) -> Eb5(75) -> Ab4(68) -> C5(72) -> Eb5(75) -> G4(67) -> Eb5(75) -> G4(67) -> Bb4(70) -> Eb5(75)
        assertEquals(
            listOf(68, 75, 68, 72, 75, 67, 75, 67, 70, 75),
            melodyEvents.take(10).map { it.fullMidiNotes.single() }
        )

        // Every note's played MIDI matches MusicTheory.getMidiNote and resolveScaleDegreePitch.
        facts.melody.zip(melodyEvents).forEach { (note, event) ->
            val key = intro.getKeyAtBeat(note.beat)
            val expectedMidi = MusicTheory.getMidiNote(note.sd, note.octave, key)
            val resolved = MusicTheory.resolveScaleDegreePitch(note.sd, note.octave, key)
            assertEquals("Mismatch at beat ${note.beat} sd=${note.sd} oct=${note.octave}", expectedMidi, event.fullMidiNotes.single())
            assertNotNull("resolveScaleDegreePitch failed at beat ${note.beat} sd=${note.sd}", resolved)
            assertEquals(expectedMidi, resolved!!.toAudioNoteNumber())
        }

        // First melodic interval must be Ascending P5 (+7), not flipped to Descending P4 (-5).
        val openingInterval = resolveMelodyIntervalState(facts.melody, currentBeat = 2.0, intro::getKeyAtBeat)
        assertNotNull(openingInterval)
        assertEquals(IntervalDirection.ASCENDING, openingInterval!!.interval.direction)
        assertEquals(7, openingInterval.interval.directedSemitones)
        assertEquals("P", openingInterval.interval.quality)
        assertEquals(5, openingInterval.interval.number)

        // Ascending Abm arpeggio notes (beats 25..32.5) must rise across octaves without clamping.
        val arpeggioMidis = melodyEvents
            .filter { it.startBeat in 25.0..32.5 }
            .map { it.fullMidiNotes.single() }
        assertEquals(32, arpeggioMidis.first())
        assertEquals(92, arpeggioMidis.last())
    }

    @Test
    fun sampledDatabaseSongsPreserveExactWrittenMelodyPitchesAndDirections() {
        val dbFile = locateHarvestedSongsDb()
        assumeTrue("harvested_songs.db not present locally", dbFile != null)

        var checkedSections = 0
        var checkedNotes = 0

        SQLiteDatabase.openDatabase(
            dbFile!!.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        ).use { db ->
            // Deterministic stride across the whole catalog (~500 songs) so every key/register is exercised.
            db.rawQuery(
                "SELECT slug, data_blob FROM harvested_songs WHERE rowid % 67 = 0 LIMIT 500",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val slug = cursor.getString(0)
                    val blob = cursor.getBlob(1) ?: continue
                    val sections = runCatching {
                        json.decodeFromString<Map<String, ExtractedSection>>(DataUtils.decompress(blob))
                    }.getOrNull() ?: continue

                    for ((sectionId, section) in sections) {
                        val facts = sectionPlaybackFacts(section)
                        val playable = facts.melody.filter { note ->
                            !note.isRest && note.duration > 0.0 && (note.beat + note.duration) > 1.0 &&
                                MusicTheory.getMidiNote(note.sd, note.octave, section.getKeyAtBeat(note.beat)) > 0
                        }
                        if (playable.isEmpty()) continue
                        checkedSections++

                        val melodyEvents = facts.timeline.events.filter { it.layer == PlaybackAudioLayer.MELODY }
                        val expectedByBeatAndMidi = playable.map { note ->
                            val start = note.beat.coerceAtLeast(1.0)
                            val key = section.getKeyAtBeat(note.beat)
                            val midi = MusicTheory.getMidiNote(note.sd, note.octave, key)
                            val spelled = MusicTheory.resolveScaleDegreePitch(note.sd, note.octave, key)
                            if (spelled != null) {
                                assertEquals(
                                    "$slug/$sectionId beat=${note.beat} sd=${note.sd} oct=${note.octave} spelling vs midi",
                                    midi,
                                    spelled.toAudioNoteNumber()
                                )
                            }
                            start to midi
                        }.sortedBy { it.first }

                        val actualByBeatAndMidi = melodyEvents.map { it.startBeat to it.fullMidiNotes.single() }
                            .sortedBy { it.first }

                        assertEquals(
                            "$slug/$sectionId melody event count",
                            expectedByBeatAndMidi.size,
                            actualByBeatAndMidi.size
                        )
                        assertEquals(
                            "$slug/$sectionId melody notes must match written MIDI without octave folding",
                            expectedByBeatAndMidi.map { it.second },
                            actualByBeatAndMidi.map { it.second }
                        )

                        // Verify spoken melody register stays strictly inside the C3..B4 pre-baked bank
                        // and has zero direction flips on every section whose span fits in 23 semitones.
                        val writtenMidis = expectedByBeatAndMidi.map { it.second }
                        val spokenMidis = spokenMelodyRegister(writtenMidis).filterNotNull()
                        assertEquals(writtenMidis.size, spokenMidis.size)
                        assertTrue(
                            "$slug/$sectionId spoken cues must stay inside $SPOKEN_ROOT_DEGREE_PITCHES",
                            spokenMidis.all { it in SPOKEN_ROOT_DEGREE_PITCHES }
                        )
                        if (chooseSectionSpokenOctaveShift(writtenMidis) != null) {
                            for (i in 1 until writtenMidis.size) {
                                assertEquals(
                                    "$slug/$sectionId spoken interval mismatch at note $i",
                                    writtenMidis[i] - writtenMidis[i - 1],
                                    spokenMidis[i] - spokenMidis[i - 1]
                                )
                            }
                        }
                        checkedNotes += playable.size
                    }
                }
            }
        }

        assertTrue("Expected to check at least 300 sections, checked $checkedSections", checkedSections >= 300)
        assertTrue("Expected to check at least 5000 notes, checked $checkedNotes", checkedNotes >= 5000)
    }
}
