package com.acquiring.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class PlaybackUiPage {
    STANDARD,
    CONOSCOPIC
}

internal const val PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG = "playback.conoscopicToggle"
internal const val CONOSCOPIC_PAGE_TEST_TAG = "ConoscopicPlaybackPage"
internal const val CONOSCOPIC_APERTURE_TEST_TAG = "ConoscopicAperture"
internal const val CONOSCOPIC_MELODY_APERTURE_TEST_TAG = "ConoscopicMelodyAperture"
internal const val CONOSCOPIC_CHORD_APERTURE_TEST_TAG = "ConoscopicChordAperture"
internal const val CONOSCOPIC_CRYSTAL_STAGE_TEST_TAG = "ConoscopicCrystalStage"
internal const val CONOSCOPIC_MELODY_CRYSTAL_TEST_TAG = "ConoscopicMelodyCrystal"
internal const val CONOSCOPIC_CHORD_CRYSTAL_TEST_TAG = "ConoscopicChordCrystal"
internal const val CONOSCOPIC_MINERAL_BADGE_TEST_TAG = "ConoscopicMineralBadge"
internal const val CONOSCOPIC_HUD_TEST_TAG = "ConoscopicHud"
internal const val CONOSCOPIC_STAGE_MODE_TEST_TAG = "ConoscopicStageMode"
internal const val CONOSCOPIC_CRYSTAL_STYLE_TEST_TAG = "ConoscopicCrystalStyle"
internal const val CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG = "ConoscopicCrystalGuides"
internal const val CONOSCOPIC_SPLIT_TOGGLE_TEST_TAG = "ConoscopicSplitToggle"
internal const val CONOSCOPIC_COLOR_SCHEME_TEST_TAG = "ConoscopicColorScheme"
internal const val CONOSCOPIC_BANDS_MODE_TEST_TAG = "ConoscopicBandsMode"
internal const val CONOSCOPIC_FREQ_MODE_TEST_TAG = "ConoscopicFrequencyMode"
internal const val CONOSCOPIC_COMPENSATOR_TEST_TAG = "ConoscopicCompensator"
internal const val CONOSCOPIC_POLARS_TEST_TAG = "ConoscopicPolars"
internal const val CONOSCOPIC_MELODY_TOGGLE_TEST_TAG = "ConoscopicMelodyToggle"
internal const val CONOSCOPIC_OPTION_HINT_TEST_TAG = "ConoscopicOptionHint"

internal enum class ConoscopicOptionKind {
    STAGE,
    CRYSTAL_LOOK,
    CRYSTAL_GUIDES,
    LAYOUT_VIEW,
    COLOR_SCHEME,
    BAND_SEPARATION,
    FREQUENCY_MODE,
    COMPENSATOR_PLATE,
    POLARS,
    MELODY_LAYER
}

@Immutable
internal data class ConoscopicOptionHint(
    val optionTitle: String,
    val optionDescription: String,
    val currentSelectionLabel: String,
    val currentSelectionDescription: String
)

internal fun conoscopicOptionHintFor(
    option: ConoscopicOptionKind,
    preferences: ConoscopicVisualPreferences
): ConoscopicOptionHint = when (option) {
    ConoscopicOptionKind.STAGE -> ConoscopicOptionHint(
        optionTitle = "Stage",
        optionDescription = "Independently chooses whether to show the 2D polarized-light interference figure, the 3D crystal structure, or both (Optics on the left, Crystal on the right).",
        currentSelectionLabel = preferences.stageMode.label,
        currentSelectionDescription = when (preferences.stageMode) {
            ConoscopicStageMode.OPTICS ->
                "Shows the live 2D conoscopic interference figure formed as polarized light passes through the harmonic crystal."
            ConoscopicStageMode.CRYSTAL ->
                "Shows the 3D crystal symmetry, habit, and matched mineral specimen defined by the sounding harmony."
            ConoscopicStageMode.BOTH ->
                "Pairs the 2D interference figure on the left with its matching 3D crystal on the right in exact lockstep."
        }
    )

    ConoscopicOptionKind.CRYSTAL_LOOK -> ConoscopicOptionHint(
        optionTitle = "Crystal Look",
        optionDescription = "Chooses how the 3D crystal stage is rendered — faceted raytraced gem, translucent unit-cell lattice, or studio mineral specimen.",
        currentSelectionLabel = preferences.crystalStyle.label,
        currentSelectionDescription = when (preferences.crystalStyle) {
            CrystalVisualStyle.GEM_3D ->
                "Raytraced convex crystal facets with Fresnel reflections, internal refraction, and chord pleochroism."
            CrystalVisualStyle.LATTICE ->
                "Translucent crystal revealing the 3D Bravais unit cell (a, b, c axes), atomic nodes, and twin 2V optic axes."
            CrystalVisualStyle.SPECIMEN ->
                "Studio macro photograph of a real-world mineral matched to the chord's crystal system and optic sign (+/−)."
        }
    )

    ConoscopicOptionKind.CRYSTAL_GUIDES -> {
        val parts = buildList {
            if (preferences.showCrystalIndicatrix) {
                add("Optical Indicatrix: cyan/violet loops showing the refractive-index shape — stretched egg for Major (+), flattened lens for Minor (−).")
            }
            if (preferences.showCrystalCutPlate) {
                add("Cut Plate: octagonal wafer tilted by chord inversion and thickened one layer per active note.")
            }
            if (preferences.showCrystalOpticAxes) {
                add("Optic Axes (2V): dashed gold eye axes (OA₁, OA₂) whose separation matches the dark eyes in the 2D figure.")
            }
        }
        val activeLabel = when {
            parts.isEmpty() -> "Off"
            parts.size == 3 -> "All Guides On"
            else -> buildList {
                if (preferences.showCrystalIndicatrix) add("Indicatrix")
                if (preferences.showCrystalCutPlate) add("Cut Plate")
                if (preferences.showCrystalOpticAxes) add("Optic Axes")
            }.joinToString(" + ")
        }
        ConoscopicOptionHint(
            optionTitle = "3D Gem Guides",
            optionDescription = "Toggles internal optical geometry diagrams inside the 3D Gem. Enabling any guide makes the gem slightly translucent so the lines read clearly.",
            currentSelectionLabel = activeLabel,
            currentSelectionDescription = if (parts.isEmpty()) {
                "Pure solid faceted 3D gem with no internal lines or circles."
            } else {
                parts.joinToString("\n")
            }
        )
    }

    ConoscopicOptionKind.LAYOUT_VIEW -> {
        val src = preferences.effectiveMusicSource
        val label = if (preferences.splitChordAndMelody) "Separate" else "Combined"
        val note = if (src != ConoscopicMusicSource.BOTH) {
            " (Takes effect whenever Music is set to Both; currently showing ${src.label} only.)"
        } else {
            ""
        }
        ConoscopicOptionHint(
            optionTitle = "Melody & Chords Layout",
            optionDescription = "Independently controls whether Melody and Chords appear as two stacked rows (Melody on top, Chords on bottom) or merged into one centered visual.",
            currentSelectionLabel = label,
            currentSelectionDescription = if (preferences.splitChordAndMelody) {
                "Separate rows with Melody always on top and Chords always on bottom (forming a 2×2 quad when Stage is Both).$note"
            } else {
                "Merges Melody and Chords into one unified centered visual (or Optics left / Crystal right when Stage is Both).$note"
            }
        )
    }

    ConoscopicOptionKind.COLOR_SCHEME -> ConoscopicOptionHint(
        optionTitle = "Color Scheme",
        optionDescription = "Controls how sounding musical pitches and harmonic intervals are mapped to light colors across interference rings and gem facets.",
        currentSelectionLabel = preferences.colorScheme.label,
        currentSelectionDescription = when (preferences.colorScheme) {
            ConoscopicColorScheme.CONSONANCE ->
                "Maps pairwise Just-Intonation consonance (LCM) onto a thermal ramp — warm ember and gold for pure consonances (1:1, 3:2, 4:3), cooling to icy blue for tritones and minor seconds."
            ConoscopicColorScheme.SPECTRUM ->
                "Physical optical wavelength per scale degree, anchoring tonic 1̂ in ruby red (405 THz) across the visible rainbow up to violet 7̂."
            ConoscopicColorScheme.SACRED_DEGREE ->
                "Colors each ring by its functional scale degree using Acquiring's degree palette (1̂ red, 4̂ green, 5̂ indigo) with modal-alteration shifts."
            ConoscopicColorScheme.AURORA ->
                "Jewel-toned harmonic palette blending turquoise, emerald, magenta, and gold across scale degrees for high contrast."
            ConoscopicColorScheme.MICHEL_LEVY ->
                "Classical polarized-light mineralogy broadband white-light spectrum producing authentic Newton interference-order colors (always additive Blend)."
            ConoscopicColorScheme.SODIUM ->
                "Monochromatic 589 nm sodium-vapor amber light, isolating pure ring geometry, symmetry, and dark-cross structure."
        }
    )

    ConoscopicOptionKind.BAND_SEPARATION -> {
        val isMichelLevy = preferences.colorScheme == ConoscopicColorScheme.MICHEL_LEVY
        val effectiveCrisp = preferences.crispDiscreteBands && !isMichelLevy
        ConoscopicOptionHint(
            optionTitle = "Band Separation",
            optionDescription = "Controls whether simultaneous chord tones separate into distinct colored ribbons or overlap physically as additive light.",
            currentSelectionLabel = when {
                isMichelLevy -> "Blend (locked by Michel-Lévy)"
                effectiveCrisp -> "Crisp"
                else -> "Blend"
            },
            currentSelectionDescription = when {
                isMichelLevy ->
                    "Locked to physical additive Blend because Michel-Lévy uses a continuous broadband white-light spectrum."
                effectiveCrisp ->
                    "Staggers ring phase and sharpens band edges so each chord tone reads as a distinct colored ribbon without washing to white."
                else ->
                    "True physical additive overlap with zero phase stagger — exact pitch-ratio rings align into dark consonance nodes (such as Major's 4:5:6 ring)."
            }
        )
    }

    ConoscopicOptionKind.FREQUENCY_MODE -> ConoscopicOptionHint(
        optionTitle = "Frequency Mapping (ν)",
        optionDescription = "Sets how musical pitch height maps to optical light frequency (ν), controlling ring spacing and spectral hue.",
        currentSelectionLabel = preferences.frequencyMode.label,
        currentSelectionDescription = when (preferences.frequencyMode) {
            ConoscopicFrequencyMode.OCTAVE_FOLDED ->
                "Anchors pitch-class color to the key tonic (same hue in every octave) while doubling ring count per octave as pitch rises."
            ConoscopicFrequencyMode.REGISTER_MAPPED ->
                "Maps absolute MIDI pitch monotonically across the full register from deep bass red (C2) up to bright treble violet (C6)."
        }
    )

    ConoscopicOptionKind.COMPENSATOR_PLATE -> ConoscopicOptionHint(
        optionTitle = "Compensator Plate",
        optionDescription = "Inserts an optical waveplate into the microscope path to reveal Major (+) vs. Minor (−) optic sign and melodic spiral direction.",
        currentSelectionLabel = preferences.compensator.label,
        currentSelectionDescription = when (preferences.compensator) {
            ConoscopicCompensator.TENTH_WAVE ->
                "Subtle 55 nm tenth-wave plate — keeps the dark cross ~90% dark while swapping Major (+) vs. Minor (−) quadrants and making ascending vs. descending melody spirals visibly distinct."
            ConoscopicCompensator.QUARTER_WAVE_MICA ->
                "137.5 nm quarter-wave mica plate — converts crossed-polar figures into strong quadrant contrasts highlighting optic sign."
            ConoscopicCompensator.FULL_WAVE_GYPSUM ->
                "530 nm full-wave gypsum (sensitive-tint) plate — turns the dark cross first-order magenta so additive quadrants shift blue and subtractive quadrants shift yellow."
            ConoscopicCompensator.OFF ->
                "No compensator plate — maximally dark crossed-polar Maltese cross and isogyres, symmetric between (+) and (−) optic signs."
        }
    )

    ConoscopicOptionKind.POLARS -> ConoscopicOptionHint(
        optionTitle = "Polarizers",
        optionDescription = "Sets the relative angle between the lower polarizer and upper analyzer in the polarized-light microscope.",
        currentSelectionLabel = if (preferences.parallelPolars) "Parallel (0°)" else "Crossed (90°)",
        currentSelectionDescription = if (preferences.parallelPolars) {
            "Parallel polars — exact inverse complement of crossed polars, turning dark extinction crosses and isogyres into bright light bands."
        } else {
            "Standard crossed polars — extinction axes form a dark Maltese cross or dark isogyres, and silent rests fade to black."
        }
    )

    ConoscopicOptionKind.MELODY_LAYER -> {
        val src = preferences.effectiveMusicSource
        ConoscopicOptionHint(
            optionTitle = "Music Source",
            optionDescription = "Independently selects which musical entities are displayed — Both melody and chords, Melody only, or Chords only.",
            currentSelectionLabel = src.label,
            currentSelectionDescription = when (src) {
                ConoscopicMusicSource.BOTH ->
                    "Displays both Melody and Chords (stacked Separate or merged Combined according to the M&C toggle)."
                ConoscopicMusicSource.MELODY ->
                    "Displays only the sounding melody note's pitch frequency, Krumhansl-Kessler tonal stability (2V), and leap spiral handedness (ρ), centered on stage."
                ConoscopicMusicSource.CHORDS ->
                    "Displays only the chord progression's harmonic crystal and interference figure, centered on stage."
            }
        )
    }
}

