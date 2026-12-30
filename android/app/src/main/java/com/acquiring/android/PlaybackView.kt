package com.acquiring.android

import android.content.Context
import android.content.Intent
import android.content.ActivityNotFoundException
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.TextAlign

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.room.Room
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.*
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt


private const val ROOT_INTERVAL_PREVIEW_DURATION_MS = 450

private val PLAYBACK_ROW_LABEL_WIDTH = 44.dp
private val PLAYBACK_ROW_LABEL_GAP = 6.dp
private val PLAYBACK_TIMELINE_STAGE = Color(0xFF161920)
private val PLAYBACK_TIMELINE_DARK_INK = Color(0xFF111318)

// The full-playback card stack. Every row keeps its height whether or not it currently has
// cards, so the stack never shifts under the reader.
private val PLAYBACK_CARD_STACK_TOP_INSET = 8.dp
private val PLAYBACK_CARD_ROW_SPACING = 8.dp

private fun chordLabelColorOnTimeline(tileColor: Color, tileAlpha: Float): Color {
    // Composite the translucent chord tile over the dark timeline stage before
    // checking perceptual luminance so bright tints (Phrygian yellow, Lydian green)
    // switch to dark ink automatically.
    val r = tileColor.red * tileAlpha + PLAYBACK_TIMELINE_STAGE.red * (1f - tileAlpha)
    val g = tileColor.green * tileAlpha + PLAYBACK_TIMELINE_STAGE.green * (1f - tileAlpha)
    val b = tileColor.blue * tileAlpha + PLAYBACK_TIMELINE_STAGE.blue * (1f - tileAlpha)
    val luminance = 0.299f * r + 0.587f * g + 0.114f * b
    return if (luminance > 0.58f) PLAYBACK_TIMELINE_DARK_INK else Color.White
}

private fun sectionBeatsPerBar(section: ExtractedSection): Int {
    val meters = section.metadata?.get("meters") as? JsonArray ?: return 4
    val first = meters.firstOrNull() as? JsonObject ?: return 4
    val numBeats = (first["numBeats"] as? JsonPrimitive)?.intOrNull ?: 4
    return numBeats.coerceIn(2, 12)
}
private val PLAYBACK_MELODY_ROW_HEIGHT = PLAYBACK_MELODY_INTERVAL_CARD_HEIGHT
private val PLAYBACK_CHORD_ROW_HEIGHT = 60.dp
private val PLAYBACK_CHORD_TONE_ROW_HEIGHT = 54.dp
private val PLAYBACK_MIX_RING_LABELS = listOf("Chord", "Melody")
private val PLAYBACK_SCALE_CAMEL_CASE_REGEX = Regex("([a-z])([A-Z])")
/** Row caption in the playback's left gutter. Pass a blank label to hold the space only. */
@Composable
private fun PlaybackRowLabel(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(PLAYBACK_ROW_LABEL_WIDTH)
            .fillMaxHeight(),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2
        )
    }
}

internal fun ringModeColor(scale: String): Color = when (scale) {
    "major", "ionian" -> Color(0xFFFF0000)
    "dorian" -> Color(0xFFFFB014)
    "phrygian", "phrygianDominant" -> Color(0xFFEFE600)
    "lydian" -> Color(0xFF00D300)
    "mixolydian" -> Color(0xFF4800FF)
    "minor", "aeolian", "harmonicMinor" -> Color(0xFFB800E5)
    "locrian" -> Color(0xFFFF00CB)
    else -> Color(0xFFE6E1E5)
}

internal fun playbackLaneTint(scale: String): Color =
    mixTowardWhite(ringModeColor(scale), 0.3f)

internal fun mixTowardWhite(color: Color, mix: Float): Color {
    fun ch(c: Float) = c + (1f - c) * mix
    return Color(red = ch(color.red), green = ch(color.green), blue = ch(color.blue))
}

private data class PlaybackTimelineChordVisual(
    val beat: Double,
    val duration: Double,
    val display: RomanNumeralDisplay?
)

private data class ConoscopicChordHudKey(
    val sectionData: ConoscopicSectionData,
    val chord: ConoscopicChordSnapshot?,
    val key: KeyInfo,
    val arpToneIndex: Int,
    val globalTranspose: Int,
    val isSimpleMode: Boolean,
    val useRelativeIonianContext: Boolean,
    val melodyChordBalance: Float,
    val arpeggiateCycles: Double,
    val preferences: ConoscopicVisualPreferences
)

internal data class PlaybackArpeggioOption(val label: String, val cyclesPerBeat: Double)

internal val PLAYBACK_ARPEGGIO_OPTIONS = listOf(
    PlaybackArpeggioOption("1/4", 0.25),
    PlaybackArpeggioOption("1/3", 1.0 / 3.0),
    PlaybackArpeggioOption("1/2", 0.5),
    PlaybackArpeggioOption("off", 0.0),
    PlaybackArpeggioOption("1", 1.0),
    PlaybackArpeggioOption("2", 2.0),
    PlaybackArpeggioOption("3", 3.0),
    PlaybackArpeggioOption("4", 4.0)
)
internal const val DEFAULT_PLAYBACK_ARPEGGIO_OPTION_INDEX = 3
internal const val SECTION_PLAY_THROUGH_KEY = "section-play-through"

