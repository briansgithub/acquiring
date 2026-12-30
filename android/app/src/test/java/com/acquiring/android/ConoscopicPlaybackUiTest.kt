package com.acquiring.android

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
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

    private fun sampleSection(): ExtractedSection = ExtractedSection(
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
                put("sd", "7"); put("octave", 0); put("beat", 5); put("duration", 2); put("isRest", false)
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

    @Test
    fun headerToggleAndConoscopicPageControlsWorkTogetherWithoutDroppingHeaderChrome() {
        val section = sampleSection()
        val facts = sectionPlaybackFacts(section)
        val sectionData = ConoscopicHarmonicMapper.buildSectionData(section, facts.melody)
        var page by mutableStateOf(PlaybackUiPage.STANDARD)
        var prefs by mutableStateOf(ConoscopicVisualPreferences())
        var scrubbedBeat by mutableStateOf<Double?>(null)

        compose.setContent {
            MaterialTheme {
                val frameClock = remember { mutableStateOf(0L) }
                val trackedBeat = remember { mutableStateOf(5.5) }
                val hudFrame = remember(prefs) {
                    ConoscopicHarmonicMapper.targetFrameAtBeat(
                        sectionData = sectionData,
                        beat = 5.5,
                        globalTranspose = 0,
                        isSimpleMode = false,
                        useRelativeIonianContext = false,
                        melodyChordBalance = 0.5f,
                        preferences = prefs
                    )
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    PlaybackScreenHeader(
                        titleText = "Crystal Cadence by Test Artist",
                        onBack = {},
                        onTitleClick = {},
                        useRelativeIonianContext = false,
                        onLockInMajorChange = {},
                        keyDisplay = PlaybackKeyDisplay("C Major", ringModeColor("major"), false),
                        onPlayHomeNote = {},
                        onPlayHomeChord = {},
                        isMonitoring = false,
                        onToggleMonitoring = {},
                        onShowHelp = {},
                        isConoscopicPage = page == PlaybackUiPage.CONOSCOPIC,
                        onToggleConoscopicPage = {
                            page = if (page == PlaybackUiPage.CONOSCOPIC) {
                                PlaybackUiPage.STANDARD
                            } else {
                                PlaybackUiPage.CONOSCOPIC
                            }
                        }
                    )
                    if (page == PlaybackUiPage.CONOSCOPIC) {
                        val chordHud = remember(prefs) {
                            ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                                sectionData = sectionData,
                                beat = 5.5,
                                globalTranspose = 0,
                                isSimpleMode = false,
                                useRelativeIonianContext = false,
                                melodyChordBalance = 0.5f,
                                preferences = prefs
                            )
                        }
                        val melodyHud = remember(prefs) {
                            ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
                                sectionData = sectionData,
                                beat = 5.5,
                                globalTranspose = 0,
                                useRelativeIonianContext = false,
                                preferences = prefs
                            )
                        }
                        ConoscopicPlaybackPage(
                            frameClock = frameClock,
                            trackedBeat = trackedBeat,
                            scrubBeat = scrubbedBeat,
                            startBeat = 1.0,
                            endBeat = facts.endBeat,
                            evaluateOpticalState = { hudFrame.opticalState },
                            hudFrame = hudFrame,
                            evaluateMelodyState = { melodyHud.opticalState },
                            evaluateChordState = { chordHud.opticalState },
                            melodyHudFrame = melodyHud,
                            chordHudFrame = chordHud,
                            preferences = prefs,
                            onPreferencesChange = { prefs = it },
                            onScrub = { scrubbedBeat = it },
                            onScrubFinished = { scrubbedBeat = null },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Starts on Standard page with SR-14 header controls intact
        compose.onNodeWithTag("PlaybackKeySignature").assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_LOCK_IN_MAJOR_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_PAGE_TEST_TAG).assertDoesNotExist()

        // Switch to Conoscopic Visualizer page (defaults to Split + Consonance + Crisp + Octave + lambda/10)
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).performClick()
        assertEquals(PlaybackUiPage.CONOSCOPIC, page)
        compose.onNodeWithTag(CONOSCOPIC_PAGE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_MELODY_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CHORD_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(CONOSCOPIC_HUD_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_ROOT_SCRUB_BAR_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithText("Music: Both").assertIsDisplayed()
        compose.onNodeWithText("M&C: Separate").assertIsDisplayed()
        compose.onNodeWithText("Color: Consonance").assertIsDisplayed()

        // Press-and-hold on Color chip shows option guide + current Consonance selection description
        compose.onNodeWithTag(CONOSCOPIC_COLOR_SCHEME_TEST_TAG).performScrollTo().performTouchInput { longClick() }
        compose.onNodeWithTag(CONOSCOPIC_OPTION_HINT_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithText("Color Scheme").assertIsDisplayed()
        compose.onNodeWithText("Current: Consonance").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_OPTION_HINT_TEST_TAG).performClick()
        compose.onNodeWithTag(CONOSCOPIC_OPTION_HINT_TEST_TAG).assertDoesNotExist()

        // Shared header controls remain live
        compose.onNodeWithTag("PlaybackKeySignature").assertIsDisplayed()
        compose.onNodeWithTag(PLAYBACK_LOCK_IN_MAJOR_TEST_TAG).assertIsDisplayed()

        // Cycle optical controls (starts at Octave)
        compose.onNodeWithTag(CONOSCOPIC_FREQ_MODE_TEST_TAG).performScrollTo()
        compose.onNodeWithText("ν: Octave").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_FREQ_MODE_TEST_TAG).performClick()
        compose.onNodeWithText("ν: Register").assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performScrollTo()
        compose.onNodeWithText("Plate: λ/10").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performTouchInput { longClick() }
        compose.onNodeWithText("Compensator Plate").assertIsDisplayed()
        compose.onNodeWithText("Current: λ/10").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_OPTION_HINT_TEST_TAG).performClick()

        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performClick()
        compose.onNodeWithText("Plate: λ/4").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performClick()
        compose.onNodeWithText("Plate: λ").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performClick()
        compose.onNodeWithText("Plate: Off").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_COMPENSATOR_TEST_TAG).performClick()
        compose.onNodeWithText("Plate: λ/10").assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_POLARS_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Polars: 0°").assertIsDisplayed()

        // Toggle discrete band separation Crisp <-> Blend (defaults to Crisp)
        compose.onNodeWithTag(CONOSCOPIC_BANDS_MODE_TEST_TAG).performScrollTo()
        compose.onNodeWithText("Bands: Crisp").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_BANDS_MODE_TEST_TAG).performClick()
        compose.onNodeWithText("Bands: Blend").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_BANDS_MODE_TEST_TAG).performClick()
        compose.onNodeWithText("Bands: Crisp").assertIsDisplayed()

        // Switch color schemes via dropdown menu (Spectrum & Michel-Levy)
        compose.onNodeWithTag(CONOSCOPIC_COLOR_SCHEME_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithTag("ConoscopicColorScheme-SPECTRUM").performClick()
        compose.onNodeWithText("Color: Spectrum").assertIsDisplayed()

        // Michel-Levy automatically forces classical additive Blend mode — and long-press on disabled Bands STILL explains why!
        compose.onNodeWithTag(CONOSCOPIC_COLOR_SCHEME_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithTag("ConoscopicColorScheme-MICHEL_LEVY").performClick()
        compose.onNodeWithText("Color: Michel-Lévy").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_BANDS_MODE_TEST_TAG).performScrollTo()
        compose.onNodeWithText("Bands: Blend").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_BANDS_MODE_TEST_TAG).performTouchInput { longClick() }
        compose.onNodeWithText("Current: Blend (locked by Michel-Lévy)").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_OPTION_HINT_TEST_TAG).performClick()

        // Toggle M&C: Separate -> Combined -> Separate (independent of Music & Stage)
        compose.onNodeWithTag(CONOSCOPIC_SPLIT_TOGGLE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("M&C: Combined").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_MELODY_APERTURE_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(CONOSCOPIC_SPLIT_TOGGLE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("M&C: Separate").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_MELODY_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CHORD_APERTURE_TEST_TAG).assertIsDisplayed()

        // Cycling Music: Both -> Melody -> Chords preserves M&C: Separate independently!
        compose.onNodeWithTag(CONOSCOPIC_MELODY_TOGGLE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Music: Melody").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_SPLIT_TOGGLE_TEST_TAG).performScrollTo()
        compose.onNodeWithText("M&C: Separate").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_MELODY_APERTURE_TEST_TAG).assertDoesNotExist()

        compose.onNodeWithTag(CONOSCOPIC_MELODY_TOGGLE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Music: Chords").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_SPLIT_TOGGLE_TEST_TAG).performScrollTo()
        compose.onNodeWithText("M&C: Separate").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).assertIsDisplayed()

        // Tap aperture to hide and restore HUD
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).performClick()
        compose.onNodeWithTag(CONOSCOPIC_HUD_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).performClick()
        compose.onNodeWithTag(CONOSCOPIC_HUD_TEST_TAG).assertIsDisplayed()

        // Switch Stage: Optics -> Crystal -> Both -> Optics (still in Chords-only single entity!)
        compose.onNodeWithTag(CONOSCOPIC_STAGE_MODE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Stage: Crystal").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STAGE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_MINERAL_BADGE_TEST_TAG).assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STYLE_TEST_TAG).performScrollTo()
        compose.onNodeWithText("Look: 3D Gem").assertIsDisplayed()

        // Isolate 3D Gem internal optical guides individually (default Off = pure solid gem)
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).performScrollTo()
        compose.onNodeWithText("Guides: Off").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).performClick()
        compose.onNodeWithTag("ConoscopicCrystalGuide-INDICATRIX").performClick()
        compose.onNodeWithText("Guides: Indicatrix").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).performClick()
        compose.onNodeWithTag("ConoscopicCrystalGuide-CUT_PLATE").performClick()
        compose.onNodeWithText("Guides: 2 On").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).performClick()
        compose.onNodeWithTag("ConoscopicCrystalGuide-OPTIC_AXES").performClick()
        compose.onNodeWithText("Guides: All").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).performClick()
        compose.onNodeWithTag("ConoscopicCrystalGuide-ALL").performClick()
        compose.onNodeWithText("Guides: Off").assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STYLE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Look: Lattice").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STYLE_TEST_TAG).performClick()
        compose.onNodeWithText("Look: Specimen").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STYLE_TEST_TAG).performClick()
        compose.onNodeWithText("Look: 3D Gem").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG).assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_STAGE_MODE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Stage: Both").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STAGE_TEST_TAG).assertIsDisplayed()

        // Switching Music back to Both while Stage: Both & M&C: Separate opens the 2x2 Quad view!
        compose.onNodeWithTag(CONOSCOPIC_MELODY_TOGGLE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Music: Both").assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_MELODY_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_MELODY_CRYSTAL_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CHORD_APERTURE_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithTag(CONOSCOPIC_CHORD_CRYSTAL_TEST_TAG).assertIsDisplayed()

        compose.onNodeWithTag(CONOSCOPIC_STAGE_MODE_TEST_TAG).performScrollTo().performClick()
        compose.onNodeWithText("Stage: Optics").assertIsDisplayed()

        // Verify every option kind produces non-blank option + current selection descriptions
        for (opt in ConoscopicOptionKind.entries) {
            val h = conoscopicOptionHintFor(opt, prefs)
            assertTrue("Hint title blank for $opt", h.optionTitle.isNotBlank())
            assertTrue("Hint optionDescription blank for $opt", h.optionDescription.isNotBlank())
            assertTrue("Hint currentSelectionLabel blank for $opt", h.currentSelectionLabel.isNotBlank())
            assertTrue("Hint currentSelectionDescription blank for $opt", h.currentSelectionDescription.isNotBlank())
        }

        // Return to Standard page
        compose.onNodeWithTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG).performClick()
        assertEquals(PlaybackUiPage.STANDARD, page)
        compose.onNodeWithTag(CONOSCOPIC_PAGE_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun independentStageMusicAndLayoutTogglesEnforceExactSpatialGrid() {
        val section = sampleSection()
        val facts = sectionPlaybackFacts(section)
        val sectionData = ConoscopicHarmonicMapper.buildSectionData(section, facts.melody)
        var prefs by mutableStateOf(ConoscopicVisualPreferences())

        compose.setContent {
            MaterialTheme {
                val frameClock = remember { mutableStateOf(0L) }
                val trackedBeat = remember { mutableStateOf(5.5) }
                val hudFrame = remember(prefs) {
                    ConoscopicHarmonicMapper.targetFrameAtBeat(
                        sectionData, 5.5, 0, false, false, 0.5f, prefs
                    )
                }
                val chordHud = remember(prefs) {
                    ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                        sectionData, 5.5, 0, false, false, 0.5f, prefs
                    )
                }
                val melodyHud = remember(prefs) {
                    ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
                        sectionData, 5.5, 0, false, prefs
                    )
                }
                ConoscopicPlaybackPage(
                    frameClock = frameClock,
                    trackedBeat = trackedBeat,
                    scrubBeat = null,
                    startBeat = 1.0,
                    endBeat = facts.endBeat,
                    evaluateOpticalState = { hudFrame.opticalState },
                    hudFrame = hudFrame,
                    evaluateMelodyState = { melodyHud.opticalState },
                    evaluateChordState = { chordHud.opticalState },
                    melodyHudFrame = melodyHud,
                    chordHudFrame = chordHud,
                    preferences = prefs,
                    onPreferencesChange = { prefs = it },
                    onScrub = {},
                    onScrubFinished = {},
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        val pageBounds = compose.onNodeWithTag(CONOSCOPIC_PAGE_TEST_TAG).getUnclippedBoundsInRoot()
        val pageCenterX = (pageBounds.left + pageBounds.right) / 2f

        // 1. Both + Separate + Optics: Melody TOP, Chords BOTTOM
        run {
            val mel = compose.onNodeWithTag(CONOSCOPIC_MELODY_APERTURE_TEST_TAG).getUnclippedBoundsInRoot()
            val chd = compose.onNodeWithTag(CONOSCOPIC_CHORD_APERTURE_TEST_TAG).getUnclippedBoundsInRoot()
            assertTrue("Melody optics must sit above Chords optics ($mel vs $chd)", mel.bottom <= chd.top + 1.dp)
        }

        // 2. Both + Separate + Crystal: Melody TOP, Chords BOTTOM
        prefs = prefs.copy(stageMode = ConoscopicStageMode.CRYSTAL)
        compose.waitForIdle()
        run {
            val mel = compose.onNodeWithTag(CONOSCOPIC_MELODY_CRYSTAL_TEST_TAG).getUnclippedBoundsInRoot()
            val chd = compose.onNodeWithTag(CONOSCOPIC_CHORD_CRYSTAL_TEST_TAG).getUnclippedBoundsInRoot()
            assertTrue("Melody crystal must sit above Chords crystal ($mel vs $chd)", mel.bottom <= chd.top + 1.dp)
        }

        // 3. Both + Separate + Both (2x2 Quad): Optics LEFT, Crystal RIGHT; Melody TOP, Chords BOTTOM
        prefs = prefs.copy(stageMode = ConoscopicStageMode.BOTH)
        compose.waitForIdle()
        run {
            val mOpt = compose.onNodeWithTag(CONOSCOPIC_MELODY_APERTURE_TEST_TAG).getUnclippedBoundsInRoot()
            val mCry = compose.onNodeWithTag(CONOSCOPIC_MELODY_CRYSTAL_TEST_TAG).getUnclippedBoundsInRoot()
            val cOpt = compose.onNodeWithTag(CONOSCOPIC_CHORD_APERTURE_TEST_TAG).getUnclippedBoundsInRoot()
            val cCry = compose.onNodeWithTag(CONOSCOPIC_CHORD_CRYSTAL_TEST_TAG).getUnclippedBoundsInRoot()
            assertTrue("Melody Optics must be left of Melody Crystal", mOpt.right <= mCry.left + 1.dp)
            assertTrue("Chords Optics must be left of Chords Crystal", cOpt.right <= cCry.left + 1.dp)
            assertTrue("Melody Optics must be above Chords Optics", mOpt.bottom <= cOpt.top + 1.dp)
            assertTrue("Melody Crystal must be above Chords Crystal", mCry.bottom <= cCry.top + 1.dp)
        }

        // 4. Single musical entities (Melody only, Chords only, Both+Combined) + Both stage -> Optics LEFT, Crystal RIGHT
        for (singlePref in listOf(
            prefs.copy(musicSource = ConoscopicMusicSource.MELODY, splitChordAndMelody = true, stageMode = ConoscopicStageMode.BOTH),
            prefs.copy(musicSource = ConoscopicMusicSource.CHORDS, splitChordAndMelody = true, stageMode = ConoscopicStageMode.BOTH),
            prefs.copy(musicSource = ConoscopicMusicSource.BOTH, splitChordAndMelody = false, stageMode = ConoscopicStageMode.BOTH)
        )) {
            prefs = singlePref
            compose.waitForIdle()
            val opt = compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).getUnclippedBoundsInRoot()
            val cry = compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STAGE_TEST_TAG).getUnclippedBoundsInRoot()
            assertTrue("Single-entity Optics must be left of Crystal ($singlePref)", opt.right <= cry.left + 1.dp)
        }

        // 5. Single musical entity + Optics only -> centered horizontally
        prefs = prefs.copy(musicSource = ConoscopicMusicSource.MELODY, stageMode = ConoscopicStageMode.OPTICS)
        compose.waitForIdle()
        run {
            val opt = compose.onNodeWithTag(CONOSCOPIC_APERTURE_TEST_TAG).getUnclippedBoundsInRoot()
            val optCenterX = (opt.left + opt.right) / 2f
            assertTrue("Single-entity Optics must be horizontally centered", kotlin.math.abs((optCenterX - pageCenterX).value) <= 4f)
        }

        // 6. Single musical entity + Crystal only -> centered horizontally
        prefs = prefs.copy(musicSource = ConoscopicMusicSource.CHORDS, stageMode = ConoscopicStageMode.CRYSTAL)
        compose.waitForIdle()
        run {
            val cry = compose.onNodeWithTag(CONOSCOPIC_CRYSTAL_STAGE_TEST_TAG).getUnclippedBoundsInRoot()
            val cryCenterX = (cry.left + cry.right) / 2f
            assertTrue("Single-entity Crystal must be horizontally centered", kotlin.math.abs((cryCenterX - pageCenterX).value) <= 4f)
        }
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
    fun softwareRendererDrawsNonEmptyCircularApertureWithGyrotropy() {
        val renderer = ConoscopicSoftwareRenderer(gridSize = 64)
        val bitmap = android.graphics.Bitmap.createBitmap(
            64,
            64,
            android.graphics.Bitmap.Config.ARGB_8888
        )
        val canvas = android.graphics.Canvas(bitmap)
        val state = ConoscopicOpticalState(
            stageAngleRad = 0.78f,
            opticHalfAngleRad = 0.38f,
            birefringence = 0.045f,
            opticSign = 1f,
            opticalActivityRad = 0.55f,
            dispersion = 0.18f,
            thicknessScale = 1.12f,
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

    @Test
    fun softwareRendererMatchesReferenceEvaluatePixelArgb() {
        val grid = 32
        val renderer = ConoscopicSoftwareRenderer(gridSize = grid)
        val state = ConoscopicOpticalState(
            stageAngleRad = -0.64f,
            opticHalfAngleRad = 0.34f,
            birefringence = 0.041f,
            opticSign = -1f,
            cutTiltRad = 0.24f,
            cutAzimuthRad = 0.72f,
            analyzerAngleRad = (kotlin.math.PI / 2.0).toFloat(),
            compensatorNm = 530f,
            opticalActivityRad = 0.48f,
            dispersion = 0.19f,
            thicknessScale = 1.08f,
            bandSharpness = CONOSCOPIC_CRISP_BAND_SHARPNESS,
            lines = listOf(
                ConoscopicOptics.makeSpectralLine(60, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED),
                ConoscopicOptics.makeSpectralLine(66, 0.5f, ConoscopicFrequencyMode.OCTAVE_FOLDED)
            )
        )
        val fastPixels = renderer.renderPixels(state, showCrosshairs = true)
        val scratchRay = FloatArray(3)
        val invHalf = 2f / grid.toFloat()
        var idx = 0
        for (py in 0 until grid) {
            val v = 1f - (py + 0.5f) * invHalf
            for (px in 0 until grid) {
                val u = (px + 0.5f) * invHalf - 1f
                val ref = ConoscopicOptics.evaluatePixelArgb(u, v, state, showCrosshairs = true, scratchRay = scratchRay)
                val got = fastPixels[idx++]
                val dA = kotlin.math.abs(((ref ushr 24) and 0xFF) - ((got ushr 24) and 0xFF))
                val dR = kotlin.math.abs(((ref ushr 16) and 0xFF) - ((got ushr 16) and 0xFF))
                val dG = kotlin.math.abs(((ref ushr 8) and 0xFF) - ((got ushr 8) and 0xFF))
                val dB = kotlin.math.abs((ref and 0xFF) - (got and 0xFF))
                assertTrue("Software pixel mismatch at ($px,$py)", dA <= 1 && dR <= 1 && dG <= 1 && dB <= 1)
            }
        }
    }
}