private val CONOSCOPIC_STAGE_BG = Color(0xFF0B0D13)
private val CONOSCOPIC_APERTURE_BG = Color(0xFF050609)
private val CONOSCOPIC_CARD_BG = Color(0xFF161A24)
private val CONOSCOPIC_CARD_BORDER = Color.White.copy(alpha = 0.14f)
private val CONOSCOPIC_MUTED_TEXT = Color(0xFFB3BACB)

private fun linearRgbToSwatchColor(r: Float, g: Float, b: Float): Color {
    fun encode(v: Float): Float {
        val c = v.coerceAtLeast(0f)
        val mapped = c / (1f + 0.35f * c)
        return mapped.coerceIn(0f, 1f).pow(1f / 2.2f)
    }
    return Color(red = encode(r), green = encode(g), blue = encode(b), alpha = 1f)
}

@Composable
internal fun ConoscopicPlaybackPage(
    frameClock: State<Long>,
    trackedBeat: State<Double>,
    scrubBeat: Double?,
    startBeat: Double,
    endBeat: Double,
    evaluateOpticalState: (Long) -> ConoscopicOpticalState,
    hudFrame: ConoscopicHarmonicFrame,
    preferences: ConoscopicVisualPreferences,
    onPreferencesChange: (ConoscopicVisualPreferences) -> Unit,
    onScrub: (Double) -> Unit,
    onScrubFinished: () -> Unit,
    evaluateMelodyState: ((Long) -> ConoscopicOpticalState)? = null,
    evaluateChordState: ((Long) -> ConoscopicOpticalState)? = null,
    melodyHudFrame: ConoscopicHarmonicFrame? = null,
    chordHudFrame: ConoscopicHarmonicFrame? = null,
    isPlaying: Boolean = false,
    errorMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val hudFrameState = rememberUpdatedState<ConoscopicHarmonicFrame?>(hudFrame)
    val melodyHudState = rememberUpdatedState<ConoscopicHarmonicFrame?>(melodyHudFrame ?: hudFrame)
    val chordHudState = rememberUpdatedState<ConoscopicHarmonicFrame?>(chordHudFrame ?: hudFrame)
    val effectiveScaleState = rememberUpdatedState(hudFrame.effectiveScale)
    ConoscopicPlaybackPageContent(
        frameClock = frameClock,
        trackedBeat = trackedBeat,
        scrubBeat = scrubBeat,
        startBeat = startBeat,
        endBeat = endBeat,
        evaluateOpticalState = evaluateOpticalState,
        evaluateMelodyState = evaluateMelodyState,
        evaluateChordState = evaluateChordState,
        evaluateMutableOpticalState = null,
        evaluateMutableMelodyState = null,
        evaluateMutableChordState = null,
        hudFrameState = hudFrameState,
        melodyHudFrameState = melodyHudState,
        chordHudFrameState = chordHudState,
        effectiveScaleState = effectiveScaleState,
        preferences = preferences,
        isPlaying = isPlaying,
        onPreferencesChange = onPreferencesChange,
        onScrub = onScrub,
        onScrubFinished = onScrubFinished,
        errorMessage = errorMessage,
        modifier = modifier
    )
}

/**
 * State-isolated live variant used by [PlaybackTab]: keeps `trackedBeat` and HUD frame reads
 * inside narrow overlay scopes and draws via zero-allocation [ConoscopicMutableOpticalState]
 * buffers so note changes never recompose apertures, controls, or the unchanged split panel.
 */