internal fun steppedPlaybackBeat(
    current: Double,
    delta: Double,
    start: Double,
    end: Double
): Double = (current + delta).coerceIn(start, end)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PlaybackTab(
    section: ExtractedSection,
    facts: SectionPlaybackFacts,
    isSimpleMode: Boolean,
    onSimpleModeChange: (Boolean) -> Unit,
    useRelativeIonianContext: Boolean,
    /** Lock in Major's song-wide reference; null falls back to this section's opening key. */
    songIonianKey: KeyInfo? = null,
    currentWaveform: AudioEngine.Waveform,
    onWaveformChange: (AudioEngine.Waveform) -> Unit,
    onKeyDisplayChange: (PlaybackKeyDisplay?) -> Unit,
    globalTranspose: Int,
    tempoPercent: Float,
    onTempoPercentChange: (Float) -> Unit,
    arpeggioOptionIndex: Int,
    onArpeggioOptionIndexChange: (Int) -> Unit,
    onSingingTargetsRequested: (SingingTargetRequest) -> Unit,
    octaveOffset: Int,
    sessionKey: String,
    persistentPitchSource: PitchSource,
    modifier: Modifier = Modifier,
    onTransportActions: (Boolean, Boolean, () -> Unit, () -> Unit) -> Unit = { _, _, _, _ -> },
    onPersistentPracticeActions: (Boolean, () -> Unit, () -> Unit) -> Unit = { _, _, _ -> },
    initialPassage: Pair<Double,Double>? = null,
    playOnceKey: String? = null,
    autoStart: Boolean = false,
    onSectionComplete: (String) -> Unit = {},
    onHomeReferenceActions: (() -> Unit, () -> Unit) -> Unit = { _, _ -> },
    onHomeDroneActions: (() -> Unit, () -> Unit) -> Unit = { _, _ -> },
    rootDegreeCue: PlaybackRootDegreeCue = PlaybackRootDegreeCue.OFF,
    onRootDegreeCueChange: (PlaybackRootDegreeCue) -> Unit = {},
    voiceVolume: Float = DEFAULT_PLAYBACK_VOICE_VOLUME,
    loopSection: Boolean = DEFAULT_LOOP_SECTION,
    melodyChordBalance: Float = DEFAULT_MELODY_CHORD_BALANCE,
    onMelodyChordBalanceChange: (Float) -> Unit = {},
    onSectionFinished: () -> Unit = {},
    onAutoStartConsumed: () -> Unit = {},
    sectionContinuation: List<QueuedSection> = emptyList(),
    onEnginePerformance: (String) -> Unit = {},
    playbackUiPage: PlaybackUiPage = PlaybackUiPage.STANDARD
) {
    val exclusivePersistentPitchSource = persistentPitchSource as? ExclusivePitchSource
        ?: error("PlaybackTab requires an exclusive persistent pitch source")
    val baseBpm = facts.baseBpm

    // AudioEngine applies the manual transpose itself, so only the singing
    // octave shift is added to preview MIDI. Song playback is never shifted.
    fun tessituraPreviewMidi(audioNote: Int): Int =
        audioNote + singingOctaveSemitones(octaveOffset)

    // A root-motion preview is two notes heard as one interval, so both take
    // the same singing-octave shift.
    fun tessituraIntervalShiftSemitones(previousAudioNote: Int, currentAudioNote: Int): Int =
        singingOctaveSemitones(octaveOffset)
    val rootPulsesEnabled = rootDegreeCue.pulsesRoots
    val effectiveArpeggioIndex = if (rootPulsesEnabled) {
        DEFAULT_PLAYBACK_ARPEGGIO_OPTION_INDEX
    } else {
        arpeggioOptionIndex
    }
    val arpeggiateCycles = PLAYBACK_ARPEGGIO_OPTIONS[effectiveArpeggioIndex].cyclesPerBeat
    val bpm = (baseBpm * tempoPercent / 100f).toDouble()
    val melody = facts.melody
    val sectionKeys = remember(section) { section.getKeys() }
    val activeEventIndex = remember(section, melody) {
        PlaybackActiveEventIndex(section, melody)
    }

    val melodyVolume = melodyChordBalance
    val chordVolume = 1f - melodyChordBalance
    var inertiaJob by remember { mutableStateOf<Job?>(null) }
    var inertiaGeneration by remember { mutableStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var wasPlayingBeforeScrub by remember { mutableStateOf(false) }
    // Not keyed on the section: the timeline drag detector outlives a section change
    // whose endBeat matches, and a fresh state here left it writing the old one while
    // the timeline drew this one (a frozen drag, then a jump on release). The
    // timeline effect below resets the beat for each new section instead.
    var scrubBeat by remember { mutableStateOf(1.0) }
    var intervalPreviewJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    val endBeat = facts.endBeat
    val timeline = facts.timeline
    val playbackConfig = PlaybackConfig(
        bpm = bpm,
        transpose = globalTranspose,
        waveform = currentWaveform,
        chordMode = if (isSimpleMode) PlaybackChordMode.ROOT_ONLY else PlaybackChordMode.FULL,
        melodyGain = melodyVolume,
        chordGain = chordVolume,
        arpeggiateCycles = arpeggiateCycles,
        rootDegreeCue = rootDegreeCue,
        useRelativeIonianContext = useRelativeIonianContext,
        voiceVolume = voiceVolume
    )
    // Configuring here keeps the engine built before the timeline effect loads it.
    LaunchedEffect(playbackConfig) {
        PlaybackController.configure(playbackConfig)
    }
    // Beat samples stay off the composition clock. Publishing one into this
    // screen rebuilt it about every 40 ms, so the timeline moved at ~25 Hz
    // while the display kept vsyncing at 120 Hz.
    val playhead = remember { PlaybackPlayhead() }
    val frameClock = remember { mutableStateOf(0L) }
    val trackedBeat = remember { mutableStateOf(PlaybackController.state.value.beat) }
    val visualInputs = remember { PlaybackVisualInputs() }
    var playbackState by remember { mutableStateOf(PlaybackController.state.value) }
    SideEffect {
        playhead.beatsPerSecond = if (bpm > 0.0) bpm / 60.0 else 0.0
    }
    val isPlaying = playbackState.phase == PlaybackPhase.BUFFERING ||
        playbackState.phase == PlaybackPhase.PLAYING
    val currentBeat = if (isScrubbing) {
        scrubBeat
    } else {
        playbackState.beat.coerceIn(1.0, endBeat)
    }
    // Timeline gesture detectors live inside pointerInput(endBeat), so they are not
    // recreated for every played-frame state update. Keep the rapidly changing
    // transport values behind stable State objects instead of capturing the values
    // from the composition that created the gesture coroutine.
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestBpm by rememberUpdatedState(bpm)
    val playbackLifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var isLifecycleStarted by remember(playbackLifecycleOwner) {
        mutableStateOf(
            playbackLifecycleOwner.lifecycle.currentState.isAtLeast(
                androidx.lifecycle.Lifecycle.State.STARTED
            )
        )
    }
    val isConoscopicPage = playbackUiPage == PlaybackUiPage.CONOSCOPIC
    var conoscopicFreqModeName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(ConoscopicFrequencyMode.OCTAVE_FOLDED.name)
    }
    var conoscopicColorSchemeName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(ConoscopicColorScheme.CONSONANCE.name)
    }
    var conoscopicCompensatorName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(ConoscopicCompensator.TENTH_WAVE.name)
    }
    var conoscopicParallelPolars by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }
    var conoscopicIncludeMelody by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(true)
    }
    var conoscopicMusicSourceName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(ConoscopicMusicSource.BOTH.name)
    }
    var conoscopicSplitChordAndMelody by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(true)
    }
    var conoscopicShowCrosshairs by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(true)
    }
    var conoscopicShowHud by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(true)
    }
    var conoscopicCrispDiscreteBands by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(true)
    }
    var conoscopicStageModeName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(ConoscopicStageMode.OPTICS.name)
    }
    var conoscopicCrystalStyleName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(CrystalVisualStyle.GEM_3D.name)
    }
    var conoscopicShowCrystalIndicatrix by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }
    var conoscopicShowCrystalCutPlate by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }
    var conoscopicShowCrystalOpticAxes by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }
    val conoscopicPreferences = remember(
        conoscopicFreqModeName,
        conoscopicColorSchemeName,
        conoscopicCompensatorName,
        conoscopicParallelPolars,
        conoscopicMusicSourceName,
        conoscopicIncludeMelody,
        conoscopicSplitChordAndMelody,
        conoscopicShowCrosshairs,
        conoscopicShowHud,
        conoscopicCrispDiscreteBands,
        conoscopicStageModeName,
        conoscopicCrystalStyleName,
        conoscopicShowCrystalIndicatrix,
        conoscopicShowCrystalCutPlate,
        conoscopicShowCrystalOpticAxes
    ) {
        ConoscopicVisualPreferences(
            frequencyMode = ConoscopicFrequencyMode.entries.firstOrNull { it.name == conoscopicFreqModeName }
                ?: ConoscopicFrequencyMode.OCTAVE_FOLDED,
            colorScheme = ConoscopicColorScheme.entries.firstOrNull { it.name == conoscopicColorSchemeName }
                ?: ConoscopicColorScheme.CONSONANCE,
            compensator = ConoscopicCompensator.entries.firstOrNull { it.name == conoscopicCompensatorName }
                ?: ConoscopicCompensator.TENTH_WAVE,
            parallelPolars = conoscopicParallelPolars,
            musicSource = ConoscopicMusicSource.entries.firstOrNull { it.name == conoscopicMusicSourceName }
                ?: ConoscopicMusicSource.BOTH,
            includeMelody = conoscopicIncludeMelody,
            splitChordAndMelody = conoscopicSplitChordAndMelody,
            showCrosshairs = conoscopicShowCrosshairs,
            showHud = conoscopicShowHud,
            crispDiscreteBands = conoscopicCrispDiscreteBands,
            stageMode = ConoscopicStageMode.entries.firstOrNull { it.name == conoscopicStageModeName }
                ?: ConoscopicStageMode.OPTICS,
            crystalStyle = CrystalVisualStyle.entries.firstOrNull { it.name == conoscopicCrystalStyleName }
                ?: CrystalVisualStyle.GEM_3D,
            showCrystalIndicatrix = conoscopicShowCrystalIndicatrix,
            showCrystalCutPlate = conoscopicShowCrystalCutPlate,
            showCrystalOpticAxes = conoscopicShowCrystalOpticAxes
        )
    }
    val conoscopicSectionData = remember(section, melody, songIonianKey, isConoscopicPage) {
        if (isConoscopicPage) {
            ConoscopicHarmonicMapper.buildSectionData(section, melody, songIonianKey)
        } else {
            null
        }
    }
    val conoscopicSmoother = remember { ConoscopicStateSmoother() }
    val conoscopicChordSmoother = remember { ConoscopicStateSmoother() }
    val conoscopicMelodySmoother = remember { ConoscopicStateSmoother() }
    LaunchedEffect(sessionKey, isConoscopicPage, conoscopicSplitChordAndMelody, conoscopicMusicSourceName) {
        if (isConoscopicPage) {
            conoscopicSmoother.reset()
            conoscopicChordSmoother.reset()
            conoscopicMelodySmoother.reset()
        }
    }

    // Active playback/scrub frame clock: intentionally never reads trackedBeat.value so note
    // changes never recompose PlaybackTab or restart the withFrameNanos loop.
    LaunchedEffect(
        isLifecycleStarted,
        isConoscopicPage,
        isPlaying,
        isScrubbing,
        isSimpleMode
    ) {
        if (!isLifecycleStarted) return@LaunchedEffect
        val shouldRunClock = if (isConoscopicPage) {
            isPlaying || isScrubbing
        } else {
            isPlaying && !isSimpleMode
        }
        if (!shouldRunClock) return@LaunchedEffect
        while (isActive) {
            withFrameNanos { frameClock.value = it }
        }
    }

    // Paused conoscopic settle loop: observes trackedBeat via snapshotFlow only while paused,
    // settling smoothly after a seek/control change and then halting cleanly at 0% CPU.
    LaunchedEffect(
        isLifecycleStarted,
        isConoscopicPage,
        isPlaying,
        isScrubbing,
        conoscopicSectionData,
        globalTranspose,
        isSimpleMode,
        useRelativeIonianContext,
        melodyChordBalance,
        arpeggiateCycles,
        conoscopicPreferences,
        sessionKey,
        endBeat
    ) {
        if (!isLifecycleStarted || !isConoscopicPage || isPlaying || isScrubbing) {
            return@LaunchedEffect
        }
        val sectionData = conoscopicSectionData ?: return@LaunchedEffect
        snapshotFlow { trackedBeat.value.coerceIn(1.0, endBeat) }.collectLatest { pausedBeat ->
            val chordTarget = if (conoscopicPreferences.needsChordEvaluator) {
                ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                    sectionData = sectionData,
                    beat = pausedBeat,
                    globalTranspose = globalTranspose,
                    isSimpleMode = isSimpleMode,
                    useRelativeIonianContext = useRelativeIonianContext,
                    melodyChordBalance = melodyChordBalance,
                    preferences = conoscopicPreferences,
                    isPlaying = false,
                    arpeggiateCycles = arpeggiateCycles
                ).opticalState
            } else {
                null
            }
            val melodyTarget = if (conoscopicPreferences.needsMelodyEvaluator) {
                ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
                    sectionData = sectionData,
                    beat = pausedBeat,
                    globalTranspose = globalTranspose,
                    useRelativeIonianContext = useRelativeIonianContext,
                    preferences = conoscopicPreferences,
                    isPlaying = false,
                    arpeggiateCycles = arpeggiateCycles
                ).opticalState
            } else {
                null
            }
            val combinedTarget = if (conoscopicPreferences.needsCombinedEvaluator) {
                ConoscopicHarmonicMapper.targetFrameAtBeat(
                    sectionData = sectionData,
                    beat = pausedBeat,
                    globalTranspose = globalTranspose,
                    isSimpleMode = isSimpleMode,
                    useRelativeIonianContext = useRelativeIonianContext,
                    melodyChordBalance = melodyChordBalance,
                    preferences = conoscopicPreferences,
                    isPlaying = false,
                    arpeggiateCycles = arpeggiateCycles
                ).opticalState
            } else {
                null
            }
            var frames = 0
            while (isActive && frames < 60) {
                withFrameNanos { frameClock.value = it }
                frames++
                val settling =
                    (chordTarget != null && conoscopicChordSmoother.isSettling(chordTarget)) ||
                        (melodyTarget != null && conoscopicMelodySmoother.isSettling(melodyTarget)) ||
                        (combinedTarget != null && conoscopicSmoother.isSettling(combinedTarget))
                if (!settling) break
            }
        }
    }
    // Timeline motion tracking (keeps window refresh rate at OS default 60 Hz for battery).
    val frameRateContext = androidx.compose.ui.platform.LocalContext.current
    val timelineAnimating = isLifecycleStarted &&
        (isPlaying || isScrubbing) &&
        (!isSimpleMode || isConoscopicPage)
    LaunchedEffect(frameRateContext, timelineAnimating) {
        PlaybackFrameRate.setTimelineAnimating(frameRateContext, timelineAnimating)
    }
    DisposableEffect(frameRateContext) {
        onDispose { PlaybackFrameRate.setTimelineAnimating(frameRateContext, false) }
    }

    val pixelsPerBeat = 60f
    val chordLaneHeight = 40.dp
    val melodyLaneHeight = 88.dp

    fun playbackBeat(): Double = if (isScrubbing) {
        scrubBeat
    } else {
        playhead.project().coerceIn(1.0, endBeat)
    }

    fun cancelInertia() {
        inertiaGeneration++
        inertiaJob?.cancel()
        inertiaJob = null
    }

    fun updatePlaybackBeat(beat: Double) {
        val boundedBeat = beat.coerceIn(1.0, endBeat)
        if (isScrubbing) {
            scrubBeat = boundedBeat
        } else {
            PlaybackController.seek(boundedBeat, resume = latestIsPlaying)
        }
    }

    fun beginScrubbing() {
        cancelInertia()
        if (isScrubbing) return
        wasPlayingBeforeScrub = PlaybackController.pauseForScrub()
        scrubBeat = playbackBeat()
        isScrubbing = true
        intervalPreviewJob?.cancel()
        AudioEngine.stopPreviewPlayback()
    }

    fun scrubTo(beat: Double) {
        beginScrubbing()
        scrubBeat = beat.coerceIn(1.0, endBeat)
    }

    fun finishScrubbing() {
        if (!isScrubbing) return
        val targetBeat = scrubBeat
        val shouldResume = wasPlayingBeforeScrub && latestBpm > 0.0
        isScrubbing = false
        wasPlayingBeforeScrub = false
        PlaybackController.seek(targetBeat, resume = shouldResume)
    }

    val playbackOwner = remember { Any() }
    val latestPauseVisiblePlayback by rememberUpdatedState {
        cancelInertia()
        intervalPreviewJob?.cancel()
        intervalPreviewJob = null
        AudioEngine.stopPreviewPlayback()
        val retainedScrubBeat = if (isScrubbing) {
            scrubBeat.also {
                isScrubbing = false
                wasPlayingBeforeScrub = false
            }
        } else {
            null
        }
        PlaybackController.detachPlayback(playbackOwner, retainedScrubBeat)
    }

    // With background playback on, leaving the foreground (minimize, lock, a system
    // dialog) keeps a playing transport running under the media service. Scrubbing
    // still takes the normal pause so the retained scrub position is applied.
    val latestHostInactive by rememberUpdatedState {
        if (PlaybackController.keepsPlayingInBackground() && !isScrubbing) {
            cancelInertia()
            intervalPreviewJob?.cancel()
            intervalPreviewJob = null
            AudioEngine.stopPreviewPlayback()
        } else {
            latestPauseVisiblePlayback()
        }
    }

    DisposableEffect(playbackLifecycleOwner, playbackOwner) {
        if (playbackLifecycleOwner.lifecycle.currentState.isAtLeast(
                androidx.lifecycle.Lifecycle.State.RESUMED
            )
        ) {
            PlaybackController.attachPlayback(playbackOwner)
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                // addObserver() replays ON_START for a screen that is already visible.
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    isLifecycleStarted = true
                    PlaybackController.setPlayheadVisible(true)
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME ->
                    PlaybackController.attachPlayback(playbackOwner)
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> latestHostInactive()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    isLifecycleStarted = false
                    PlaybackController.setPlayheadVisible(false)
                    latestHostInactive()
                }
                else -> Unit
            }
        }
        playbackLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            playbackLifecycleOwner.lifecycle.removeObserver(observer)
            PlaybackController.setPlayheadVisible(false)
            // The screen is being torn down. If the whole app is already out of the
            // foreground (or its activity is being recreated) background playback
            // keeps going; leaving the Playback screen inside the app still pauses.
            val appStillVisible = playbackLifecycleOwner.lifecycle.currentState.isAtLeast(
                androidx.lifecycle.Lifecycle.State.RESUMED
            )
            if (appStillVisible || !PlaybackController.keepsPlayingInBackground()) {
                latestPauseVisiblePlayback()
            }
        }
    }

    fun skipBack(seconds: Double) {
        cancelInertia()
        if (isScrubbing || bpm <= 0.0) return
        intervalPreviewJob?.cancel()
        AudioEngine.stopPreviewPlayback()
        val beatsToSkip = seconds * (bpm / 60.0)
        PlaybackController.seek(playbackBeat() - beatsToSkip, resume = isPlaying)
    }

    val latestSectionComplete by rememberUpdatedState(onSectionComplete)
    val latestSectionFinished by rememberUpdatedState(onSectionFinished)
    val latestLoopSection by rememberUpdatedState(loopSection)
    val latestAutoStartConsumed by rememberUpdatedState(onAutoStartConsumed)
    val playbackCompletionKey = playOnceKey ?: if (loopSection) null else SECTION_PLAY_THROUGH_KEY
    var consumedCompletionRevision by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(playbackState.phase, playbackState.transportRevision, playbackState.completionKey) {
        if (playbackState.phase != PlaybackPhase.COMPLETED) return@LaunchedEffect
        if (!PlaybackController.isCurrentCompletion(playbackState)) return@LaunchedEffect
        if (consumedCompletionRevision == playbackState.transportRevision) return@LaunchedEffect
        consumedCompletionRevision = playbackState.transportRevision
        val completedKey = playbackState.completionKey
        if (playOnceKey != null && completedKey == playOnceKey) {
            latestSectionComplete(playOnceKey)
        } else if (!latestLoopSection && completedKey == SECTION_PLAY_THROUGH_KEY) {
            latestSectionFinished()
        }
    }
    // Keyed on the phase too: a section handoff seen while buffering or paused (a
    // focus loss, a resume right at the boundary) must still be followed once the
    // audio plays. Keyed on the id alone, that one missed edge left the screen on
    // the old section with its playhead pinned at the end while the next one played.
    LaunchedEffect(playbackState.performanceId, playbackState.phase) {
        val id = playbackState.performanceId ?: return@LaunchedEffect
        if (latestLoopSection || playOnceKey != null) return@LaunchedEffect
        if (playbackState.phase != PlaybackPhase.PLAYING) return@LaunchedEffect
        if (id == sessionKey) return@LaunchedEffect
        onEnginePerformance(id)
    }
    var loadedPassage by remember { mutableStateOf<Triple<PlaybackTimeline, String, String?>?>(null) }
    LaunchedEffect(timeline, sessionKey, playOnceKey, loopSection) {
        cancelInertia()
        intervalPreviewJob?.cancel()
        AudioEngine.stopPreviewPlayback()
        // Switching sections carries the transport across: a section that was sounding
        // keeps sounding from the top of the new one, and a paused section arrives
        // paused. The engine's requested state is the one to copy — the published phase
        // trails the command queue, so a section swap right after a play/pause tap would
        // otherwise carry the state the user just left behind. A scrub that is holding
        // playback counts as playing; it is a pause the user never asked for.
        val samePassage = loadedPassage?.let { (loadedTimeline, loadedSession, loadedOnce) ->
            loadedTimeline === timeline && loadedSession == sessionKey && loadedOnce == playOnceKey
        } == true
        val resumeBeat = if (samePassage) playbackBeat() else null
        loadedPassage = Triple(timeline, sessionKey, playOnceKey)
        val continuePlaying = PlaybackController.isPlaybackRequested || wasPlayingBeforeScrub
        isScrubbing = false
        wasPlayingBeforeScrub = false
        scrubBeat = resumeBeat ?: timeline.startBeat
        // Read this before consuming the one-shot. Song-mode section changes set it
        // because completion has already cleared the engine's playback request.
        val startNow = autoStart
        val resume = continuePlaying || startNow
        val restarted = PlaybackController.load(
            identity = playOnceKey ?: sessionKey,
            newTimeline = timeline.copy(completionKey = playbackCompletionKey),
            continuePlaying = resume
        )
        if (restarted && resumeBeat != null) {
            PlaybackController.seek(resumeBeat.coerceIn(timeline.startBeat, timeline.endBeat), resume = resume)
        } else if (restarted && resumeBeat == null && !startNow) {
            initialPassage?.let { PlaybackController.seek(it.first.coerceIn(timeline.startBeat, timeline.endBeat), resume = false) }
        }
        if (startNow) latestAutoStartConsumed()
        PlaybackController.setSectionContinuation(
            sessionKey,
            if (loopSection || playOnceKey != null) emptyList() else sectionContinuation
        )
    }
    LaunchedEffect(sessionKey, sectionContinuation, loopSection, playOnceKey) {
        PlaybackController.setSectionContinuation(
            sessionKey,
            if (loopSection || playOnceKey != null) emptyList() else sectionContinuation
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            // Card previews are tied to the cards on screen.
            intervalPreviewJob?.cancel()
            AudioEngine.stopPreviewPlayback()
        }
    }

    val ionianSourceKey = remember(sectionKeys) { sectionKeys.keyAtBeat(1.0) }
    val ionianContextKey = remember(ionianSourceKey, songIonianKey) {
        songIonianKey ?: relativeIonianKey(ionianSourceKey)
    }
    val timelineMelodyVisuals = remember(
        melody,
        sectionKeys,
        useRelativeIonianContext,
        ionianContextKey
    ) {
        melody.mapNotNull { note ->
            if (note.isRest) {
                null
            } else {
                val rawStaffDegree = MusicTheory.getRawDegree(note.sd) + note.octave * 7
                val sourceKey = sectionKeys.keyAtBeat(note.beat)
                val resolvedPitch = MusicTheory.resolveScaleDegreePitch(
                    sd = note.sd,
                    relativeOctave = note.octave,
                    key = sourceKey
                )
                MelodyTimelinePitchVisual(
                    beat = note.beat,
                    duration = note.duration,
                    staffDegree = if (useRelativeIonianContext) {
                        ionianContextStaffDegree(
                            note.sd,
                            note.octave,
                            sourceKey,
                            ionianContextKey
                        ) ?: rawStaffDegree
                    } else {
                        rawStaffDegree
                    },
                    sourceMidi = resolvedPitch?.let { pitch ->
                        if (useRelativeIonianContext) {
                            ionianContextPreviewAudioNote(pitch, ionianContextKey)
                                ?: pitch.toAudioNoteNumber()
                        } else {
                            pitch.toAudioNoteNumber()
                        }
                    }
                )
            }
        }
    }
    val timelineMelodyPitchRuns = remember(timelineMelodyVisuals) {
        buildMelodyTimelinePitchRuns(timelineMelodyVisuals)
    }
    val timelineMelodyPitchRunsById = remember(timelineMelodyPitchRuns) {
        timelineMelodyPitchRuns.associateBy(MelodyTimelinePitchRun::id)
    }
    SideEffect {
        visualInputs.keys = sectionKeys
        visualInputs.index = activeEventIndex
        visualInputs.runs = timelineMelodyPitchRuns
        visualInputs.endBeat = endBeat
    }
    LaunchedEffect(playhead) {
        var lastIdentity: PlaybackVisualIdentity? = null
        PlaybackController.state.collect { next ->
            val playing = next.phase == PlaybackPhase.BUFFERING ||
                next.phase == PlaybackPhase.PLAYING
            playhead.sample(next.beat, playing)
            val identity = visualInputs.identityAt(next.beat)
            val previous = playbackState
            val previousIdentity = lastIdentity
            val structural = previous.phase != next.phase ||
                previous.error != next.error ||
                previous.completionKey != next.completionKey ||
                previous.performanceId != next.performanceId ||
                previous.transportRevision != next.transportRevision
            val chordOrKeyChanged = identity == null || previousIdentity == null ||
                identity.chordId != previousIdentity.chordId ||
                identity.keyBeat != previousIdentity.keyBeat ||
                identity.keyHash != previousIdentity.keyHash
            val noteChanged = identity == null || previousIdentity == null ||
                identity.noteId != previousIdentity.noteId ||
                identity.runId != previousIdentity.runId
            // A melody-note change used to publish playbackState, and this screen
            // rebuilds when that state changes. That rebuild is the hitch at each note.
            if (!playing || structural || chordOrKeyChanged) {
                playbackState = next
            }
            if (!playing || noteChanged || chordOrKeyChanged) {
                val limit = visualInputs.endBeat.coerceAtLeast(1.0)
                val bounded = next.beat.coerceIn(1.0, limit)
                if (trackedBeat.value != bounded) trackedBeat.value = bounded
            }
            lastIdentity = identity
        }
    }
    val timelineChordVisuals = remember(
        section.chords,
        sectionKeys,
        useRelativeIonianContext,
        ionianContextKey,
        isConoscopicPage
    ) {
        if (isConoscopicPage) {
            emptyList()
        } else {
            section.chords.map { chord ->
                val beat = normalizePlaybackBeat(
                    (chord["beat"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                )
                val duration = (chord["duration"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                val isRest = (chord["isRest"] as? JsonPrimitive)?.booleanOrNull == true ||
                    (chord["rest"] as? JsonPrimitive)?.booleanOrNull == true
                val display = if (isRest) {
                    null
                } else {
                    val chordKey = sectionKeys.keyAtBeat(beat)
                    val symbol = if (useRelativeIonianContext) {
                        ChordInterpreter.getRelativeIonianRomanSymbol(
                            chord,
                            chordKey,
                            ionianContextKey
                        )
                    } else {
                        ChordInterpreter.getRomanSymbol(chord, chordKey)
                    }
                    RomanNumeralDisplay.fromChord(symbol, chord["borrowed"])
                }
                PlaybackTimelineChordVisual(beat, duration, display)
            }
        }
    }
    val activeKey = remember(sectionKeys, currentBeat) {
        sectionKeys.keyAtBeat(currentBeat)
    }
    val homeReference = remember(activeKey) { playbackHomeReference(activeKey) }
    val currentChord = remember(activeEventIndex, currentBeat) {
        activeEventIndex.chordAtBeat(currentBeat)
    }
    val chordRootIntervalState = remember(activeEventIndex, currentChord, isSimpleMode) {
        if (!isSimpleMode || currentChord == null) null
        else activeEventIndex.resolveChordRootIntervalState(
            normalizePlaybackBeat((currentChord["beat"] as? JsonPrimitive)?.doubleOrNull ?: 1.0)
        )
    }
    val currentRootDegreeLabel = remember(
        chordRootIntervalState,
        useRelativeIonianContext,
        ionianContextKey
    ) {
        chordRootIntervalState?.let { state ->
            if (useRelativeIonianContext) {
                ionianContextDegreeLabel(state.current.pitch, ionianContextKey)
            } else {
                state.currentDegreeLabel
            }
        }.orEmpty()
    }
    val currentRootPreviewAudioNote = remember(
        chordRootIntervalState,
        useRelativeIonianContext,
        ionianContextKey
    ) {
        chordRootIntervalState?.currentIntervalPitch?.let { pitch ->
            if (useRelativeIonianContext) {
                ionianContextPreviewAudioNote(pitch, ionianContextKey)
                    ?: pitch.toAudioNoteNumber()
            } else {
                pitch.toAudioNoteNumber()
            }
        } ?: 0
    }
    val soundingChord = remember(currentChord) {
        currentChord?.takeUnless { chord ->
            (chord["isRest"] as? JsonPrimitive)?.booleanOrNull == true ||
                (chord["rest"] as? JsonPrimitive)?.booleanOrNull == true
        }
    }
    val chordInterpretationCache = remember(section) {
        HashMap<Pair<JsonObject, KeyInfo>, ChordInterpretation>()
    }
    val chordSpelledRootCache = remember(section) {
        HashMap<Pair<JsonObject, KeyInfo>, SpelledPitch?>()
    }
    val currentChordInterpretation = remember(
        soundingChord,
        activeKey,
        chordInterpretationCache,
        isConoscopicPage
    ) {
        if (isConoscopicPage) {
            null
        } else {
            soundingChord?.let { chord ->
                chordInterpretationCache.getOrPut(chord to activeKey) {
                    ChordInterpreter.interpret(chord, activeKey)
                }
            }
        }
    }
    val currentChordSpelledRoot = remember(
        soundingChord,
        activeKey,
        chordSpelledRootCache,
        isConoscopicPage
    ) {
        if (isConoscopicPage) {
            null
        } else {
            soundingChord?.let { chord ->
                chordSpelledRootCache.getOrPut(chord to activeKey) {
                    ChordInterpreter.resolveChordRoot(chord, activeKey)?.pitch
                }
            }
        }
    }
    val currentChordToneTargets = remember(
        currentChordInterpretation,
        currentChordSpelledRoot,
        useRelativeIonianContext,
        ionianContextKey
    ) {
        val interpretation = currentChordInterpretation ?: return@remember emptyList()
        val notes = interpretation.midi
        if (interpretation.rootMidi == null) return@remember emptyList()
        val spelledRoot = currentChordSpelledRoot
        notes.mapIndexed { index, note ->
            val previewNote = if (useRelativeIonianContext) {
                (spelledRoot?.let { ionianContextPreviewAudioNote(note, it, ionianContextKey) }
                    ?: ionianContextPreviewAudioNote(note, ionianContextKey)) ?: note
            } else {
                note
            }
            PlaybackPitchCardTarget(
                sourceMidi = previewNote,
                label = interpretation.toneLabels[index]
            )
        }
    }
    val currentMelodyNote = remember(activeEventIndex, currentBeat) {
        activeEventIndex.melodyNoteAtBeat(currentBeat)
    }
    val currentMelodyPitch = remember(section, currentMelodyNote) {
        currentMelodyNote
            ?.takeIf { note -> !note.isRest && note.duration > 0.0 }
            ?.let { note ->
                MusicTheory.resolveScaleDegreePitch(
                    sd = note.sd,
                    relativeOctave = note.octave,
                    key = section.getKeyAtBeat(normalizePlaybackBeat(note.beat))
                )
            }
    }
    val melodyCurrentTargetLabel = remember(
        currentMelodyPitch,
        currentMelodyNote,
        section,
        useRelativeIonianContext,
        ionianContextKey
    ) {
        currentMelodyPitch?.let { pitch ->
            if (useRelativeIonianContext) {
                ionianContextDegreeLabel(pitch, ionianContextKey)
            } else {
                currentMelodyNote?.let { note ->
                    MusicTheory.getDegreeLabelFromSpelling(
                        pitch,
                        section.getKeyAtBeat(normalizePlaybackBeat(note.beat))
                    )
                }.orEmpty()
            }
        }.orEmpty()
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val beatsPerBar = remember(section) { sectionBeatsPerBar(section) }
    val timelineStageShape = remember { RoundedCornerShape(12.dp) }

    fun intervalPreviewNote(pitch: SpelledPitch): Int {
        return if (useRelativeIonianContext) {
            ionianContextPreviewAudioNote(pitch, ionianContextKey) ?: pitch.toAudioNoteNumber()
        } else {
            pitch.toAudioNoteNumber()
        }
    }

    fun playIntervalPreview(previous: SpelledPitch, current: SpelledPitch) {
        intervalPreviewJob?.cancel()
        AudioEngine.stopPreviewPlayback()
        intervalPreviewJob = scope.launch(Dispatchers.Default) {
            rootIntervalPreviewSteps(
                previousAudioNote = previous.toAudioNoteNumber(),
                currentAudioNote = current.toAudioNoteNumber(),
                octaveShiftSemitones = tessituraIntervalShiftSemitones(
                    previous.toAudioNoteNumber(),
                    current.toAudioNoteNumber()
                ),
                durationMs = ROOT_INTERVAL_PREVIEW_DURATION_MS
            ).forEach { step ->
                AudioEngine.playChord(
                    step.audioNotes,
                    durationMs = step.durationMs,
                    channel = AudioEngine.PlaybackChannel.PREVIEW
                )
                if (step.delayAfterMs > 0L) delay(step.delayAfterMs)
            }
        }
    }

    /**
     * Sounds one card. Cards are exclusive: a tap retires whatever the previous one
     * left ringing — faded, not cut — so previews replace each other instead of
     * stacking into a thicker and thicker chord. Every card tap goes through here.
     */
    fun playCardPreview(
        audioNotes: List<Int>,
        durationMs: Int = ROOT_INTERVAL_PREVIEW_DURATION_MS
    ) {
        intervalPreviewJob?.cancel()
        AudioEngine.stopPreviewPlayback()
        val notes = audioNotes.filter { it > 0 }
        if (notes.isEmpty()) return
        // Off the main thread deliberately: see playIntervalPreview. Synthesis, the
        // AudioTrack, and its start all run here, so a tap sounds when it is tapped
        // rather than when the next recomposition finishes.
        intervalPreviewJob = scope.launch(Dispatchers.Default) {
            AudioEngine.playChord(
                notes,
                durationMs = durationMs,
                channel = AudioEngine.PlaybackChannel.PREVIEW
            )
        }
    }

    fun playSingleNotePreview(pitch: SpelledPitch) {
        playCardPreview(listOf(tessituraPreviewMidi(pitch.toAudioNoteNumber())))
    }

    val simpleRootPitchTarget = remember(currentRootPreviewAudioNote, currentRootDegreeLabel) {
        currentRootPreviewAudioNote.takeIf { it > 0 }?.let {
            PlaybackPitchCardTarget(it, currentRootDegreeLabel)
        }
    }
    val melodyPersistentPitchTarget = remember(
        currentMelodyPitch,
        melodyCurrentTargetLabel,
        useRelativeIonianContext,
        ionianContextKey
    ) {
        currentMelodyPitch?.let { pitch ->
            PlaybackPitchCardTarget(
                sourceMidi = if (useRelativeIonianContext) {
                    ionianContextPreviewAudioNote(pitch, ionianContextKey)
                        ?: pitch.toAudioNoteNumber()
                } else {
                    pitch.toAudioNoteNumber()
                },
                label = melodyCurrentTargetLabel
            )
        }
    }

    val persistentPitchController = remember(sessionKey, exclusivePersistentPitchSource) {
        PersistentPlaybackPitchController(exclusivePersistentPitchSource)
    }
    // Declared out here rather than beside the timeline because the Reset control at the
    // bottom of the tab has to clear them too.
    val melodyRunScoreAccumulator = remember(sessionKey) {
        MelodyTimelinePitchScoreAccumulator()
    }
    var fixedMelodyPitchScores by remember(sessionKey) {
        mutableStateOf<Map<Int, MelodyRunScoreOutcome>>(emptyMap())
    }
    val ownsPersistentMicrophone by exclusivePersistentPitchSource.ownsMicrophone.collectAsState()
    val isPersistentPitchListening =
        persistentPitchController.phase == PersistentPitchPhase.LISTENING && ownsPersistentMicrophone
    val persistentPitchResult by remember(exclusivePersistentPitchSource, isPersistentPitchListening) {
        if (isPersistentPitchListening) exclusivePersistentPitchSource.pitchFlow else NO_SIGNAL_PITCH_FLOW
    }.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val persistentPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        persistentPitchController.onPermissionResult(granted)
    }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val latestPersistentPhase by rememberUpdatedState(persistentPitchController.phase)

    DisposableEffect(lifecycleOwner, persistentPitchController) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    if (latestPersistentPhase == PersistentPitchPhase.LISTENING) {
                        persistentPitchController.cancel()
                    }
                }

                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    if (latestPersistentPhase != PersistentPitchPhase.IDLE) {
                        persistentPitchController.cancel()
                    }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            persistentPitchController.cancel()
        }
    }

    LaunchedEffect(ownsPersistentMicrophone) {
        persistentPitchController.onOwnershipChanged(ownsPersistentMicrophone)
    }

    LaunchedEffect(persistentPitchResult) {
        val error = persistentPitchResult as? MicrophonePitchTracker.PitchResult.Error
        if (
            error != null &&
            persistentPitchController.phase == PersistentPitchPhase.LISTENING
        ) {
            persistentPitchController.fail(error.message)
        }
    }

    LaunchedEffect(persistentPitchController.errorMessage) {
        if (persistentPitchController.errorMessage != null) {
            delay(4000)
            persistentPitchController.clearError()
        }
    }

    val resolvedPersistentPitchTarget = resolvePersistentPitchTarget(
        selection = persistentPitchController.selection,
        simpleRoot = simpleRootPitchTarget,
        chordTones = currentChordToneTargets,
        melody = melodyPersistentPitchTarget
    )
    val persistentPitchGaugeResult = resolvedPersistentPitchTarget
        ?.takeIf {
            persistentPitchController.phase == PersistentPitchPhase.LISTENING &&
                ownsPersistentMicrophone
        }
        ?.let { target ->
            retargetPitchResult(
                persistentPitchResult,
                target.effectiveTargetMidi(
                    globalTranspose,
                    octaveOffset
                )
            )
        }

    fun togglePersistentPitch(selection: PersistentPitchSelection) {
        val isDisplayedTargetActive =
            persistentPitchController.selection == selection &&
                persistentPitchController.phase != PersistentPitchPhase.IDLE
        if (isDisplayedTargetActive) {
            persistentPitchController.cancel()
            return
        }
        val target = when (selection) {
            PersistentPitchSelection.Melody -> melodyPersistentPitchTarget
            PersistentPitchSelection.SimpleRoot -> simpleRootPitchTarget
            is PersistentPitchSelection.ChordTone ->
                currentChordToneTargets.getOrNull(selection.requestedIndex)
        }
        val effectiveTargetMidi = target?.let {
            it.sourceMidi + globalTranspose + singingOctaveSemitones(octaveOffset)
        }
        val hasPermission = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val needsPermission = persistentPitchController.activate(
            newSelection = selection,
            targetMidi = effectiveTargetMidi,
            hasRecordPermission = hasPermission
        )
        if (needsPermission) {
            persistentPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(
        resolvedPersistentPitchTarget,
        globalTranspose,
        octaveOffset
    ) {
        val target = resolvedPersistentPitchTarget ?: return@LaunchedEffect
        persistentPitchController.updateTarget(
            target.effectiveTargetMidi(
                globalTranspose,
                octaveOffset
            )
        )
    }

    val latestTogglePersistentPitch = rememberUpdatedState(
        newValue = { selection: PersistentPitchSelection ->
            togglePersistentPitch(selection)
        }
    )
    val headerPersistentToggle = {
        latestTogglePersistentPitch.value(
            if (isSimpleMode) PersistentPitchSelection.SimpleRoot else PersistentPitchSelection.Melody
        )
    }
    val isPersistentMonitoring =
        persistentPitchController.selection != null &&
            persistentPitchController.phase != PersistentPitchPhase.IDLE

    fun requestSingingTargets(request: SingingTargetRequest) {
        persistentPitchController.cancel()
        // The singing tool needs a quiet room. Opening it from a note card holds the
        // transport where it is so the microphone hears the user rather than the
        // backing parts; the play button is right there when they want it again.
        if (PlaybackController.isPlaybackRequested) PlaybackController.pause()
        onSingingTargetsRequested(request)
    }

    fun openSingleMelodySingingTarget(pitch: SpelledPitch, label: String) {
        requestSingingTargets(
            SingingTargetRequest(
                first = SingingTargetNote(intervalPreviewNote(pitch), label),
                second = null,
                requestId = 0
            )
        )
    }

    // Long-pressing a home card holds its note/chord; pressing the same card again releases it,
    // and pressing the other card swaps the drone over.
    fun toggleHomeDrone(key: String, notes: List<Int>) {
        if (AudioEngine.droneKey.value == key) AudioEngine.stopDrone() else AudioEngine.startDrone(key, notes)
    }
    DisposableEffect(Unit) { onDispose { AudioEngine.stopDrone() } }

    val togglePlayback = {
        if (!isScrubbing && bpm > 0.0) {
            intervalPreviewJob?.cancel()
            AudioEngine.stopPreviewPlayback()
            if (isPlaying) PlaybackController.pause() else PlaybackController.play()
        }
    }
    val resetPlayback = {
        cancelInertia()
        intervalPreviewJob?.cancel()
        AudioEngine.stopAllPlayback()
        isScrubbing = false
        wasPlayingBeforeScrub = false
        scrubBeat = 1.0
        PlaybackController.reset()
        melodyRunScoreAccumulator.clear()
        fixedMelodyPitchScores = emptyMap()
    }
    SideEffect {
        onTransportActions(isPlaying, !isScrubbing && bpm > 0.0, togglePlayback, resetPlayback)
        onHomeReferenceActions(
            { playCardPreview(listOf(tessituraPreviewMidi(homeReference.note))) },
            { playCardPreview(homeReference.chord) }
        )
        onHomeDroneActions(
            { toggleHomeDrone(HOME_NOTE_DRONE_KEY, listOf(tessituraPreviewMidi(homeReference.note))) },
            { toggleHomeDrone(HOME_CHORD_DRONE_KEY, homeReference.chord) }
        )
        onPersistentPracticeActions(
            isPersistentMonitoring,
            headerPersistentToggle,
            persistentPitchController::cancel
        )
    }
    LaunchedEffect(isSimpleMode) {
        persistentPitchController.cancel()
    }

    Box(modifier = modifier.fillMaxSize()) {
        val displayScale = if (useRelativeIonianContext) {
            "Major"
        } else {
            activeKey.scale.replace(PLAYBACK_SCALE_CAMEL_CASE_REGEX, "$1 $2").replaceFirstChar { it.titlecase() }
        }
        val activeModeColor = ringModeColor(activeKey.scale)
        val laneTint = playbackLaneTint(
            if (useRelativeIonianContext) "major" else activeKey.scale
        )
        // The key/scale readout itself is drawn by the song header above the
        // playback, so publish it from here instead of rendering it inline.
        val keyDisplay = PlaybackKeyDisplay(
            label = if (isSimpleMode && !isConoscopicPage) displayScale
                else if (useRelativeIonianContext) "${ionianContextKey.tonic} $displayScale"
                else "${activeKey.tonic} $displayScale",
            color = activeModeColor,
            isLockedToMajor = useRelativeIonianContext
        )
        val latestOnKeyDisplayChange by rememberUpdatedState(onKeyDisplayChange)
        LaunchedEffect(keyDisplay) { latestOnKeyDisplayChange(keyDisplay) }
        DisposableEffect(Unit) {
            onDispose { latestOnKeyDisplayChange(null) }
        }

        if (isConoscopicPage && conoscopicSectionData != null) {
            val latestConoscopicSectionDataState = rememberUpdatedState(conoscopicSectionData)
            val latestGlobalTransposeState = rememberUpdatedState(globalTranspose)
            val latestIsSimpleModeState = rememberUpdatedState(isSimpleMode)
            val latestLockInMajorState = rememberUpdatedState(useRelativeIonianContext)
            val latestMelodyBalanceState = rememberUpdatedState(melodyChordBalance)
            val latestArpeggiateCyclesState = rememberUpdatedState(arpeggiateCycles)
            val latestConoscopicPrefsState = rememberUpdatedState(conoscopicPreferences)
            val latestIsScrubbingState = rememberUpdatedState(isScrubbing)
            val latestScrubBeatState = rememberUpdatedState(currentBeat)

            // Lazy derivedStateOf HUD providers: never read trackedBeat.value in PlaybackTab,
            // skip unused single/split HUD frames, and isolate Chord HUD from melody note ticks.
            val effectiveScaleState = remember(endBeat) {
                derivedStateOf {
                    if (latestLockInMajorState.value) {
                        "major"
                    } else {
                        val beat = if (latestIsScrubbingState.value) {
                            latestScrubBeatState.value.coerceIn(1.0, endBeat)
                        } else {
                            trackedBeat.value.coerceIn(1.0, endBeat)
                        }
                        val data = latestConoscopicSectionDataState.value
                        val chord = data.chordAtBeat(beat)
                        val melodyNote = data.melodyAtBeat(beat)
                        (chord?.key ?: melodyNote?.key ?: data.keyAtBeat(beat)).scale
                    }
                }
            }
            val singleHudFrameState = remember(endBeat) {
                derivedStateOf {
                    val prefs = latestConoscopicPrefsState.value
                    val needsSpecimen = prefs.stageMode != ConoscopicStageMode.OPTICS &&
                        prefs.crystalStyle == CrystalVisualStyle.SPECIMEN
                    if (!prefs.needsCombinedEvaluator || (!prefs.showHud && !needsSpecimen)) {
                        return@derivedStateOf null
                    }
                    val beat = if (latestIsScrubbingState.value) {
                        latestScrubBeatState.value.coerceIn(1.0, endBeat)
                    } else {
                        trackedBeat.value.coerceIn(1.0, endBeat)
                    }
                    ConoscopicHarmonicMapper.targetFrameAtBeat(
                        sectionData = latestConoscopicSectionDataState.value,
                        beat = beat,
                        globalTranspose = latestGlobalTransposeState.value,
                        isSimpleMode = latestIsSimpleModeState.value,
                        useRelativeIonianContext = latestLockInMajorState.value,
                        melodyChordBalance = latestMelodyBalanceState.value,
                        preferences = prefs,
                        arpeggiateCycles = latestArpeggiateCyclesState.value
                    )
                }
            }
            // Key Chord HUD on discrete chord/key/arpeggio identity so fast melody notes do not
            // recompute targetChordFrameAtBeat or recompose the CHORDS split panel.
            val chordHudKeyState = remember(endBeat) {
                derivedStateOf {
                    val prefs = latestConoscopicPrefsState.value
                    val needsSpecimen = prefs.stageMode != ConoscopicStageMode.OPTICS &&
                        prefs.crystalStyle == CrystalVisualStyle.SPECIMEN
                    if (!prefs.needsChordEvaluator || (!prefs.showHud && !needsSpecimen)) {
                        return@derivedStateOf null
                    }
                    val beat = if (latestIsScrubbingState.value) {
                        latestScrubBeatState.value.coerceIn(1.0, endBeat)
                    } else {
                        trackedBeat.value.coerceIn(1.0, endBeat)
                    }
                    val data = latestConoscopicSectionDataState.value
                    val chord = data.chordAtBeat(beat)
                    val key = chord?.key ?: data.keyAtBeat(beat)
                    val arpIdx = ConoscopicHarmonicMapper.activeArpeggioToneIndex(
                        chord = chord,
                        beat = beat,
                        isSimpleMode = latestIsSimpleModeState.value,
                        arpeggiateCycles = latestArpeggiateCyclesState.value
                    )
                    ConoscopicChordHudKey(
                        sectionData = data,
                        chord = chord,
                        key = key,
                        arpToneIndex = arpIdx,
                        globalTranspose = latestGlobalTransposeState.value,
                        isSimpleMode = latestIsSimpleModeState.value,
                        useRelativeIonianContext = latestLockInMajorState.value,
                        melodyChordBalance = latestMelodyBalanceState.value,
                        arpeggiateCycles = latestArpeggiateCyclesState.value,
                        preferences = prefs
                    )
                }
            }
            val chordHudFrameState = remember(endBeat) {
                derivedStateOf {
                    val key = chordHudKeyState.value ?: return@derivedStateOf null
                    val evalBeat = if (key.arpToneIndex >= 0 || key.chord == null) {
                        if (latestIsScrubbingState.value) {
                            latestScrubBeatState.value.coerceIn(1.0, endBeat)
                        } else {
                            trackedBeat.value.coerceIn(1.0, endBeat)
                        }
                    } else {
                        key.chord.startBeat
                    }
                    ConoscopicHarmonicMapper.targetChordFrameAtBeat(
                        sectionData = key.sectionData,
                        beat = evalBeat,
                        globalTranspose = key.globalTranspose,
                        isSimpleMode = key.isSimpleMode,
                        useRelativeIonianContext = key.useRelativeIonianContext,
                        melodyChordBalance = key.melodyChordBalance,
                        preferences = key.preferences,
                        arpeggiateCycles = key.arpeggiateCycles
                    )
                }
            }
            val melodyHudFrameState = remember(endBeat) {
                derivedStateOf {
                    val prefs = latestConoscopicPrefsState.value
                    val needsSpecimen = prefs.stageMode != ConoscopicStageMode.OPTICS &&
                        prefs.crystalStyle == CrystalVisualStyle.SPECIMEN
                    if (!prefs.needsMelodyEvaluator || (!prefs.showHud && !needsSpecimen)) {
                        return@derivedStateOf null
                    }
                    val beat = if (latestIsScrubbingState.value) {
                        latestScrubBeatState.value.coerceIn(1.0, endBeat)
                    } else {
                        trackedBeat.value.coerceIn(1.0, endBeat)
                    }
                    ConoscopicHarmonicMapper.targetMelodyFrameAtBeat(
                        sectionData = latestConoscopicSectionDataState.value,
                        beat = beat,
                        globalTranspose = latestGlobalTransposeState.value,
                        useRelativeIonianContext = latestLockInMajorState.value,
                        preferences = prefs,
                        arpeggiateCycles = latestArpeggiateCyclesState.value
                    )
                }
            }

            val conoscopicTargetCache = remember { ConoscopicTargetCache(ConoscopicLayerTarget.COMBINED) }
            val conoscopicChordCache = remember { ConoscopicTargetCache(ConoscopicLayerTarget.CHORD_ONLY) }
            val conoscopicMelodyCache = remember { ConoscopicTargetCache(ConoscopicLayerTarget.MELODY_ONLY) }

            // Reusable per-panel scratch buffers for zero-allocation 60 Hz draw passes (SR-11)
            val combinedTargetBuf = remember { ConoscopicMutableOpticalState() }
            val combinedOutBuf = remember { ConoscopicMutableOpticalState() }
            val chordTargetBuf = remember { ConoscopicMutableOpticalState() }
            val chordOutBuf = remember { ConoscopicMutableOpticalState() }
            val melodyTargetBuf = remember { ConoscopicMutableOpticalState() }
            val melodyOutBuf = remember { ConoscopicMutableOpticalState() }

            val evaluateMutableOpticalState = remember(playhead, conoscopicSmoother, conoscopicTargetCache, endBeat) {
                { nowNanos: Long ->
                    val scrubbing = latestIsScrubbingState.value
                    val liveBeat = if (latestIsPlaying && !scrubbing) {
                        playhead.project(nowNanos).coerceIn(1.0, endBeat)
                    } else if (scrubbing) {
                        latestScrubBeatState.value.coerceIn(1.0, endBeat)
                    } else {
                        trackedBeat.value.coerceIn(1.0, endBeat)
                    }
                    conoscopicTargetCache.fillTargetStateAtBeat(
                        sectionData = latestConoscopicSectionDataState.value,
                        beat = liveBeat,
                        globalTranspose = latestGlobalTransposeState.value,
                        isSimpleMode = latestIsSimpleModeState.value,
                        useRelativeIonianContext = latestLockInMajorState.value,
                        melodyChordBalance = latestMelodyBalanceState.value,
                        preferences = latestConoscopicPrefsState.value,
                        isPlaying = latestIsPlaying && !scrubbing,
                        arpeggiateCycles = latestArpeggiateCyclesState.value,
                        out = combinedTargetBuf
                    )
                    val clockNanos = if (nowNanos > 0L) nowNanos else System.nanoTime()
                    conoscopicSmoother.stepInto(
                        target = combinedTargetBuf,
                        nowNanos = clockNanos,
                        bpm = latestBpm,
                        immediate = scrubbing,
                        out = combinedOutBuf
                    )
                }
            }
            val evaluateMutableChordState = remember(playhead, conoscopicChordSmoother, conoscopicChordCache, endBeat) {
                { nowNanos: Long ->
                    val scrubbing = latestIsScrubbingState.value
                    val liveBeat = if (latestIsPlaying && !scrubbing) {
                        playhead.project(nowNanos).coerceIn(1.0, endBeat)
                    } else if (scrubbing) {
                        latestScrubBeatState.value.coerceIn(1.0, endBeat)
                    } else {
                        trackedBeat.value.coerceIn(1.0, endBeat)
                    }
                    conoscopicChordCache.fillTargetStateAtBeat(
                        sectionData = latestConoscopicSectionDataState.value,
                        beat = liveBeat,
                        globalTranspose = latestGlobalTransposeState.value,
                        isSimpleMode = latestIsSimpleModeState.value,
                        useRelativeIonianContext = latestLockInMajorState.value,
                        melodyChordBalance = latestMelodyBalanceState.value,
                        preferences = latestConoscopicPrefsState.value,
                        isPlaying = latestIsPlaying && !scrubbing,
                        arpeggiateCycles = latestArpeggiateCyclesState.value,
                        out = chordTargetBuf
                    )
                    val clockNanos = if (nowNanos > 0L) nowNanos else System.nanoTime()
                    conoscopicChordSmoother.stepInto(
                        target = chordTargetBuf,
                        nowNanos = clockNanos,
                        bpm = latestBpm,
                        immediate = scrubbing,
                        out = chordOutBuf
                    )
                }
            }
            val evaluateMutableMelodyState = remember(playhead, conoscopicMelodySmoother, conoscopicMelodyCache, endBeat) {
                { nowNanos: Long ->
                    val scrubbing = latestIsScrubbingState.value
                    val liveBeat = if (latestIsPlaying && !scrubbing) {
                        playhead.project(nowNanos).coerceIn(1.0, endBeat)
                    } else if (scrubbing) {
                        latestScrubBeatState.value.coerceIn(1.0, endBeat)
                    } else {
                        trackedBeat.value.coerceIn(1.0, endBeat)
                    }
                    conoscopicMelodyCache.fillTargetStateAtBeat(
                        sectionData = latestConoscopicSectionDataState.value,
                        beat = liveBeat,
                        globalTranspose = latestGlobalTransposeState.value,
                        isSimpleMode = latestIsSimpleModeState.value,
                        useRelativeIonianContext = latestLockInMajorState.value,
                        melodyChordBalance = latestMelodyBalanceState.value,
                        preferences = latestConoscopicPrefsState.value,
                        isPlaying = latestIsPlaying && !scrubbing,
                        arpeggiateCycles = latestArpeggiateCyclesState.value,
                        out = melodyTargetBuf
                    )
                    val clockNanos = if (nowNanos > 0L) nowNanos else System.nanoTime()
                    conoscopicMelodySmoother.stepInto(
                        target = melodyTargetBuf,
                        nowNanos = clockNanos,
                        bpm = latestBpm,
                        immediate = scrubbing,
                        out = melodyOutBuf
                    )
                }
            }
            val onConoscopicPreferencesChange = remember {
                { next: ConoscopicVisualPreferences ->
                    conoscopicFreqModeName = next.frequencyMode.name
                    conoscopicColorSchemeName = next.colorScheme.name
                    conoscopicCompensatorName = next.compensator.name
                    conoscopicParallelPolars = next.parallelPolars
                    conoscopicMusicSourceName = next.musicSource.name
                    conoscopicIncludeMelody = next.includeMelody
                    conoscopicSplitChordAndMelody = next.splitChordAndMelody
                    conoscopicShowCrosshairs = next.showCrosshairs
                    conoscopicShowHud = next.showHud
                    conoscopicCrispDiscreteBands = next.crispDiscreteBands
                    conoscopicStageModeName = next.stageMode.name
                    conoscopicCrystalStyleName = next.crystalStyle.name
                    conoscopicShowCrystalIndicatrix = next.showCrystalIndicatrix
                    conoscopicShowCrystalCutPlate = next.showCrystalCutPlate
                    conoscopicShowCrystalOpticAxes = next.showCrystalOpticAxes
                }
            }

            ConoscopicLivePlaybackPage(
                frameClock = frameClock,
                trackedBeat = trackedBeat,
                scrubBeat = if (isScrubbing) currentBeat else null,
                startBeat = timeline.startBeat,
                endBeat = endBeat,
                evaluateMutableOpticalState = evaluateMutableOpticalState,
                evaluateMutableMelodyState = evaluateMutableMelodyState,
                evaluateMutableChordState = evaluateMutableChordState,
                hudFrameState = singleHudFrameState,
                melodyHudFrameState = melodyHudFrameState,
                chordHudFrameState = chordHudFrameState,
                effectiveScaleState = effectiveScaleState,
                preferences = conoscopicPreferences,
                isPlaying = isPlaying && !isScrubbing,
                onPreferencesChange = onConoscopicPreferencesChange,
                onScrub = ::scrubTo,
                onScrubFinished = ::finishScrubbing,
                errorMessage = playbackState.error ?: persistentPitchController.errorMessage,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                val romanNumeralPainter = remember { RomanNumeralPainter() }; val pixelsPerBeatPx = with(density) { pixelsPerBeat.dp.toPx() }
                // Each frame looks up only the notes and chords near the playhead.
                val melodyIndex = remember(timelineMelodyVisuals) {
                    BeatSpanIndex(timelineMelodyVisuals, { it.beat }, { it.duration })
                }
                val chordIndex = remember(timelineChordVisuals) {
                    BeatSpanIndex(timelineChordVisuals, { it.beat }, { it.duration })
                }
                // Fitting a numeral is a 13-step font-size search. Its result depends only on
                // the chord and its box, so it is measured once, not on every frame.
                val chordNumeralLayouts = remember(timelineChordVisuals, pixelsPerBeatPx, density) {
                    HashMap<PlaybackTimelineChordVisual, MeasuredRomanNumeralDisplay?>()
                }
                val timelineContentDescription = remember(
                    currentChord,
                    sectionKeys,
                    useRelativeIonianContext,
                    ionianContextKey
                ) {
                    if (currentChord == null) "Chord timeline" else {
                        val beat = normalizePlaybackBeat(
                            (currentChord["beat"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                        )
                        val isRest = (currentChord["isRest"] as? JsonPrimitive)?.booleanOrNull == true ||
                            (currentChord["rest"] as? JsonPrimitive)?.booleanOrNull == true
                        val chordKey = sectionKeys.keyAtBeat(beat)
                        val label = if (isRest) {
                            "rest"
                        } else if (useRelativeIonianContext) {
                            ChordInterpreter.getRelativeIonianRomanSymbol(
                                currentChord,
                                chordKey,
                                ionianContextKey
                            )
                        } else {
                            ChordInterpreter.getRomanSymbol(currentChord, chordKey)
                        }
                        "Chord timeline, current chord $label"
                    }
                }
                val melodyTimelinePitchEstimate = melodyTimelinePitchEstimate(
                    selection = persistentPitchController.selection,
                    resolvedTarget = resolvedPersistentPitchTarget,
                    pitchResult = persistentPitchGaugeResult ?: persistentPitchResult
                )
                val activeMelodyPitchRun = remember(timelineMelodyPitchRuns, currentBeat) {
                    melodyTimelinePitchRunAtBeat(timelineMelodyPitchRuns, currentBeat)
                }
                val melodyRunScoringEnabled =
                    persistentPitchController.selection == PersistentPitchSelection.Melody &&
                        persistentPitchController.phase == PersistentPitchPhase.LISTENING &&
                        ownsPersistentMicrophone
                val latestMelodyTimelinePitchEstimate by rememberUpdatedState(
                    melodyTimelinePitchEstimate
                )
                val activeMelodyRunTargetMidi = resolvedPersistentPitchTarget
                    ?.effectiveTargetMidi(
                        globalTranspose,
                        octaveOffset
                    )

                DisposableEffect(
                    melodyRunScoringEnabled,
                    activeMelodyPitchRun?.id,
                    melodyRunScoreAccumulator
                ) {
                    val scoringRun = activeMelodyPitchRun.takeIf { melodyRunScoringEnabled }
                    if (!melodyRunScoringEnabled) {
                        melodyRunScoreAccumulator.clear()
                        fixedMelodyPitchScores = emptyMap()
                    } else if (scoringRun != null) {
                        melodyRunScoreAccumulator.begin(scoringRun.id)
                        fixedMelodyPitchScores = fixedMelodyPitchScores - scoringRun.id
                    }
                    // The register this run is sung in, captured with the run that
                    // chose it rather than read again at dispose time.
                    val runSourceMidi = resolvedPersistentPitchTarget
                        ?.sourceMidi
                        ?.plus(globalTranspose)
                    val runTargetMidi = activeMelodyRunTargetMidi

                    onDispose {
                        if (scoringRun != null) {
                            melodyRunScoreAccumulator.finish(scoringRun.id)?.let { outcome ->
                                fixedMelodyPitchScores = fixedMelodyPitchScores +
                                    (outcome.runId to outcome)
                            }
                            // Where the melody just went is what the next note has to
                            // continue from, whether or not the attempt scored: the
                            // contour belongs to the exercise, not to the singer.
                            // Octave offset is per song; melody contour no longer
                            // drives a tessitura resolver.
                        }
                    }
                }

                LaunchedEffect(
                    melodyRunScoringEnabled,
                    activeMelodyPitchRun?.id,
                    activeMelodyRunTargetMidi,
                    melodyRunScoreAccumulator
                ) {
                    val scoringRun = activeMelodyPitchRun.takeIf { melodyRunScoringEnabled }
                        ?: return@LaunchedEffect
                    // This effect restarts as the playhead enters each run, so the sampler's
                    // default settle detector is built fresh per run and its elapsed clock
                    // starts at the moment the note starts sounding.
                    //
                    // It also restarts when the effective target moves under a sounding note
                    // - transpose or tessitura - because everything banked so far was scored
                    // against a different pitch. Re-beginning drops those samples, and the
                    // rebuilt detector makes the singer serve the onset delay again, exactly
                    // as they would at a note boundary. The DisposableEffect below stays
                    // keyed on the run alone, so a re-aim never banks a partial score.
                    melodyRunScoreAccumulator.begin(scoringRun.id)
                    accumulateMelodyRunPitchSamples(
                        runId = scoringRun.id,
                        accumulator = melodyRunScoreAccumulator,
                        latestCentsError = {
                            liveMeasuredCentsError(latestMelodyTimelinePitchEstimate)
                        }
                    )
                }
                val animatedMelodyTimelineCentsState = animateFloatAsState(
                    targetValue = melodyTimelinePitchEstimate?.centsError?.toFloat() ?: 0f,
                    animationSpec = tween(durationMillis = 32),
                    label = "melody timeline pitch"
                )
                val sampledMelodyTimelineCents = rememberSampledPitchErrorCents(
                    melodyTimelinePitchEstimate?.centsError
                ).takeIf { melodyTimelinePitchEstimate != null }
                val pitchAwareTimelineContentDescription = sampledMelodyTimelineCents?.let { centsError ->
                    val direction = when {
                        centsError > 0.0 -> "high"
                        centsError < 0.0 -> "low"
                        else -> "on target"
                    }
                    "$timelineContentDescription. Melody pitch error " +
                        "${pitchErrorPercentage(centsError)} percent, $direction"
                } ?: timelineContentDescription
                val melodyPitchLabelPaint = remember {
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textAlign = Paint.Align.RIGHT
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    }
                }
                val melodyScorePaint = remember {
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    }
                }
                val reusableScoreFontMetrics = remember { Paint.FontMetrics() }
                val reusablePitchLabelFontMetrics = remember { Paint.FontMetrics() }

                // Timeline
                if (!isSimpleMode) {
                    val timelineBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(chordLaneHeight + melodyLaneHeight)
                            .clip(timelineStageShape)
                            .background(PLAYBACK_TIMELINE_STAGE)
                            .border(1.dp, timelineBorderColor, timelineStageShape)
                    ) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxSize()
                                .semantics { contentDescription = pitchAwareTimelineContentDescription }
                                .pointerInput(endBeat) {
                                    detectTapGestures { offset ->
                                        if (inertiaJob?.isActive == true) {
                                            // Timeline is still coasting from a prior swipe; a tap should
                                            // just halt it in place rather than also jump to the tap position.
                                            cancelInertia()
                                            finishScrubbing()
                                        } else {
                                            cancelInertia()
                                            val centerX = size.width / 2f
                                            val deltaX = offset.x - centerX
                                            scrubTo(playbackBeat() + deltaX / pixelsPerBeatPx)
                                            finishScrubbing()
                                        }
                                    }
                                }
                                .pointerInput(endBeat) {
                                    var dragBeat = playbackBeat()
                                    val velocityTracker = VelocityTracker()
                                    detectDragGestures(
                                        onDragStart = {
                                            velocityTracker.resetTracking()
                                            beginScrubbing()
                                            dragBeat = playbackBeat()
                                        },
                                        onDrag = { change, dragAmount ->
                                            velocityTracker.addPointerInputChange(change)
                                            change.consume()
                                            val deltaBeat = dragAmount.x / pixelsPerBeatPx
                                            dragBeat = (dragBeat - deltaBeat).coerceIn(1.0, endBeat)
                                            scrubTo(dragBeat)
                                        },
                                        onDragEnd = {
                                            val velocityPx = velocityTracker.calculateVelocity().x
                                            // Convert px/s to beats/s. 
                                            // Negative because dragging right (positive px) decreases the beat (moves timeline left).
                                            val velocityBeats = -velocityPx / pixelsPerBeatPx
                                            
                                            if (kotlin.math.abs(velocityBeats) > 0.5) {
                                                val inertiaStartBeat = dragBeat
                                                val generation = inertiaGeneration + 1
                                                inertiaGeneration = generation
                                                inertiaJob = scope.launch {
                                                    val animatable = Animatable(inertiaStartBeat.toFloat())
                                                    // Noticeable inertia that settles down reasonably quickly
                                                    val decay = exponentialDecay<Float>(frictionMultiplier = 1.4f)
                                                    var completed = false
                                                    try {
                                                        animatable.animateDecay(velocityBeats, decay) {
                                                            updatePlaybackBeat(value.toDouble().coerceIn(1.0, endBeat))
                                                            // Stop the animation as soon as it reaches either end of
                                                            // the timeline instead of letting it run its full decay
                                                            // curve past the clamped bounds.
                                                            if (value <= 1.0 || value >= endBeat) {
                                                                throw InertiaBoundaryReachedException()
                                                            }
                                                        }
                                                        completed = true
                                                    } catch (_: InertiaBoundaryReachedException) {
                                                        // Reached the start/end of the timeline early; fall through
                                                        // to finishScrubbing() below same as a natural decay finish.
                                                        completed = true
                                                    }
                                                    if (completed && inertiaGeneration == generation) {
                                                        inertiaJob = null
                                                        finishScrubbing()
                                                    }
                                                }
                                            } else {
                                                finishScrubbing()
                                            }
                                        },
                                        onDragCancel = { finishScrubbing() }
                                    )
                                }
                                .drawWithCache {
                                    // Pre-allocate all geometry, strokes, brushes, and playhead path once per
                                    // size change so the 120 Hz draw pass allocates zero objects per frame (SR-11).
                                    val totalHeight = size.height
                                    val mLaneHeightPx = melodyLaneHeight.toPx()
                                    val cLaneHeightPx = chordLaneHeight.toPx()
                                    val noteHeight = (mLaneHeightPx / 28f).coerceIn(5f, 10f)
                                    val melodyBaseY = mLaneHeightPx / 2f
                                    val centerX = size.width / 2f
                                    val barLineWidth = 1.dp.toPx()
                                    val beatLineWidth = 0.75.dp.toPx()
                                    val noteCorner = CornerRadius(noteHeight / 2f, noteHeight / 2f)
                                    val noteGap = 1.dp.toPx()
                                    val activeNoteStroke = Stroke(width = 1.dp.toPx())
                                    val chordCorner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                                    val chordHorizontalInset = 1.5.dp.toPx()
                                    val chordVerticalInset = 2.dp.toPx()
                                    val quizChordStroke = Stroke(width = 2.5.dp.toPx())
                                    val activeChordStroke = Stroke(width = 1.5.dp.toPx())
                                    val inactiveChordStroke = Stroke(width = 1.dp.toPx())
                                    val minTileWidth = 2.dp.toPx()
                                    val minTileHeight = 4.dp.toPx()
                                    val tileTextPadH = 12.dp.toPx()
                                    val tileTextPadV = 6.dp.toPx()
                                    val minTextDim = 12.dp.toPx()
                                    val minFontSizePx = 8.sp.toPx()
                                    val numeralStackGap = 4.dp.toPx()
                                    val edgeFadeWidth = 18.dp.toPx().coerceAtMost(size.width * 0.15f)
                                    val leftEdgeFade = Brush.horizontalGradient(
                                        colors = listOf(PLAYBACK_TIMELINE_STAGE, Color.Transparent),
                                        startX = 0f,
                                        endX = edgeFadeWidth
                                    )
                                    val rightEdgeFade = Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, PLAYBACK_TIMELINE_STAGE),
                                        startX = size.width - edgeFadeWidth,
                                        endX = size.width
                                    )
                                    val dividerWidth = 1.dp.toPx()
                                    val playheadHaloWidth = 5.dp.toPx()
                                    val playheadWidth = 2.dp.toPx()
                                    val capHalfWidth = 5.dp.toPx()
                                    val capHeight = 6.dp.toPx()
                                    val playheadCap = Path().apply {
                                        moveTo(centerX - capHalfWidth, 0f)
                                        lineTo(centerX + capHalfWidth, 0f)
                                        lineTo(centerX, capHeight)
                                        close()
                                    }
                                    val barLineColor = Color.White.copy(alpha = 0.17f)
                                    val beatLineColor = Color.White.copy(alpha = 0.06f)
                                    val chordLaneShade = Color.White.copy(alpha = 0.04f)
                                    val activeNoteBorder = Color.White.copy(alpha = 0.85f)
                                    val activeChordBorder = Color.White.copy(alpha = 0.92f)
                                    val inactiveChordBorder = Color.White.copy(alpha = 0.28f)
                                    val quizChordBorder = Color(0xFFFFD54F)
                                    val inactiveLabelArgb = Color.White.copy(alpha = 0.92f).toArgb()
                                    val dividerColor = Color.White.copy(alpha = 0.16f)
                                    val playheadHaloColor = Color.Black.copy(alpha = 0.45f)

                                    onDrawBehind {
                                        val frameTimeNanos = frameClock.value
                                        val playBeat = if (isPlaying && !isScrubbing) {
                                            playhead.project(frameTimeNanos).coerceIn(1.0, endBeat)
                                        } else {
                                            currentBeat
                                        }
                                        val translationX = centerX - (playBeat - 1).toFloat() * pixelsPerBeatPx
                                        val visibleFromBeat = 1.0 + (-translationX / pixelsPerBeatPx).toDouble()
                                        val visibleToBeat = 1.0 + ((size.width - translationX) / pixelsPerBeatPx).toDouble()
                                        val activeLabelArgb = chordLabelColorOnTimeline(laneTint, 0.88f).toArgb()
                                        val inactiveNoteColor = laneTint.copy(alpha = 0.56f)
                                        val activeChordFill = laneTint.copy(alpha = 0.88f)
                                        val inactiveChordFill = Color.White.copy(alpha = 0.14f)

                                        drawRect(
                                            color = chordLaneShade,
                                            topLeft = Offset(0f, mLaneHeightPx),
                                            size = Size(size.width, cLaneHeightPx)
                                        )
                                        drawContext.canvas.save(); drawContext.canvas.translate(translationX, 0f)
                                        val firstVisibleBeat = floor(visibleFromBeat).toInt().coerceAtLeast(1)
                                        val lastVisibleBeat = ceil(visibleToBeat).toInt().coerceAtMost(ceil(endBeat).toInt())
                                        for (gridBeat in firstVisibleBeat..lastVisibleBeat) {
                                            val gridX = (gridBeat - 1) * pixelsPerBeatPx
                                            val isBarLine = (gridBeat - 1) % beatsPerBar == 0
                                            drawLine(
                                                color = if (isBarLine) barLineColor else beatLineColor,
                                                start = Offset(gridX, 0f),
                                                end = Offset(gridX, totalHeight),
                                                strokeWidth = if (isBarLine) barLineWidth else beatLineWidth
                                            )
                                        }
                                        for (noteIndex in melodyIndex.indicesOverlapping(visibleFromBeat, visibleToBeat)) {
                                            val note = melodyIndex.items[noteIndex]
                                            val x = (note.beat - 1).toFloat() * pixelsPerBeatPx
                                            val w = note.duration.toFloat() * pixelsPerBeatPx
                                            val screenX = x + translationX
                                            if (screenX + w < 0f || screenX > size.width) continue
                                            val y = melodyBaseY - (note.staffDegree * noteHeight)
                                            val isActive = playBeat >= note.beat &&
                                                playBeat < note.beat + note.duration
                                            val drawWidth = (w - noteGap).coerceAtLeast(noteHeight * 0.6f)
                                            drawRoundRect(
                                                color = if (isActive) laneTint else inactiveNoteColor,
                                                topLeft = Offset(x, y),
                                                size = Size(drawWidth, noteHeight),
                                                cornerRadius = noteCorner
                                            )
                                            if (isActive) {
                                                drawRoundRect(
                                                    color = activeNoteBorder,
                                                    topLeft = Offset(x, y),
                                                    size = Size(drawWidth, noteHeight),
                                                    cornerRadius = noteCorner,
                                                    style = activeNoteStroke
                                                )
                                            }
                                        }
                            if (fixedMelodyPitchScores.isNotEmpty()) {
                                val scoreMaxHalfWidth = 48.dp.toPx()
                                val horizontalPadding = 5.dp.toPx()
                                val verticalPadding = 2.dp.toPx()
                                val badgeGapPx = 4.dp.toPx()
                                melodyScorePaint.textSize = 11.sp.toPx()
                                melodyScorePaint.getFontMetrics(reusableScoreFontMetrics)
                                val scoreHeight = reusableScoreFontMetrics.descent - reusableScoreFontMetrics.ascent +
                                    verticalPadding * 2f
                                val scoreCorner = CornerRadius(scoreHeight / 2f, scoreHeight / 2f)
                                fixedMelodyPitchScores.forEach { (runId, outcome) ->
                                    val run = timelineMelodyPitchRunsById[runId]
                                        ?: return@forEach
                                    val scoreCenterX = (run.centerBeat - 1.0).toFloat() * pixelsPerBeatPx
                                    val scoreScreenX = scoreCenterX + translationX
                                    if (
                                        scoreScreenX + scoreMaxHalfWidth < 0f ||
                                        scoreScreenX - scoreMaxHalfWidth > size.width
                                    ) {
                                        return@forEach
                                    }
                                    // A run we listened through but could not score shows a muted
                                    // dot, so the timeline separates "no verdict" from "never heard".
                                    val scoreLabel = when (outcome) {
                                        is MelodyRunScoreOutcome.Scored ->
                                            formatMelodyTimelinePitchScore(outcome.score)

                                        is MelodyRunScoreOutcome.Unscored -> "·"
                                    }
                                    val scoreColor = when (outcome) {
                                        is MelodyRunScoreOutcome.Scored ->
                                            pitchFeedbackColor(outcome.score.centsErrorMagnitude)

                                        is MelodyRunScoreOutcome.Unscored ->
                                            Color.White.copy(alpha = 0.45f)
                                    }
                                    melodyScorePaint.color = scoreColor.toArgb()
                                    val scoreWidth = melodyScorePaint.measureText(scoreLabel) +
                                        horizontalPadding * 2f
                                    if (
                                        scoreScreenX + scoreWidth / 2f < 0f ||
                                        scoreScreenX - scoreWidth / 2f > size.width
                                    ) {
                                        return@forEach
                                    }

                                    val noteTopY = melodyBaseY - (run.staffDegree * noteHeight)
                                    val desiredBaseline = noteTopY - badgeGapPx - reusableScoreFontMetrics.descent
                                    val scoreBaseline = desiredBaseline.coerceAtLeast(
                                        -reusableScoreFontMetrics.ascent + verticalPadding
                                    )
                                    val scoreTop = scoreBaseline + reusableScoreFontMetrics.ascent - verticalPadding

                                    drawRoundRect(
                                        color = Color.Black.copy(alpha = 0.76f),
                                        topLeft = Offset(scoreCenterX - scoreWidth / 2f, scoreTop),
                                        size = Size(scoreWidth, scoreHeight),
                                        cornerRadius = scoreCorner
                                    )
                                    drawContext.canvas.nativeCanvas.drawText(
                                        scoreLabel,
                                        scoreCenterX,
                                        scoreBaseline,
                                        melodyScorePaint
                                    )
                                }
                            }
                                        for (chordIndexInView in chordIndex.indicesOverlapping(visibleFromBeat, visibleToBeat)) {
                                            val chord = chordIndex.items[chordIndexInView]
                                            val x = (chord.beat - 1).toFloat() * pixelsPerBeatPx
                                            val w = chord.duration.toFloat() * pixelsPerBeatPx
                                            val screenX = x + translationX
                                            if (screenX + w < 0f || screenX > size.width) continue
                                            val isActive = playBeat >= chord.beat &&
                                                playBeat < chord.beat + chord.duration
                                            val inQuizPassage = initialPassage?.let { chord.beat < it.second && chord.beat + chord.duration > it.first } == true
                                            val tileX = x + chordHorizontalInset
                                            val tileW = (w - chordHorizontalInset * 2f).coerceAtLeast(minTileWidth)
                                            val tileY = mLaneHeightPx + chordVerticalInset
                                            val tileH = (cLaneHeightPx - chordVerticalInset * 2f).coerceAtLeast(minTileHeight)
                                            drawRoundRect(
                                                color = if (isActive) activeChordFill else inactiveChordFill,
                                                topLeft = Offset(tileX, tileY),
                                                size = Size(tileW, tileH),
                                                cornerRadius = chordCorner
                                            )
                                            drawRoundRect(
                                                color = when {
                                                    inQuizPassage -> quizChordBorder
                                                    isActive -> activeChordBorder
                                                    else -> inactiveChordBorder
                                                },
                                                topLeft = Offset(tileX, tileY),
                                                size = Size(tileW, tileH),
                                                cornerRadius = chordCorner,
                                                style = when {
                                                    inQuizPassage -> quizChordStroke
                                                    isActive -> activeChordStroke
                                                    else -> inactiveChordStroke
                                                }
                                            )
                                            chord.display?.let { display ->
                                                val innerWidth = tileW - tileTextPadH
                                                val innerHeight = tileH - tileTextPadV
                                                if (innerWidth > minTextDim && innerHeight > minTextDim) {
                                                    val maxFontSize = kotlin.math.min(innerHeight * 0.9f, innerWidth * 0.58f)
                                                    val measured = if (chordNumeralLayouts.containsKey(chord)) {
                                                        chordNumeralLayouts[chord]
                                                    } else {
                                                        romanNumeralPainter.fitDisplay(display, minFontSizePx, maxFontSize, innerWidth, innerHeight, numeralStackGap)
                                                            .also { chordNumeralLayouts[chord] = it }
                                                    }
                                                    if (measured != null) {
                                                        romanNumeralPainter.draw(
                                                            canvas = drawContext.canvas.nativeCanvas,
                                                            layout = measured,
                                                            centerX = tileX + tileW / 2f,
                                                            centerY = tileY + tileH / 2f + measured.baseFontSizePx * 0.035f,
                                                            color = if (isActive) activeLabelArgb else inactiveLabelArgb
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        drawContext.canvas.restore()
                                        drawRect(
                                            brush = leftEdgeFade,
                                            topLeft = Offset.Zero,
                                            size = Size(edgeFadeWidth, totalHeight)
                                        )
                                        drawRect(
                                            brush = rightEdgeFade,
                                            topLeft = Offset(size.width - edgeFadeWidth, 0f),
                                            size = Size(edgeFadeWidth, totalHeight)
                                        )
                                        drawLine(
                                            color = dividerColor,
                                            start = Offset(0f, mLaneHeightPx),
                                            end = Offset(size.width, mLaneHeightPx),
                                            strokeWidth = dividerWidth
                                        )
                                        drawLine(
                                            color = playheadHaloColor,
                                            start = Offset(centerX, 0f),
                                            end = Offset(centerX, totalHeight),
                                            strokeWidth = playheadHaloWidth
                                        )
                                        drawLine(
                                            color = Color.White,
                                            start = Offset(centerX, 0f),
                                            end = Offset(centerX, totalHeight),
                                            strokeWidth = playheadWidth
                                        )
                                        drawPath(playheadCap, Color.White)

                            val isMelodyMonitoring =
                                persistentPitchController.selection == PersistentPitchSelection.Melody &&
                                    persistentPitchController.phase == PersistentPitchPhase.LISTENING &&
                                    ownsPersistentMicrophone
                            if (isMelodyMonitoring) {
                                val pitchEstimate = melodyTimelinePitchEstimate
                                var activeMelodyVisual: MelodyTimelinePitchVisual? = null
                                val overlappingMelody = melodyIndex.indicesOverlapping(playBeat, playBeat)
                                for (idx in overlappingMelody.last downTo overlappingMelody.first) {
                                    val visual = melodyIndex.items[idx]
                                    if (playBeat >= visual.beat && playBeat < visual.beat + visual.duration) {
                                        activeMelodyVisual = visual
                                        break
                                    }
                                }
                                val displayCents = melodyTimelineDisplayCents(pitchEstimate)
                                val feedbackColor = if (pitchEstimate != null) {
                                    pitchFeedbackColor(displayCents)
                                } else {
                                    Color.White
                                }
                                val haloRadius = 6.dp.toPx()
                                val markerRadius = 2.5f.dp.toPx()
                                val targetMarkerY = if (activeMelodyVisual != null) {
                                    melodyBaseY -
                                        (activeMelodyVisual.staffDegree * noteHeight) +
                                        noteHeight / 2f
                                } else {
                                    melodyBaseY
                                }
                                val measuredPitchStaffOffset = if (pitchEstimate != null) {
                                    pitchErrorToTimelineStaffSteps(
                                        animatedMelodyTimelineCentsState.value.toDouble()
                                    ).toFloat() * noteHeight
                                } else {
                                    0f
                                }
                                val rawMarkerY = targetMarkerY - measuredPitchStaffOffset
                                val markerY = rawMarkerY.coerceIn(
                                    haloRadius,
                                    (mLaneHeightPx - haloRadius).coerceAtLeast(haloRadius)
                                )

                                drawCircle(
                                    color = feedbackColor.copy(alpha = 0.28f),
                                    radius = haloRadius,
                                    center = Offset(centerX, markerY)
                                )
                                drawCircle(
                                    color = feedbackColor,
                                    radius = markerRadius,
                                    center = Offset(centerX, markerY)
                                )

                                val sampledCentsError = sampledMelodyTimelineCents
                                    ?: displayCents
                                val percentageLabel = formatPitchCentsError(sampledCentsError)
                                val percentageColor = if (pitchEstimate != null) {
                                    pitchFeedbackColor(sampledCentsError)
                                } else {
                                    Color.White
                                }
                                melodyPitchLabelPaint.apply {
                                    color = percentageColor.toArgb()
                                    textSize = 11.sp.toPx()
                                }
                                melodyPitchLabelPaint.getFontMetrics(reusablePitchLabelFontMetrics)
                                val horizontalPadding = 5.dp.toPx()
                                val verticalPadding = 2.dp.toPx()
                                val labelWidth = melodyPitchLabelPaint.measureText(percentageLabel) +
                                    horizontalPadding * 2f
                                val labelHeight = reusablePitchLabelFontMetrics.descent - reusablePitchLabelFontMetrics.ascent +
                                    verticalPadding * 2f
                                val labelRight = centerX - 8.dp.toPx()
                                val labelLeft = labelRight - labelWidth
                                val labelTop = markerY - labelHeight / 2f

                                drawRoundRect(
                                    color = Color.Black.copy(alpha = 0.76f),
                                    topLeft = Offset(labelLeft, labelTop),
                                    size = Size(labelWidth, labelHeight),
                                    cornerRadius = CornerRadius(labelHeight / 2f, labelHeight / 2f)
                                )
                                        drawContext.canvas.nativeCanvas.drawText(
                                            percentageLabel,
                                            labelRight - horizontalPadding,
                                            markerY - (reusablePitchLabelFontMetrics.ascent + reusablePitchLabelFontMetrics.descent) / 2f,
                                            melodyPitchLabelPaint
                                        )
                                    }
                                }
                            }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight(),
                        contentAlignment = if (isSimpleMode) Alignment.Center else Alignment.TopCenter
                    ) {
                        if (isSimpleMode) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                PlaybackMelodyFollow(
                                    beatState = trackedBeat,
                                    section = section,
                                    melody = melody,
                                    activeEventIndex = activeEventIndex,
                                    isSimpleMode = isSimpleMode,
                                    useRelativeIonianContext = useRelativeIonianContext,
                                    ionianContextKey = ionianContextKey,
                                    currentChord = currentChord
                                ) { follow ->
                                    PlaybackRootOnlyMelodyRow(
                                        currentPitch = follow.pitch,
                                        currentLabel = follow.currentLabel,
                                        functionText = follow.functionText,
                                        functionColor = follow.functionColor,
                                        onPreviewPitch = ::playSingleNotePreview,
                                        onSingPitch = ::openSingleMelodySingingTarget
                                    )
                                }
                                Spacer(Modifier.height(PLAYBACK_CARD_ROW_SPACING))
                                val currentIntervalPitch = chordRootIntervalState?.currentIntervalPitch
                                val previousIntervalPitch = chordRootIntervalState?.previousIntervalPitch
                                val previousRootLabel = if (useRelativeIonianContext && previousIntervalPitch != null) {
                                    ionianContextDegreeLabel(previousIntervalPitch, ionianContextKey)
                                } else {
                                    chordRootIntervalState?.previousDegreeLabel.orEmpty()
                                }
                                PlaybackRootOnlyRow(
                                    previousPitch = previousIntervalPitch,
                                    currentPitch = currentIntervalPitch,
                                    previousLabel = previousRootLabel,
                                    currentLabel = currentRootDegreeLabel,
                                    interval = chordRootIntervalState?.interval,
                                    onPreviewPitch = { pitch ->
                                        playCardPreview(listOf(tessituraPreviewMidi(pitch.toAudioNoteNumber())))
                                    },
                                    onPreviewInterval = ::playIntervalPreview,
                                    onSingCurrent = {
                                        if (currentRootPreviewAudioNote > 0) {
                                            requestSingingTargets(
                                                SingingTargetRequest(
                                                    first = SingingTargetNote(
                                                        currentRootPreviewAudioNote,
                                                        currentRootDegreeLabel
                                                    ),
                                                    second = null,
                                                    requestId = 0
                                                )
                                            )
                                        }
                                    },
                                    onSingInterval = {
                                        if (previousIntervalPitch != null && currentIntervalPitch != null) {
                                            requestSingingTargets(
                                                SingingTargetRequest(
                                                    first = SingingTargetNote(
                                                        intervalPreviewNote(previousIntervalPitch),
                                                        previousRootLabel
                                                    ),
                                                    second = SingingTargetNote(
                                                        intervalPreviewNote(currentIntervalPitch),
                                                        currentRootDegreeLabel
                                                    ),
                                                    requestId = 0
                                                )
                                            )
                                        }
                                    },
                                    showPitchGauge = resolvedPersistentPitchTarget?.position ==
                                        PersistentPitchCardPosition.SimpleRoot,
                                    pitchGaugeResult = persistentPitchGaugeResult,
                                    pitchGaugeLabel = resolvedPersistentPitchTarget?.label.orEmpty()
                                )
                                Spacer(Modifier.height(PLAYBACK_CARD_ROW_SPACING))
                                PlaybackRootScrubBar(
                                    beat = trackedBeat,
                                    scrubBeat = if (isScrubbing) currentBeat else null,
                                    startBeat = timeline.startBeat,
                                    endBeat = endBeat,
                                    onScrub = ::scrubTo,
                                    onScrubFinished = ::finishScrubbing
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = PLAYBACK_CARD_STACK_TOP_INSET),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Top
                            ) {
                                PlaybackMelodyFollow(
                                    beatState = trackedBeat,
                                    section = section,
                                    melody = melody,
                                    activeEventIndex = activeEventIndex,
                                    isSimpleMode = isSimpleMode,
                                    useRelativeIonianContext = useRelativeIonianContext,
                                    ionianContextKey = ionianContextKey,
                                    currentChord = currentChord
                                ) { follow ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(PLAYBACK_MELODY_FUNCTION_CAPTION_HEIGHT),
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Spacer(Modifier.width(PLAYBACK_ROW_LABEL_WIDTH + PLAYBACK_ROW_LABEL_GAP))
                                        Row(Modifier.weight(1f).fillMaxHeight()) {
                                            Spacer(Modifier.weight(1f))
                                            PlaybackMelodyFunctionCaption(
                                                text = if (follow.pitch != null) follow.functionText else "",
                                                color = follow.functionColor,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.weight(2f))
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().height(PLAYBACK_MELODY_ROW_HEIGHT),
                                        horizontalArrangement = Arrangement.spacedBy(PLAYBACK_ROW_LABEL_GAP),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PlaybackRowLabel("Melody")
                                        PlaybackMelodyRow(
                                            currentPitch = follow.pitch,
                                            currentLabel = follow.currentLabel,
                                            intervalState = follow.intervalState,
                                            pitchCards = follow.pitchCards,
                                            displayMode = follow.displayMode,
                                            onPlayPitch = ::playSingleNotePreview,
                                            onSingPitch = ::openSingleMelodySingingTarget,
                                            functionText = follow.functionText,
                                            onPlayInterval = { state ->
                                                playIntervalPreview(state.previous, state.current)
                                            },
                                            onSingInterval = { state ->
                                                requestSingingTargets(
                                                    SingingTargetRequest(
                                                        first = SingingTargetNote(
                                                            intervalPreviewNote(state.previous),
                                                            follow.previousLabel
                                                        ),
                                                        second = SingingTargetNote(
                                                            intervalPreviewNote(state.current),
                                                            follow.currentLabel
                                                        ),
                                                        requestId = 0
                                                    )
                                                )
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                // A rest, or a chord whose root will not resolve, empties these
                                // rows but does not remove them: the captions and the row heights
                                // stay put so the stack never shifts and the fader beside it
                                // always ends level with the chord-tone cards.
                                val romanDisplay = remember(soundingChord, activeKey, useRelativeIonianContext, ionianContextKey) {
                                    soundingChord?.let { chord ->
                                        val symbol = if (useRelativeIonianContext) ChordInterpreter.getRelativeIonianRomanSymbol(chord, activeKey, ionianContextKey) else ChordInterpreter.getRomanSymbol(chord, activeKey)
                                        RomanNumeralDisplay.fromChord(symbol, chord["borrowed"])
                                    }
                                }
                                val interpretation = currentChordInterpretation
                                val notes = interpretation?.midi.orEmpty()
                                val rootMidi = interpretation?.rootMidi ?: 0
                                val spelledRoot = currentChordSpelledRoot
                                // The card plays the chord as written, at the song's own
                                // tempo. The tempo and arpeggio knobs steer the transport,
                                // not the cards, so neither is read here.
                                val chordDurationMs = remember(soundingChord, baseBpm) {
                                    soundingChord?.let { chord ->
                                        val chordDurationBeats = (chord["duration"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
                                        remainingPlaybackDurationMs(chordDurationBeats, 0.0, baseBpm.toDouble())
                                    }
                                }
                                val previewNotes = notes
                                val degreeSpacing = when { notes.size >= 7 -> 2.dp; notes.size >= 5 -> 4.dp; else -> 6.dp }
                                val degreeFontSize = when { notes.size >= 7 -> 24.sp; notes.size >= 5 -> 26.sp; else -> 28.sp }

                                Spacer(Modifier.height(PLAYBACK_CARD_ROW_SPACING))
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(PLAYBACK_CHORD_ROW_HEIGHT),
                                    horizontalArrangement = Arrangement.spacedBy(PLAYBACK_ROW_LABEL_GAP),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PlaybackRowLabel("Chord")
                                    if (romanDisplay != null) {
                                        Button(
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                chordDurationMs?.let { playCardPreview(previewNotes, durationMs = it) }
                                            },
                                            enabled = chordDurationMs != null,
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                            shape = RoundedCornerShape(14.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                RomanNumeralText(display = romanDisplay, fontSize = 32.sp, modifier = Modifier.fillMaxWidth(), minFontSize = 12.sp)
                                            }
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                                Spacer(Modifier.height(PLAYBACK_CARD_ROW_SPACING))
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(PLAYBACK_CHORD_TONE_ROW_HEIGHT),
                                    horizontalArrangement = Arrangement.spacedBy(PLAYBACK_ROW_LABEL_GAP),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PlaybackRowLabel("Chord Tones")
                                    // Degrees are measured from the chord root, so without one
                                    // there is nothing to label: hold the row empty instead.
                                    val toneCards = if (rootMidi > 0) notes else emptyList()
                                    Row(
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                        horizontalArrangement = Arrangement.spacedBy(degreeSpacing),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (toneCards.isEmpty()) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                        toneCards.forEachIndexed { index, note ->
                                            // Chord-tone cards describe the chord's internal structure, so
                                            // their degrees always stay relative to the effective chord root.
                                            val cardTarget = currentChordToneTargets.getOrNull(index)
                                            val internalLabel = cardTarget?.label
                                                ?: interpretation?.toneLabels?.getOrNull(index).orEmpty()
                                            val previewNote = cardTarget?.sourceMidi
                                                ?: if (useRelativeIonianContext) (spelledRoot?.let { ionianContextPreviewAudioNote(note, it, ionianContextKey) } ?: ionianContextPreviewAudioNote(note, ionianContextKey)) ?: note else note
                                            Surface(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                                    .semantics { contentDescription = "Play scale degree $internalLabel. Double tap to sing it back." }
                                                    .combinedClickable(
                                                        onClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            playCardPreview(listOf(tessituraPreviewMidi(previewNote)))
                                                        },
                                                        onDoubleClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            requestSingingTargets(
                                                                SingingTargetRequest(
                                                                    first = SingingTargetNote(previewNote, internalLabel),
                                                                    second = null,
                                                                    requestId = 0
                                                                )
                                                            )
                                                        }
                                                    ),
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                border = BorderStroke(
                                                    width = 1.dp,
                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                                )
                                            ) {
                                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                    ScaleDegreeText(label = internalLabel, fontSize = degreeFontSize, modifier = Modifier.fillMaxWidth(), minFontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Top
                    ) {
                        PlaybackDial(
                            label = "Tempo",
                            valueLabel = "${tempoPercent.roundToInt()}%",
                            value = tempoPercent,
                            onValueChange = onTempoPercentChange,
                            valueRange = 0f..200f,
                            steps = 200,
                            onTap = { onTempoPercentChange(DEFAULT_PLAYBACK_TEMPO_PERCENT) },
                            defaultValue = DEFAULT_PLAYBACK_TEMPO_PERCENT,
                            modifier = Modifier.weight(1f).testTag(PLAYBACK_TEMPO_DIAL_TEST_TAG)
                        )
                        if (!isSimpleMode) {
                            PlaybackDial(
                                label = "Arpeggiate\n(cycles per beat)",
                                valueLabel = if (rootPulsesEnabled) {
                                    "Off"
                                } else {
                                    PLAYBACK_ARPEGGIO_OPTIONS[effectiveArpeggioIndex].label
                                },
                                value = effectiveArpeggioIndex.toFloat(),
                                onValueChange = {
                                    onArpeggioOptionIndexChange(
                                        it.roundToInt().coerceIn(PLAYBACK_ARPEGGIO_OPTIONS.indices)
                                    )
                                },
                                valueRange = 0f..PLAYBACK_ARPEGGIO_OPTIONS.lastIndex.toFloat(),
                                steps = PLAYBACK_ARPEGGIO_OPTIONS.lastIndex,
                                onTap = {
                                    onArpeggioOptionIndexChange(DEFAULT_PLAYBACK_ARPEGGIO_OPTION_INDEX)
                                },
                                defaultValue = DEFAULT_PLAYBACK_ARPEGGIO_OPTION_INDEX.toFloat(),
                                modifier = Modifier.weight(1f),
                                enabled = !rootPulsesEnabled
                            )
                        }
                        val melodyPercent = (melodyChordBalance * 100f).roundToInt()
                        val chordPercent = 100 - melodyPercent
                        PlaybackDial(
                            label = "Melody / Chord\nVolume Mix",
                            valueLabel = "$melodyPercent / $chordPercent",
                            value = melodyChordBalance,
                            onValueChange = onMelodyChordBalanceChange,
                            valueRange = 0f..1f,
                            steps = 100,
                            ringLabels = PLAYBACK_MIX_RING_LABELS,
                            onTap = { onMelodyChordBalanceChange(DEFAULT_MELODY_CHORD_BALANCE) },
                            defaultValue = DEFAULT_MELODY_CHORD_BALANCE,
                            bipolarFromDefault = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    persistentPitchController.errorMessage?.let { message ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    playbackState.error?.let { message ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
