package com.acquiring.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class ConoscopicPlaybackUiTest {
    @get:Rule val compose = createComposeRule()

    private class FakeExclusivePitchSource : ExclusivePitchSource {
        override val ownsMicrophone: StateFlow<Boolean> = MutableStateFlow(false)
        override val pitchFlow: StateFlow<MicrophonePitchTracker.PitchResult> =
            MutableStateFlow(MicrophonePitchTracker.PitchResult.NoSignal)

        override fun claim(trackingMode: PitchTrackingMode) = Unit
        override fun start(targetMidi: Int) = Unit
        override fun stop() = Unit
        override fun release() = Unit
    }

    private fun sampleSongAndSections(): Pair<Song, Map<String, ExtractedSection>> {
        val song = Song(
            slug = "test__conoscopic-song",
            artist = "Test Artist",
            title = "Crystal Cadence",
            url = "https://example.com/song",
            status = "enriched"
        )
        val section = ExtractedSection(
            songId = JsonPrimitive("sec-1"),
            sectionName = "Chorus",
            chords = listOf(
                buildJsonObject {
                    put("root", 1); put("beat", 1); put("duration", 4); put("type", 5)
                    put("inversion", 0); put("applied", 0); put("borrowed", ""); put("isRest", false)
                },
                buildJsonObject {
                    put("root", 5); put("beat", 5); put("duration", 4); put("type", 7)
                    put("inversion", 1); put("applied", 0); put("borrowed", ""); put("isRest", false)
                }
            ),
            notes = buildJsonArray {
                add(buildJsonObject {
                    put("sd", "5"); put("octave", 0); put("beat", 1); put("duration", 2); put("isRest", false)
                })
            },
            metadata = buildJsonObject {
                put("keys", buildJsonArray {
                    add(buildJsonObject { put("beat", 1); put("tonic", "C"); put("scale", "major") })
                })
                put("tempos", buildJsonArray {
                    add(buildJsonObject { put("beat", 1); put("bpm", 120) })
                })
                put("meters", buildJsonArray {
                    add(buildJsonObject { put("beat", 1); put("numBeats", 4); put("beatUnit", 1) })
                })
                put("endBeat", 9)
            }
        )
        return song to mapOf("sec-1" to section)
    }

    @Test
    fun headerToggleSwitchesBetweenStandardAndConoscopicWithoutDroppingControls() {
        val (song, sections) = sampleSongAndSections()
        val fakePitch = FakeExclusivePitchSource()

        compose.setContent {
            MaterialTheme {
                PlaybackDestination(
                    song = song,
                    sections = sections,
                    selectedSectionId = "sec-1",
                    onSectionChange = {},
                    currentWaveform = AudioEngine.Waveform.ELECTRIC_PIANO,
                    onWaveformChange = {},
                    globalTranspose = 0,
                    playbackTempoPercent = 100f,
                    onPlaybackTempoPercentChange = {},
                    playbackArpeggioOptionIndex = DEFAULT_PLAYBACK_ARPEGGIO_OPTION_INDEX,
                    onPlaybackArpeggioOptionIndexChange = {},
                    rootDegreeCue = PlaybackRootDegreeCue.OFF,
                    onRootDegreeCueChange = {},
                    onTransposeChange = {},
                    onArtistClick = {},
                    onShowSongInfo = {},
                    onSingingTargetsRequested = {},
                    octaveOffset = 0,
                    persistentPitchSource = fakePitch,
                    isFavorite = false,
                    onToggleFavorite = {},
                    onBack = {}
                )
            }
        }

        // Starts on Standard Playback with all SR-14 controls present
        compose.onNodeWithTag(PLAYBACK_TEMPO_DIAL_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_MODE_SWITCH_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_PAGE_TEST_TAG).assertDoesNotExist()

        // Switch to Conoscopic Visualizer page
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).performClick()
        compose.onNodeWithTag(CONOSCOPIC_PAGE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_HUD_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_ROOT_SCRUB_BAR_TEST_TAG).assertIsDisplayed()

        // Shared header & transport controls stay live
        compose.onNodeWithTag("PlaybackKeySignature").assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_MODE_SWITCH_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_LOCK_IN_MAJOR_TEST_TAG).assertIsDisplayed()

        // Cycle optical controls
        compose.onNodeWithTag(CONOSCOPIC_FREQ_MODE_TEST_TAG).performClick()
        compose.onNodeWithText("ν: Register").assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performClick()
        compose.onNodeWithText("Plate: λ").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performClick()
        compose.onNodeWithText("Plate: λ/4").assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_POLARS_TEST_TAG).performClick()
        compose.onNodeWithText("Polars: 0°").assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_MELODY_TOGGLE_TEST_TAG).performClick()
        compose.onNodeWithText("Melody: Off").assertIsDisplayed()

        // Tap aperture to hide and restore HUD
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).performClick()
        compose.onNodeWithTag(CONOSCOPIC_HUD_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).performClick()
        compose.onNodeWithTag(CONOSCOPIC_HUD_TEST_TAG).assertIsDisplayed()

        // Return to Standard Playback
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).performClick()
        compose.onNodeWithTag(CONOSCOPIC_PAGE_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(PLAYBACK_TEMPO_DIAL_TEST_TAG).assertIsDisplayed()
    }

    @Test
    fun headerToggleCallbackReportsStateChanges() {
        var conoscopic by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                PlaybackScreenHeader(
                    titleText = "Song by Artist",
                    onBack = {},
                    onTitleClick = {},
                    useRelativeIonianContext = false,
                    onLockInMajorChange = {},
                    keyDisplay = null,
                    onPlayHomeNote = {},
                    onPlayHomeChord = {},
                    isMonitoring = false,
                    onToggleMonitoring = {},
                    onShowHelp = {},
                    isConoscopicPage = conoscopic,
                    onToggleConoscopicPage = { conoscopic = !conoscopic }
                )
            }
        }
        assertFalse(conoscopic)
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).performClick()
        assertTrue(conoscopic)
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).performClick()
        assertFalse(conoscopic)
    }

    @Test
    fun softwareRendererDrawsNonEmptyCircularAperture() {
        val renderer = ConoscopicSoftwareRenderer(gridSize = 64)
        val bitmap = android.graphics.Bitmap.createBitmap(
            64,
            64,
            android.graphics.Bitmap.Config.ARGB_8888
        )
        val canvas = android.graphics.Canvas(bitmap)
        val state = ConoscopicOpticalState(
            stageAngleRad = 0.7f,
            opticHalfAngleRad = 0.25f,
            birefringence = 0.045f,
            opticSign = 1f,
            lines = listOf(
                ConoscopicOptics.makeSpectralLine(60, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED),
                ConoscopicOptics.makeSpectralLine(67, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED)
            )
        )
        val pixels = renderer.renderPixels(state, showCrosshairs = true)
        renderer.render(canvas, 64f, 64f, state, showCrosshairs = true)

        // Corner outside unit circle remains transparent; interior pixel is lit
        assertEquals(0, pixels[0] ushr 24)
        val litPixel = pixels[20 * 64 + 44]
        assertTrue("Expected opaque interior pixel", (litPixel ushr 24) > 200)
        val rgbSum = ((litPixel shr 16) and 0xFF) + ((litPixel shr 8) and 0xFF) + (litPixel and 0xFF)
        assertTrue("Expected non-black interference color", rgbSum > 20)
    }
}