@Composable
internal fun ConoscopicLivePlaybackPage(
    frameClock: State<Long>,
    trackedBeat: State<Double>,
    scrubBeat: Double?,
    startBeat: Double,
    endBeat: Double,
    evaluateMutableOpticalState: (Long) -> ConoscopicMutableOpticalState,
    evaluateMutableMelodyState: (Long) -> ConoscopicMutableOpticalState,
    evaluateMutableChordState: (Long) -> ConoscopicMutableOpticalState,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    melodyHudFrameState: State<ConoscopicHarmonicFrame?>,
    chordHudFrameState: State<ConoscopicHarmonicFrame?>,
    effectiveScaleState: State<String>,
    preferences: ConoscopicVisualPreferences,
    isPlaying: Boolean = false,
    onPreferencesChange: (ConoscopicVisualPreferences) -> Unit,
    onScrub: (Double) -> Unit,
    onScrubFinished: () -> Unit,
    errorMessage: String? = null,
    modifier: Modifier = Modifier
) {
    ConoscopicPlaybackPageContent(
        frameClock = frameClock,
        trackedBeat = trackedBeat,
        scrubBeat = scrubBeat,
        startBeat = startBeat,
        endBeat = endBeat,
        evaluateOpticalState = null,
        evaluateMelodyState = null,
        evaluateChordState = null,
        evaluateMutableOpticalState = evaluateMutableOpticalState,
        evaluateMutableMelodyState = evaluateMutableMelodyState,
        evaluateMutableChordState = evaluateMutableChordState,
        hudFrameState = hudFrameState,
        melodyHudFrameState = melodyHudFrameState,
        chordHudFrameState = chordHudFrameState,
        effectiveScaleState = effectiveScaleState,
        preferences = preferences,
        isPlaying = isPlaying,
        onPreferencesChange = onPreferencesChange,
        onScrub = onScrub,
        onScrubFinished = onScrubFinished,
        errorMessage = errorMessage,
        modifier = modifier
    )
}

@Composable
private fun ConoscopicPlaybackPageContent(
    frameClock: State<Long>,
    trackedBeat: State<Double>,
    scrubBeat: Double?,
    startBeat: Double,
    endBeat: Double,
    evaluateOpticalState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMelodyState: ((Long) -> ConoscopicOpticalState)?,
    evaluateChordState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableOpticalState: ((Long) -> ConoscopicMutableOpticalState)?,
    evaluateMutableMelodyState: ((Long) -> ConoscopicMutableOpticalState)?,
    evaluateMutableChordState: ((Long) -> ConoscopicMutableOpticalState)?,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    melodyHudFrameState: State<ConoscopicHarmonicFrame?>,
    chordHudFrameState: State<ConoscopicHarmonicFrame?>,
    effectiveScaleState: State<String>,
    preferences: ConoscopicVisualPreferences,
    isPlaying: Boolean,
    onPreferencesChange: (ConoscopicVisualPreferences) -> Unit,
    onScrub: (Double) -> Unit,
    onScrubFinished: () -> Unit,
    errorMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
    var colorMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var guidesMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var activeHintOptionName by rememberSaveable { mutableStateOf<String?>(null) }
    val activeHintOption = activeHintOptionName?.let { name ->
        ConoscopicOptionKind.entries.firstOrNull { it.name == name }
    }
    val openHint = { option: ConoscopicOptionKind ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        activeHintOptionName = option.name
    }

    val nextStageMode = when (preferences.stageMode) {
        ConoscopicStageMode.OPTICS -> ConoscopicStageMode.CRYSTAL
        ConoscopicStageMode.CRYSTAL -> ConoscopicStageMode.BOTH
        ConoscopicStageMode.BOTH -> ConoscopicStageMode.OPTICS
    }
    val effectiveMusicSource = preferences.effectiveMusicSource
    val nextMusicSource = when (effectiveMusicSource) {
        ConoscopicMusicSource.BOTH -> ConoscopicMusicSource.MELODY
        ConoscopicMusicSource.MELODY -> ConoscopicMusicSource.CHORDS
        ConoscopicMusicSource.CHORDS -> ConoscopicMusicSource.BOTH
    }
    val nextCrystalStyle = when (preferences.crystalStyle) {
        CrystalVisualStyle.GEM_3D -> CrystalVisualStyle.LATTICE
        CrystalVisualStyle.LATTICE -> CrystalVisualStyle.SPECIMEN
        CrystalVisualStyle.SPECIMEN -> CrystalVisualStyle.GEM_3D
    }
    val nextCompensator = when (preferences.compensator) {
        ConoscopicCompensator.OFF -> ConoscopicCompensator.TENTH_WAVE
        ConoscopicCompensator.TENTH_WAVE -> ConoscopicCompensator.QUARTER_WAVE_MICA
        ConoscopicCompensator.QUARTER_WAVE_MICA -> ConoscopicCompensator.FULL_WAVE_GYPSUM
        ConoscopicCompensator.FULL_WAVE_GYPSUM -> ConoscopicCompensator.OFF
    }
    val nextFrequencyMode = when (preferences.frequencyMode) {
        ConoscopicFrequencyMode.OCTAVE_FOLDED -> ConoscopicFrequencyMode.REGISTER_MAPPED
        ConoscopicFrequencyMode.REGISTER_MAPPED -> ConoscopicFrequencyMode.OCTAVE_FOLDED
    }
    val toggleHud = remember(preferences, onPreferencesChange, haptics) {
        {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onPreferencesChange(preferences.copy(showHud = !preferences.showHud))
        }
    }
    val hasSplitEvaluators = (evaluateMutableMelodyState != null && evaluateMutableChordState != null) ||
        (evaluateMelodyState != null && evaluateChordState != null)
    val isDualEntity = preferences.isDualEntityLayout && hasSplitEvaluators

    // Resolve single-entity evaluator & HUD state when showing Melody only, Chords only, or Both+Combined
    val singleEntityEval: ((Long) -> ConoscopicOpticalState)? = when (effectiveMusicSource) {
        ConoscopicMusicSource.MELODY -> evaluateMelodyState ?: evaluateOpticalState
        ConoscopicMusicSource.CHORDS -> evaluateChordState ?: evaluateOpticalState
        ConoscopicMusicSource.BOTH -> evaluateOpticalState
    }
    val singleEntityMutEval: ((Long) -> ConoscopicMutableOpticalState)? = when (effectiveMusicSource) {
        ConoscopicMusicSource.MELODY -> evaluateMutableMelodyState ?: evaluateMutableOpticalState
        ConoscopicMusicSource.CHORDS -> evaluateMutableChordState ?: evaluateMutableOpticalState
        ConoscopicMusicSource.BOTH -> evaluateMutableOpticalState
    }
    val singleEntityHudState: State<ConoscopicHarmonicFrame?> = when (effectiveMusicSource) {
        ConoscopicMusicSource.MELODY -> melodyHudFrameState
        ConoscopicMusicSource.CHORDS -> chordHudFrameState
        ConoscopicMusicSource.BOTH -> hudFrameState
    }
    val isSingleMelodyEntity = !isDualEntity && effectiveMusicSource == ConoscopicMusicSource.MELODY

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CONOSCOPIC_STAGE_BG)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(CONOSCOPIC_PAGE_TEST_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (preferences.showHud && !isDualEntity) {
            ConoscopicHarmonyHeaderHost(
                hudFrameState = singleEntityHudState,
                colorScheme = preferences.colorScheme,
                isMelodyOnly = isSingleMelodyEntity,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(CONOSCOPIC_HUD_TEST_TAG)
            )
        }

        // Orthogonal stage grid:
        // - Vertical: 1 centered row for single musical entity; Melody TOP / Chords BOTTOM when Separate
        // - Horizontal: Centered for Optics or Crystal alone; Optics LEFT / Crystal RIGHT when Both
        if (isDualEntity) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (preferences.stageMode) {
                    ConoscopicStageMode.OPTICS -> {
                        ConoscopicSplitPanel(
                            roleLabel = "MELODY",
                            frameClock = frameClock,
                            evaluateState = evaluateMelodyState,
                            evaluateMutableState = evaluateMutableMelodyState,
                            hudFrameState = melodyHudFrameState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isMelodyPanel = true,
                            maxApertureSize = if (isLandscape) 220.dp else 240.dp,
                            apertureTestTag = CONOSCOPIC_MELODY_APERTURE_TEST_TAG,
                            onTapAperture = toggleHud,
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxWidth()
                        )
                        ConoscopicSplitPanel(
                            roleLabel = "CHORDS",
                            frameClock = frameClock,
                            evaluateState = evaluateChordState,
                            evaluateMutableState = evaluateMutableChordState,
                            hudFrameState = chordHudFrameState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isMelodyPanel = false,
                            maxApertureSize = if (isLandscape) 240.dp else 285.dp,
                            apertureTestTag = CONOSCOPIC_CHORD_APERTURE_TEST_TAG,
                            onTapAperture = toggleHud,
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxWidth()
                        )
                    }

                    ConoscopicStageMode.CRYSTAL -> {
                        ConoscopicCrystalPanel(
                            roleLabel = "MELODY",
                            frameClock = frameClock,
                            evaluateState = evaluateMelodyState,
                            evaluateMutableState = evaluateMutableMelodyState,
                            hudFrameState = melodyHudFrameState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isMelodyPanel = true,
                            isPlaying = isPlaying,
                            crystalTestTag = CONOSCOPIC_MELODY_CRYSTAL_TEST_TAG,
                            onTapCrystal = toggleHud,
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxWidth()
                        )
                        ConoscopicCrystalPanel(
                            roleLabel = "CHORDS",
                            frameClock = frameClock,
                            evaluateState = evaluateChordState,
                            evaluateMutableState = evaluateMutableChordState,
                            hudFrameState = chordHudFrameState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isMelodyPanel = false,
                            isPlaying = isPlaying,
                            crystalTestTag = CONOSCOPIC_CHORD_CRYSTAL_TEST_TAG,
                            onTapCrystal = toggleHud,
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxWidth()
                        )
                    }

                    ConoscopicStageMode.BOTH -> {
                        // 2x2 Quad: Melody TOP, Chords BOTTOM; Optics LEFT, Crystal RIGHT
                        ConoscopicQuadRowCard(
                            roleLabel = "MELODY",
                            frameClock = frameClock,
                            evaluateState = evaluateMelodyState,
                            evaluateMutableState = evaluateMutableMelodyState,
                            hudFrameState = melodyHudFrameState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isMelodyPanel = true,
                            isPlaying = isPlaying,
                            apertureTestTag = CONOSCOPIC_MELODY_APERTURE_TEST_TAG,
                            crystalTestTag = CONOSCOPIC_MELODY_CRYSTAL_TEST_TAG,
                            onTapStage = toggleHud,
                            modifier = Modifier
                                .weight(0.47f)
                                .fillMaxWidth()
                        )
                        ConoscopicQuadRowCard(
                            roleLabel = "CHORDS",
                            frameClock = frameClock,
                            evaluateState = evaluateChordState,
                            evaluateMutableState = evaluateMutableChordState,
                            hudFrameState = chordHudFrameState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isMelodyPanel = false,
                            isPlaying = isPlaying,
                            apertureTestTag = CONOSCOPIC_CHORD_APERTURE_TEST_TAG,
                            crystalTestTag = CONOSCOPIC_CHORD_CRYSTAL_TEST_TAG,
                            onTapStage = toggleHud,
                            modifier = Modifier
                                .weight(0.53f)
                                .fillMaxWidth()
                        )
                    }
                }
            }
        } else {
            when (preferences.stageMode) {
                ConoscopicStageMode.OPTICS -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ConoscopicApertureDisc(
                            frameClock = frameClock,
                            evaluateOpticalState = singleEntityEval,
                            evaluateMutableOpticalState = singleEntityMutEval,
                            preferences = preferences,
                            effectiveScaleState = effectiveScaleState,
                            maxSize = 400.dp,
                            description = "Conoscopic interference pattern. Tap to toggle optical readout.",
                            testTag = CONOSCOPIC_APERTURE_TEST_TAG,
                            onClick = toggleHud
                        )
                    }
                }

                ConoscopicStageMode.CRYSTAL -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        ConoscopicCrystalStageCard(
                            frameClock = frameClock,
                            evaluateState = singleEntityEval,
                            evaluateMutableState = singleEntityMutEval,
                            hudFrameState = singleEntityHudState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isPlaying = isPlaying,
                            crystalTestTag = CONOSCOPIC_CRYSTAL_STAGE_TEST_TAG,
                            onTapCrystal = toggleHud,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                ConoscopicStageMode.BOTH -> {
                    // Single musical entity + Both: always Optics LEFT, Crystal RIGHT
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            ConoscopicApertureDisc(
                                frameClock = frameClock,
                                evaluateOpticalState = singleEntityEval,
                                evaluateMutableOpticalState = singleEntityMutEval,
                                preferences = preferences,
                                effectiveScaleState = effectiveScaleState,
                                maxSize = 320.dp,
                                description = "Conoscopic interference pattern. Tap to toggle optical readout.",
                                testTag = CONOSCOPIC_APERTURE_TEST_TAG,
                                onClick = toggleHud
                            )
                        }
                        ConoscopicCrystalStageCard(
                            frameClock = frameClock,
                            evaluateState = singleEntityEval,
                            evaluateMutableState = singleEntityMutEval,
                            hudFrameState = singleEntityHudState,
                            effectiveScaleState = effectiveScaleState,
                            preferences = preferences,
                            isPlaying = isPlaying,
                            crystalTestTag = CONOSCOPIC_CRYSTAL_STAGE_TEST_TAG,
                            onTapCrystal = toggleHud,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }

        if (preferences.showHud && !isDualEntity) {
            if (preferences.stageMode == ConoscopicStageMode.CRYSTAL) {
                ConoscopicCrystalTelemetryHost(
                    hudFrameState = singleEntityHudState,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                ConoscopicOpticalTelemetryHost(
                    hudFrameState = singleEntityHudState,
                    compensator = preferences.compensator,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Optical controls row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ConoscopicControlChip(
                label = "Stage: ${preferences.stageMode.label}",
                active = preferences.stageMode != ConoscopicStageMode.OPTICS,
                contentDesc = "Visualizer stage mode",
                stateDesc = preferences.stageMode.label,
                testTag = CONOSCOPIC_STAGE_MODE_TEST_TAG,
                onLongClick = { openHint(ConoscopicOptionKind.STAGE) },
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(preferences.copy(stageMode = nextStageMode))
                }
            )
            if (preferences.stageMode != ConoscopicStageMode.OPTICS) {
                ConoscopicControlChip(
                    label = "Look: ${preferences.crystalStyle.label}",
                    active = preferences.crystalStyle != CrystalVisualStyle.GEM_3D,
                    contentDesc = "Crystal rendering style",
                    stateDesc = preferences.crystalStyle.label,
                    testTag = CONOSCOPIC_CRYSTAL_STYLE_TEST_TAG,
                    onLongClick = { openHint(ConoscopicOptionKind.CRYSTAL_LOOK) },
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPreferencesChange(preferences.copy(crystalStyle = nextCrystalStyle))
                    }
                )
            }
            if (preferences.stageMode != ConoscopicStageMode.OPTICS &&
                preferences.crystalStyle == CrystalVisualStyle.GEM_3D
            ) {
                val enabledCount =
                    (if (preferences.showCrystalIndicatrix) 1 else 0) +
                        (if (preferences.showCrystalCutPlate) 1 else 0) +
                        (if (preferences.showCrystalOpticAxes) 1 else 0)
                val guidesStateLabel = when {
                    enabledCount == 0 -> "Off"
                    enabledCount == 3 -> "All"
                    enabledCount == 2 -> "2 On"
                    preferences.showCrystalIndicatrix -> "Indicatrix"
                    preferences.showCrystalCutPlate -> "Cut Plate"
                    else -> "Optic Axes"
                }
                Box {
                    ConoscopicControlChip(
                        label = "Guides: $guidesStateLabel",
                        active = enabledCount > 0,
                        contentDesc = "3D gem internal optical guides",
                        stateDesc = guidesStateLabel,
                        testTag = CONOSCOPIC_CRYSTAL_GUIDES_TEST_TAG,
                        onLongClick = { openHint(ConoscopicOptionKind.CRYSTAL_GUIDES) },
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            guidesMenuExpanded = true
                        }
                    )
                    DropdownMenu(
                        expanded = guidesMenuExpanded,
                        onDismissRequest = { guidesMenuExpanded = false },
                        modifier = Modifier
                            .width(248.dp)
                            .background(CONOSCOPIC_CARD_BG)
                    ) {
                        val allOn = enabledCount == 3
                        DropdownMenuItem(
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (allOn) "Hide All Guides" else "Show All Guides",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (allOn) Color.White else MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = if (allOn) "Pure solid faceted 3D gem" else "Indicatrix, cut plate, and optic axes",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CONOSCOPIC_MUTED_TEXT,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val target = !allOn
                                onPreferencesChange(
                                    preferences.copy(
                                        showCrystalIndicatrix = target,
                                        showCrystalCutPlate = target,
                                        showCrystalOpticAxes = target
                                    )
                                )
                                guidesMenuExpanded = false
                            },
                            modifier = Modifier.testTag("ConoscopicCrystalGuide-ALL")
                        )
                        listOf(
                            Triple(
                                "Optical Indicatrix",
                                "Stretched egg (+) / flattened lens (−) loops",
                                Triple(
                                    preferences.showCrystalIndicatrix,
                                    "ConoscopicCrystalGuide-INDICATRIX"
                                ) {
                                    preferences.copy(showCrystalIndicatrix = !preferences.showCrystalIndicatrix)
                                }
                            ),
                            Triple(
                                "Cut Plate",
                                "Inversion tilt & extension thickness wafer",
                                Triple(
                                    preferences.showCrystalCutPlate,
                                    "ConoscopicCrystalGuide-CUT_PLATE"
                                ) {
                                    preferences.copy(showCrystalCutPlate = !preferences.showCrystalCutPlate)
                                }
                            ),
                            Triple(
                                "Optic Axes (2V)",
                                "Twin gold eye axes OA₁ and OA₂",
                                Triple(
                                    preferences.showCrystalOpticAxes,
                                    "ConoscopicCrystalGuide-OPTIC_AXES"
                                ) {
                                    preferences.copy(showCrystalOpticAxes = !preferences.showCrystalOpticAxes)
                                }
                            )
                        ).forEach { (title, subtitle, meta) ->
                            val (checked, tag, updater) = meta
                            DropdownMenuItem(
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                            color = if (checked) MaterialTheme.colorScheme.primary else Color.White,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CONOSCOPIC_MUTED_TEXT,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                trailingIcon = if (checked) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPreferencesChange(updater())
                                    guidesMenuExpanded = false
                                },
                                modifier = Modifier.testTag(tag)
                            )
                        }
                    }
                }
            }
            ConoscopicControlChip(
                label = "Music: ${effectiveMusicSource.label}",
                active = effectiveMusicSource != ConoscopicMusicSource.BOTH,
                contentDesc = "Musical entities to visualize",
                stateDesc = effectiveMusicSource.label,
                testTag = CONOSCOPIC_MELODY_TOGGLE_TEST_TAG,
                onLongClick = { openHint(ConoscopicOptionKind.MELODY_LAYER) },
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(
                        preferences.copy(
                            musicSource = nextMusicSource,
                            includeMelody = nextMusicSource != ConoscopicMusicSource.CHORDS
                        )
                    )
                }
            )
            ConoscopicControlChip(
                label = if (preferences.splitChordAndMelody) "M&C: Separate" else "M&C: Combined",
                active = effectiveMusicSource == ConoscopicMusicSource.BOTH && preferences.splitChordAndMelody,
                contentDesc = "Separate or combine melody and chords",
                stateDesc = if (preferences.splitChordAndMelody) "Separate" else "Combined",
                testTag = CONOSCOPIC_SPLIT_TOGGLE_TEST_TAG,
                onLongClick = { openHint(ConoscopicOptionKind.LAYOUT_VIEW) },
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(
                        preferences.copy(splitChordAndMelody = !preferences.splitChordAndMelody)
                    )
                }
            )
            Box {
                ConoscopicControlChip(
                    label = "Color: ${preferences.colorScheme.label}",
                    active = preferences.colorScheme != ConoscopicColorScheme.CONSONANCE,
                    contentDesc = "Conoscopic color scheme",
                    stateDesc = preferences.colorScheme.label,
                    testTag = CONOSCOPIC_COLOR_SCHEME_TEST_TAG,
                    swatchColors = preferences.colorScheme.previewSwatches,
                    onLongClick = { openHint(ConoscopicOptionKind.COLOR_SCHEME) },
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        colorMenuExpanded = true
                    }
                )
                DropdownMenu(
                    expanded = colorMenuExpanded,
                    onDismissRequest = { colorMenuExpanded = false },
                    modifier = Modifier
                        .width(248.dp)
                        .background(CONOSCOPIC_CARD_BG)
                ) {
                    ConoscopicColorScheme.entries.forEach { scheme ->
                        val selected = scheme == preferences.colorScheme
                        DropdownMenuItem(
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ConoscopicSwatchStrip(
                                            swatchColors = scheme.previewSwatches,
                                            modifier = Modifier
                                                .width(40.dp)
                                                .height(10.dp)
                                        )
                                        Text(
                                            text = scheme.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                                            maxLines = 1
                                        )
                                    }
                                    Text(
                                        text = scheme.description,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CONOSCOPIC_MUTED_TEXT,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            trailingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPreferencesChange(preferences.copy(colorScheme = scheme))
                                colorMenuExpanded = false
                            },
                            modifier = Modifier.testTag("ConoscopicColorScheme-${scheme.name}")
                        )
                    }
                }
            }
            val isMichelLevy = preferences.colorScheme == ConoscopicColorScheme.MICHEL_LEVY
            val effectiveCrisp = preferences.crispDiscreteBands && !isMichelLevy
            ConoscopicControlChip(
                label = if (effectiveCrisp) "Bands: Crisp" else "Bands: Blend",
                active = effectiveCrisp,
                enabled = !isMichelLevy,
                contentDesc = "Discrete scale-degree band separation",
                stateDesc = when {
                    isMichelLevy -> "Blend (Michel-Lévy broadband)"
                    effectiveCrisp -> "Crisp"
                    else -> "Blend"
                },
                testTag = CONOSCOPIC_BANDS_MODE_TEST_TAG,
                onLongClick = { openHint(ConoscopicOptionKind.BAND_SEPARATION) },
                onClick = {
                    if (!isMichelLevy) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPreferencesChange(
                            preferences.copy(crispDiscreteBands = !preferences.crispDiscreteBands)
                        )
                    }
                }
            )
            ConoscopicControlChip(
                label = "ν: ${preferences.frequencyMode.label}",
                active = preferences.frequencyMode == ConoscopicFrequencyMode.REGISTER_MAPPED,
                contentDesc = "Frequency mapping mode",
                stateDesc = preferences.frequencyMode.label,
                testTag = CONOSCOPIC_FREQ_MODE_TEST_TAG,
                onLongClick = { openHint(ConoscopicOptionKind.FREQUENCY_MODE) },
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(preferences.copy(frequencyMode = nextFrequencyMode))
                }
            )
            ConoscopicControlChip(
                label = "Plate: ${preferences.compensator.label}",
                active = preferences.compensator != ConoscopicCompensator.OFF,
                contentDesc = "Compensator plate",
                stateDesc = preferences.compensator.label,
                testTag = CONOSCOPIC_COMPENSATOR_TEST_TAG,
                onLongClick = { openHint(ConoscopicOptionKind.COMPENSATOR_PLATE) },
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(preferences.copy(compensator = nextCompensator))
                }
            )
            ConoscopicControlChip(
                label = if (preferences.parallelPolars) "Polars: 0°" else "Polars: 90°",
                active = preferences.parallelPolars,
                contentDesc = "Polarizer analyzer angle",
                stateDesc = if (preferences.parallelPolars) "Parallel" else "Crossed",
                testTag = CONOSCOPIC_POLARS_TEST_TAG,
                onLongClick = { openHint(ConoscopicOptionKind.POLARS) },
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(preferences.copy(parallelPolars = !preferences.parallelPolars))
                }
            )
        }

        if (activeHintOption != null) {
            ConoscopicOptionHintDialog(
                hint = conoscopicOptionHintFor(activeHintOption, preferences),
                onDismiss = { activeHintOptionName = null }
            )
        }

        PlaybackRootScrubBar(
            beat = trackedBeat,
            scrubBeat = scrubBeat,
            startBeat = startBeat,
            endBeat = endBeat,
            onScrub = onScrub,
            onScrubFinished = onScrubFinished
        )

        errorMessage?.let { message ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ConoscopicHarmonyHeaderHost(
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    colorScheme: ConoscopicColorScheme,
    isMelodyOnly: Boolean = false,
    modifier: Modifier = Modifier
) {
    val hudFrame = hudFrameState.value ?: return
    ConoscopicHarmonyHeaderStrip(
        hudFrame = hudFrame,
        colorScheme = colorScheme,
        isMelodyOnly = isMelodyOnly,
        modifier = modifier
    )
}

@Composable
private fun ConoscopicOpticalTelemetryHost(
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    compensator: ConoscopicCompensator,
    modifier: Modifier = Modifier
) {
    val hudFrame = hudFrameState.value ?: return
    ConoscopicOpticalTelemetryPill(
        hudFrame = hudFrame,
        compensator = compensator,
        modifier = modifier
    )
}

@Composable
private fun ConoscopicSplitPanel(
    roleLabel: String,
    frameClock: State<Long>,
    evaluateState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableState: ((Long) -> ConoscopicMutableOpticalState)?,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    effectiveScaleState: State<String>,
    preferences: ConoscopicVisualPreferences,
    isMelodyPanel: Boolean,
    maxApertureSize: Dp,
    apertureTestTag: String,
    onTapAperture: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF10131C),
        border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                ConoscopicApertureDisc(
                    frameClock = frameClock,
                    evaluateOpticalState = evaluateState,
                    evaluateMutableOpticalState = evaluateMutableState,
                    preferences = preferences,
                    effectiveScaleState = effectiveScaleState,
                    maxSize = maxApertureSize,
                    description = "$roleLabel conoscopic interference pattern. Tap to toggle optical readout.",
                    testTag = apertureTestTag,
                    onClick = onTapAperture
                )
            }
            if (preferences.showHud) {
                ConoscopicSplitPanelHudOverlay(
                    roleLabel = roleLabel,
                    hudFrameState = hudFrameState,
                    isMelodyPanel = isMelodyPanel,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun ConoscopicSplitPanelHudOverlay(
    roleLabel: String,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    isMelodyPanel: Boolean,
    modifier: Modifier = Modifier
) {
    val hudFrame = hudFrameState.value ?: return
    Box(modifier = modifier) {
        // Top-left compact badge: MELODY / CHORDS + active symbol
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = CONOSCOPIC_CARD_BG.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
            modifier = Modifier
                .align(Alignment.TopStart)
                .testTag(if (isMelodyPanel) CONOSCOPIC_HUD_TEST_TAG else "ConoscopicChordHud")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = roleLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        letterSpacing = 0.8.sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = CONOSCOPIC_MUTED_TEXT
                )
                if (isMelodyPanel) {
                    val degText = hudFrame.activeMelodyDegreeLabel ?: "—"
                    Text(
                        text = degText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                } else {
                    val roman = hudFrame.activeRomanDisplay
                    if (roman != null) {
                        RomanNumeralText(
                            display = roman,
                            fontSize = 15.sp,
                            minFontSize = 10.sp,
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = "—",
                            style = MaterialTheme.typography.labelMedium,
                            color = CONOSCOPIC_MUTED_TEXT
                        )
                    }
                }
            }
        }

        // Top-right compact spectral / optics telemetry badge
        val primaryLine = hudFrame.hudLines.firstOrNull()
        val telemetryText = buildString {
            if (isMelodyPanel) {
                if (primaryLine != null) {
                    append(primaryLine.pitchLabel)
                    append(" ")
                    append(primaryLine.opticalFrequencyTHz.roundToInt())
                    append("T")
                    primaryLine.consonanceLcm?.let { append(" ·$it") }
                } else {
                    append("Rest")
                }
            } else {
                if (hudFrame.hudLines.size == 1 && primaryLine != null) {
                    if (primaryLine.scaleDegreeLabel.isNotEmpty()) {
                        append(primaryLine.scaleDegreeLabel)
                        append(" ")
                    }
                    append(primaryLine.pitchLabel)
                    append(" · ")
                }
                append("2V ")
                append(hudFrame.opticAxialAngle2VDeg.roundToInt())
                append("° ")
                append(if (hudFrame.opticSign >= 0f) "(+)" else "(−)")
                hudFrame.peakConsonanceLcm?.let { append(" · LCM $it") }
            }
        }
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = CONOSCOPIC_CARD_BG.copy(alpha = 0.88f),
            border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val swatchLines = if (isMelodyPanel) {
                    listOfNotNull(primaryLine)
                } else {
                    hudFrame.hudLines.take(5)
                }
                swatchLines.forEach { line ->
                    val swatch = remember(line.linearR, line.linearG, line.linearB) {
                        linearRgbToSwatchColor(
                            line.linearR,
                            line.linearG,
                            line.linearB
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(swatch)
                    )
                }
                Text(
                    text = telemetryText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                        fontSize = 10.sp
                    ),
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ConoscopicApertureDisc(
    frameClock: State<Long>,
    evaluateOpticalState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableOpticalState: ((Long) -> ConoscopicMutableOpticalState)?,
    preferences: ConoscopicVisualPreferences,
    effectiveScaleState: State<String>,
    maxSize: Dp,
    description: String,
    testTag: String,
    onClick: () -> Unit
) {
    val effectiveScale = effectiveScaleState.value
    val modeRimColor = remember(effectiveScale) {
        mixTowardWhite(ringModeColor(effectiveScale), 0.25f)
    }
    val showCompTicks = preferences.compensator != ConoscopicCompensator.OFF
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val discSize = minOf(maxWidth, maxHeight, maxSize)
        Box(
            modifier = Modifier
                .size(discSize)
                .clip(CircleShape)
                .background(CONOSCOPIC_APERTURE_BG)
                .border(
                    width = 2.dp,
                    color = modeRimColor.copy(alpha = 0.52f),
                    shape = CircleShape
                )
                .clickable(onClick = onClick)
                .testTag(testTag)
                .semantics {
                    contentDescription = description
                    stateDescription = if (preferences.showHud) "Readout visible" else "Readout hidden"
                    role = Role.Button
                }
        ) {
            if (evaluateMutableOpticalState != null) {
                ConoscopicMutableApertureCanvas(
                    frameClock = frameClock,
                    evaluateMutableState = evaluateMutableOpticalState,
                    showCrosshairs = preferences.showCrosshairs,
                    rimTickColor = modeRimColor,
                    showCompensatorTicks = showCompTicks,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (evaluateOpticalState != null) {
                ConoscopicApertureCanvas(
                    frameClock = frameClock,
                    evaluateOpticalState = evaluateOpticalState,
                    showCrosshairs = preferences.showCrosshairs,
                    rimTickColor = modeRimColor,
                    showCompensatorTicks = showCompTicks,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun ConoscopicHarmonyHeaderStrip(
    hudFrame: ConoscopicHarmonicFrame,
    colorScheme: ConoscopicColorScheme,
    isMelodyOnly: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(44.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CONOSCOPIC_CARD_BG,
            border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
            modifier = Modifier
                .widthIn(min = 66.dp)
                .height(42.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 10.dp)
            ) {
                if (isMelodyOnly) {
                    Text(
                        text = hudFrame.activeMelodyDegreeLabel ?: "—",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (hudFrame.activeMelodyDegreeLabel != null) Color.White else CONOSCOPIC_MUTED_TEXT
                    )
                } else {
                    val roman = hudFrame.activeRomanDisplay
                    if (roman != null) {
                        RomanNumeralText(
                            display = roman,
                            fontSize = 20.sp,
                            minFontSize = 11.sp,
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = "—",
                            style = MaterialTheme.typography.titleMedium,
                            color = CONOSCOPIC_MUTED_TEXT
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val lines = hudFrame.hudLines
            if (lines.isEmpty()) {
                Text(
                    text = "Rest · dark extinction",
                    style = MaterialTheme.typography.labelSmall,
                    color = CONOSCOPIC_MUTED_TEXT,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                lines.forEach { line ->
                    val swatch = remember(line.linearR, line.linearG, line.linearB) {
                        linearRgbToSwatchColor(line.linearR, line.linearG, line.linearB)
                    }
                    val chipText = buildString {
                        if (line.scaleDegreeLabel.isNotEmpty()) {
                            append(line.scaleDegreeLabel)
                            append(" ")
                        }
                        append(line.pitchLabel)
                        append(" ")
                        append(line.opticalFrequencyTHz.roundToInt())
                        append("T")
                        if (colorScheme == ConoscopicColorScheme.CONSONANCE && line.consonanceLcm != null) {
                            append(" ·")
                            append(line.consonanceLcm)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = CONOSCOPIC_CARD_BG,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (line.isMelody) swatch.copy(alpha = 0.85f) else CONOSCOPIC_CARD_BORDER
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                            )
                            Text(
                                text = chipText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = if (line.isMelody) FontWeight.Bold else FontWeight.Medium,
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConoscopicOpticalTelemetryPill(
    hudFrame: ConoscopicHarmonicFrame,
    compensator: ConoscopicCompensator,
    modifier: Modifier = Modifier
) {
    val stageDeg = hudFrame.stageAngleDeg.roundToInt()
    val stageText = if (stageDeg > 0) "+${stageDeg}°" else "${stageDeg}°"
    val twoVDeg = hudFrame.opticAxialAngle2VDeg.roundToInt()
    val signSymbol = if (hudFrame.opticSign >= 0f) "+" else "−"
    val dnText = "%.3f".format(hudFrame.birefringence)
    val tiltDeg = hudFrame.cutTiltDeg.roundToInt()
    val rhoDeg = hudFrame.opticalActivityDeg.roundToInt()
    val summary = buildString {
        append("α ")
        append(stageText)
        append("  ·  2V ")
        append(twoVDeg)
        append("° (")
        append(signSymbol)
        append(")  ·  Δn ")
        append(dnText)
        append("  ·  θ ")
        append(tiltDeg)
        append("°")
        if (abs(rhoDeg) >= 5) {
            append("  ·  ρ ")
            if (rhoDeg > 0) append("+")
            append(rhoDeg)
            append("°")
        }
        hudFrame.peakConsonanceLcm?.let { lcm ->
            append("  ·  LCM ")
            append(lcm)
        }
        if (compensator != ConoscopicCompensator.OFF) {
            append("  ·  ")
            append(compensator.label)
        }
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CONOSCOPIC_CARD_BG,
        border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
        modifier = modifier
    ) {
        Text(
            text = summary,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
                fontSize = 11.sp
            ),
            color = CONOSCOPIC_MUTED_TEXT,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .fillMaxWidth()
        )
    }
}

@Composable
private fun ConoscopicSwatchStrip(
    swatchColors: List<Long>,
    modifier: Modifier = Modifier
) {
    val brush = remember(swatchColors) {
        Brush.horizontalGradient(swatchColors.map { Color(it) })
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(brush)
            .border(0.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(4.dp))
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConoscopicControlChip(
    label: String,
    active: Boolean,
    contentDesc: String,
    stateDesc: String,
    testTag: String,
    enabled: Boolean = true,
    swatchColors: List<Long>? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val bg = when {
        !enabled -> CONOSCOPIC_CARD_BG.copy(alpha = 0.65f)
        active -> MaterialTheme.colorScheme.primaryContainer
        else -> CONOSCOPIC_CARD_BG
    }
    val fg = when {
        !enabled -> CONOSCOPIC_MUTED_TEXT.copy(alpha = 0.70f)
        active -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> Color.White.copy(alpha = 0.90f)
    }
    val borderColor = when {
        !enabled -> CONOSCOPIC_CARD_BORDER.copy(alpha = 0.08f)
        active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
        else -> CONOSCOPIC_CARD_BORDER
    }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        shape = shape,
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .combinedClickable(
                onClick = { if (enabled) onClick() },
                onLongClick = onLongClick,
                onLongClickLabel = "Show option description"
            )
            .testTag(testTag)
            .semantics {
                contentDescription = contentDesc
                stateDescription = stateDesc
                role = Role.Button
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            if (swatchColors != null && swatchColors.size >= 2) {
                ConoscopicSwatchStrip(
                    swatchColors = swatchColors,
                    modifier = Modifier
                        .width(18.dp)
                        .height(8.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ConoscopicOptionHintDialog(
    hint: ConoscopicOptionHint,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CONOSCOPIC_CARD_BG,
            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onDismiss)
                .testTag(CONOSCOPIC_OPTION_HINT_TEST_TAG)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "OPTION GUIDE · HOLD ANY CHIP",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = hint.optionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Text(
                    text = hint.optionDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f)
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CONOSCOPIC_STAGE_BG,
                    border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Current: ${hint.currentSelectionLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = hint.currentSelectionDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = CONOSCOPIC_MUTED_TEXT
                        )
                    }
                }
                Text(
                    text = "Tap to close",
                    style = MaterialTheme.typography.labelSmall,
                    color = CONOSCOPIC_MUTED_TEXT.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

@Composable
private fun ConoscopicCrystalStageCard(
    frameClock: State<Long>,
    evaluateState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableState: ((Long) -> ConoscopicMutableOpticalState)?,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    effectiveScaleState: State<String>,
    preferences: ConoscopicVisualPreferences,
    isPlaying: Boolean,
    crystalTestTag: String,
    onTapCrystal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val modeRimColor = mixTowardWhite(ringModeColor(effectiveScaleState.value), 0.25f)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CONOSCOPIC_APERTURE_BG,
        border = BorderStroke(1.5.dp, modeRimColor.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onTapCrystal)
                    .testTag(crystalTestTag)
                    .semantics {
                        contentDescription = "Reverse-engineered 3D crystal visualizer. Tap to toggle readout."
                        stateDescription = preferences.crystalStyle.label
                        role = Role.Button
                    }
            ) {
                if (preferences.crystalStyle == CrystalVisualStyle.SPECIMEN) {
                    val frame = hudFrameState.value
                    if (frame != null) {
                        val crystal = remember(frame.opticalState) {
                            CrystalReverseEngineer.invert(frame.opticalState)
                        }
                        CrystalSpecimenViewport(
                            crystal = crystal,
                            hudFrame = frame,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    CrystalViewportCanvas(
                        frameClock = frameClock,
                        evaluateOpticalState = evaluateState,
                        evaluateMutableOpticalState = evaluateMutableState,
                        effectiveScaleState = effectiveScaleState,
                        crystalStyle = preferences.crystalStyle,
                        isPlaying = isPlaying,
                        hudFrameState = hudFrameState,
                        showIndicatrix = preferences.showCrystalIndicatrix,
                        showCutPlate = preferences.showCrystalCutPlate,
                        showOpticAxes = preferences.showCrystalOpticAxes,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            if (preferences.showHud) {
                ConoscopicCrystalOverlayBadgeHost(
                    hudFrameState = hudFrameState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp, start = 10.dp, end = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun ConoscopicCrystalPanel(
    roleLabel: String,
    frameClock: State<Long>,
    evaluateState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableState: ((Long) -> ConoscopicMutableOpticalState)?,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    effectiveScaleState: State<String>,
    preferences: ConoscopicVisualPreferences,
    isMelodyPanel: Boolean,
    isPlaying: Boolean,
    crystalTestTag: String,
    onTapCrystal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val modeRimColor = mixTowardWhite(ringModeColor(effectiveScaleState.value), 0.25f)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CONOSCOPIC_APERTURE_BG,
        border = BorderStroke(1.2.dp, modeRimColor.copy(alpha = 0.42f)),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onTapCrystal)
                    .testTag(crystalTestTag)
                    .semantics {
                        contentDescription = "$roleLabel reverse-engineered crystal. Tap to toggle readout."
                        stateDescription = preferences.crystalStyle.label
                        role = Role.Button
                    }
            ) {
                if (preferences.crystalStyle == CrystalVisualStyle.SPECIMEN) {
                    val frame = hudFrameState.value
                    if (frame != null) {
                        val crystal = remember(frame.opticalState) {
                            CrystalReverseEngineer.invert(frame.opticalState)
                        }
                        CrystalSpecimenViewport(
                            crystal = crystal,
                            hudFrame = frame,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    CrystalViewportCanvas(
                        frameClock = frameClock,
                        evaluateOpticalState = evaluateState,
                        evaluateMutableOpticalState = evaluateMutableState,
                        effectiveScaleState = effectiveScaleState,
                        crystalStyle = preferences.crystalStyle,
                        isPlaying = isPlaying,
                        hudFrameState = hudFrameState,
                        showIndicatrix = preferences.showCrystalIndicatrix,
                        showCutPlate = preferences.showCrystalCutPlate,
                        showOpticAxes = preferences.showCrystalOpticAxes,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            if (preferences.showHud) {
                ConoscopicCrystalPanelHudOverlay(
                    roleLabel = roleLabel,
                    hudFrameState = hudFrameState,
                    isMelodyPanel = isMelodyPanel
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ConoscopicCrystalPanelHudOverlay(
    roleLabel: String,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    isMelodyPanel: Boolean
) {
    val hudFrame = hudFrameState.value ?: return
    val crystal = remember(hudFrame.opticalState) {
        CrystalReverseEngineer.invert(hudFrame.opticalState)
    }

    // Top-left: MELODY / CHORDS + active symbol
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CONOSCOPIC_CARD_BG.copy(alpha = 0.86f),
        border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(8.dp)
            .testTag(if (isMelodyPanel) CONOSCOPIC_HUD_TEST_TAG else "ConoscopicChordHud")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = roleLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    letterSpacing = 0.8.sp
                ),
                fontWeight = FontWeight.Bold,
                color = CONOSCOPIC_MUTED_TEXT
            )
            if (isMelodyPanel) {
                Text(
                    text = hudFrame.activeMelodyDegreeLabel ?: "—",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            } else {
                val roman = hudFrame.activeRomanDisplay
                if (roman != null) {
                    RomanNumeralText(
                        display = roman,
                        fontSize = 15.sp,
                        minFontSize = 10.sp,
                        color = Color.White
                    )
                } else {
                    Text(
                        text = "—",
                        style = MaterialTheme.typography.labelMedium,
                        color = CONOSCOPIC_MUTED_TEXT
                    )
                }
            }
        }
    }

    // Top-right: Crystal System + Point Group + active note swatch dots
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CONOSCOPIC_CARD_BG.copy(alpha = 0.86f),
        border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            hudFrame.hudLines.take(if (isMelodyPanel) 1 else 4).forEach { line ->
                val swatch = remember(line.linearR, line.linearG, line.linearB) {
                    linearRgbToSwatchColor(line.linearR, line.linearG, line.linearB)
                }
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(swatch)
                )
            }
            Text(
                text = "${crystal.system.label} · ${crystal.pointGroup}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum",
                    fontSize = 10.sp
                ),
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1
            )
        }
    }

    // Bottom-center: Real-world mineral match + formula + lattice angle/indices
    val primaryLine = hudFrame.hudLines.firstOrNull()
    val mineralText = buildString {
        append(crystal.mineral.name)
        append("  ·  ")
        append(crystal.mineral.formula)
        if (crystal.system == CrystalSystem.MONOCLINIC || crystal.system == CrystalSystem.TRICLINIC) {
            append("  ·  β ")
            append(crystal.lattice.betaDeg.roundToInt())
            append("°")
        } else if (primaryLine != null && isMelodyPanel) {
            append("  ·  ")
            append(primaryLine.pitchLabel)
            primaryLine.consonanceLcm?.let { append(" ·$it") }
        } else {
            append("  ·  2V ")
            append(crystal.opticAxialAngle2VDeg.roundToInt())
            append("°")
        }
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CONOSCOPIC_CARD_BG.copy(alpha = 0.84f),
        border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(if (isMelodyPanel) "${CONOSCOPIC_MINERAL_BADGE_TEST_TAG}_Melody" else CONOSCOPIC_MINERAL_BADGE_TEST_TAG)
    ) {
        Text(
            text = mineralText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
                fontSize = 10.sp
            ),
            color = Color.White.copy(alpha = 0.90f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ConoscopicCrystalOverlayBadgeHost(
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    modifier: Modifier = Modifier
) {
    val hudFrame = hudFrameState.value ?: return
    val crystal = remember(hudFrame.opticalState) {
        CrystalReverseEngineer.invert(hudFrame.opticalState)
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CONOSCOPIC_CARD_BG.copy(alpha = 0.86f),
        border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
        modifier = modifier.testTag(CONOSCOPIC_MINERAL_BADGE_TEST_TAG)
    ) {
        Text(
            text = "${crystal.mineral.name} (${crystal.mineral.formula})  ·  ${crystal.system.label} ${crystal.pointGroup}",
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
                fontSize = 10.sp
            ),
            color = Color.White.copy(alpha = 0.92f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ConoscopicCrystalTelemetryHost(
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    modifier: Modifier = Modifier
) {
    val hudFrame = hudFrameState.value ?: return
    val crystal = remember(hudFrame.opticalState) {
        CrystalReverseEngineer.invert(hudFrame.opticalState)
    }
    val signSymbol = if (crystal.opticSign >= 0f) "+" else "−"
    val summary = buildString {
        append(crystal.system.harmonicRoleLabel)
        append("  ·  ")
        append(crystal.system.label)
        append(" ")
        append(crystal.pointGroup)
        append(" (")
        append(crystal.bravaisLattice)
        append(")  ·  n ")
        append("%.2f".format(crystal.nAlpha))
        append("–")
        append("%.2f".format(crystal.nGamma))
        append("  ·  2V ")
        append(crystal.opticAxialAngle2VDeg.roundToInt())
        append("° (")
        append(signSymbol)
        append(")")
        if (crystal.system == CrystalSystem.MONOCLINIC || crystal.system == CrystalSystem.TRICLINIC) {
            append("  ·  β ")
            append(crystal.lattice.betaDeg.roundToInt())
            append("°")
        }
        hudFrame.peakConsonanceLcm?.let { lcm ->
            append("  ·  LCM ")
            append(lcm)
        }
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CONOSCOPIC_CARD_BG,
        border = BorderStroke(1.dp, CONOSCOPIC_CARD_BORDER),
        modifier = modifier
    ) {
        Text(
            text = summary,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
                fontSize = 11.sp
            ),
            color = CONOSCOPIC_MUTED_TEXT,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .fillMaxWidth()
        )
    }
}

/**
 * Paired horizontal row card used in the 2x2 Quad layout (`Stage: Both` + `Music: Both` + `M&C: Separate`):
 * one slim header bar spanning the row, with the 2D Optics aperture strictly on the LEFT
 * and its matched 3D Crystal / Lattice / Specimen viewport strictly on the RIGHT.
 */
@Composable
private fun ConoscopicQuadRowCard(
    roleLabel: String,
    frameClock: State<Long>,
    evaluateState: ((Long) -> ConoscopicOpticalState)?,
    evaluateMutableState: ((Long) -> ConoscopicMutableOpticalState)?,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    effectiveScaleState: State<String>,
    preferences: ConoscopicVisualPreferences,
    isMelodyPanel: Boolean,
    isPlaying: Boolean,
    apertureTestTag: String,
    crystalTestTag: String,
    onTapStage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val modeRimColor = remember(effectiveScaleState.value) {
        mixTowardWhite(ringModeColor(effectiveScaleState.value), 0.25f)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF10131C),
        border = BorderStroke(1.dp, modeRimColor.copy(alpha = 0.42f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (preferences.showHud) {
                ConoscopicQuadRowHeaderHost(
                    roleLabel = roleLabel,
                    hudFrameState = hudFrameState,
                    isMelodyPanel = isMelodyPanel,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // LEFT: 2D Conoscopic Optics Aperture
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    ConoscopicApertureDisc(
                        frameClock = frameClock,
                        evaluateOpticalState = evaluateState,
                        evaluateMutableOpticalState = evaluateMutableState,
                        preferences = preferences,
                        effectiveScaleState = effectiveScaleState,
                        maxSize = 210.dp,
                        description = "$roleLabel conoscopic interference pattern. Tap to toggle readout.",
                        testTag = apertureTestTag,
                        onClick = onTapStage
                    )
                }
                // RIGHT: 3D Crystal / Lattice / Specimen Viewport
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CONOSCOPIC_APERTURE_BG,
                    border = BorderStroke(1.dp, modeRimColor.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onTapStage)
                            .testTag(crystalTestTag)
                            .semantics {
                                contentDescription = "$roleLabel crystal visualizer. Tap to toggle readout."
                                stateDescription = preferences.crystalStyle.label
                                role = Role.Button
                            }
                    ) {
                        if (preferences.crystalStyle == CrystalVisualStyle.SPECIMEN) {
                            val frame = hudFrameState.value
                            if (frame != null) {
                                val crystal = remember(frame.opticalState) {
                                    CrystalReverseEngineer.invert(frame.opticalState)
                                }
                                CrystalSpecimenViewport(
                                    crystal = crystal,
                                    hudFrame = frame,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            CrystalViewportCanvas(
                                frameClock = frameClock,
                                evaluateOpticalState = evaluateState,
                                evaluateMutableOpticalState = evaluateMutableState,
                                effectiveScaleState = effectiveScaleState,
                                crystalStyle = preferences.crystalStyle,
                                isPlaying = isPlaying,
                                hudFrameState = hudFrameState,
                                showIndicatrix = preferences.showCrystalIndicatrix,
                                showCutPlate = preferences.showCrystalCutPlate,
                                showOpticAxes = preferences.showCrystalOpticAxes,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConoscopicQuadRowHeaderHost(
    roleLabel: String,
    hudFrameState: State<ConoscopicHarmonicFrame?>,
    isMelodyPanel: Boolean,
    modifier: Modifier = Modifier
) {
    val hudFrame = hudFrameState.value ?: return
    val crystal = remember(hudFrame.opticalState) {
        CrystalReverseEngineer.invert(hudFrame.opticalState)
    }
    val primaryLine = hudFrame.hudLines.firstOrNull()
    val readoutText = buildString {
        if (isMelodyPanel) {
            if (primaryLine != null) {
                append(primaryLine.pitchLabel)
                append(" ")
                append(primaryLine.opticalFrequencyTHz.roundToInt())
                append("T")
            } else {
                append("Rest")
            }
        } else {
            append("2V ")
            append(hudFrame.opticAxialAngle2VDeg.roundToInt())
            append("° (")
            append(if (hudFrame.opticSign >= 0f) "+" else "−")
            append(")")
        }
        append(" · ")
        append(crystal.mineral.name)
    }

    Row(
        modifier = modifier.testTag(if (isMelodyPanel) CONOSCOPIC_HUD_TEST_TAG else "ConoscopicChordHud"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = roleLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    letterSpacing = 0.8.sp
                ),
                fontWeight = FontWeight.Bold,
                color = CONOSCOPIC_MUTED_TEXT
            )
            if (isMelodyPanel) {
                Text(
                    text = hudFrame.activeMelodyDegreeLabel ?: "—",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            } else {
                val roman = hudFrame.activeRomanDisplay
                if (roman != null) {
                    RomanNumeralText(
                        display = roman,
                        fontSize = 14.sp,
                        minFontSize = 10.sp,
                        color = Color.White
                    )
                } else {
                    Text(
                        text = "—",
                        style = MaterialTheme.typography.labelMedium,
                        color = CONOSCOPIC_MUTED_TEXT
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            hudFrame.hudLines.take(if (isMelodyPanel) 1 else 4).forEach { line ->
                val swatch = remember(line.linearR, line.linearG, line.linearB) {
                    linearRgbToSwatchColor(line.linearR, line.linearG, line.linearB)
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(swatch)
                )
            }
            Text(
                text = readoutText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum",
                    fontSize = 10.sp
                ),
                color = Color.White.copy(alpha = 0.90f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
