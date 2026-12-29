package com.acquiring.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

internal const val PLAYBACK_SCREEN_TEST_TAG = "PlaybackScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackDestination(
    song: Song,
    sections: Map<String, ExtractedSection>,
    selectedSectionId: String?,
    onSectionChange: (String) -> Unit,
    currentWaveform: AudioEngine.Waveform,
    onWaveformChange: (AudioEngine.Waveform) -> Unit,
    globalTranspose: Int,
    playbackTempoPercent: Float,
    onPlaybackTempoPercentChange: (Float) -> Unit,
    playbackArpeggioOptionIndex: Int,
    onPlaybackArpeggioOptionIndexChange: (Int) -> Unit,
    rootDegreeCue: PlaybackRootDegreeCue,
    onRootDegreeCueChange: (PlaybackRootDegreeCue) -> Unit,
    onTransposeChange: (Int) -> Unit,
    onArtistClick: (String) -> Unit,
    onShowSongInfo: () -> Unit,
    onSingingTargetsRequested: (SingingTargetRequest) -> Unit,
    octaveOffset: Int,
    persistentPitchSource: PitchSource,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    singingDockExpanded: Boolean = false,
    stopPersistentSignal: Int = 0,
    onPersistentMonitoringChange: (Boolean) -> Unit = {},
    onRequestCollapseDock: () -> Unit = {},
    initialPassage: Pair<Double,Double>? = null,
    playOnceKey: String? = null,
    autoStart: Boolean = false,
    onSectionComplete: (String) -> Unit = {},
    playbackSessionKey: String? = null,
    onPreviousSong: (() -> Unit)? = null,
    onNextSong: (() -> Unit)? = null,
    previousSongEnabled: Boolean = true,
    nextSongEnabled: Boolean = true,
    playbackSettings: SongPlaybackSettingsViewModel? = null
) {
    val sectionsInSongOrder = remember(sections) { sections.sectionsInSongOrder() }
    val songIonianKey = remember(sectionsInSongOrder) {
        songRelativeIonianKey(sectionsInSongOrder.map { it.value })
    }
    val sectionFacts = remember(sectionsInSongOrder, songIonianKey) {
        sectionsInSongOrder.map { (id, section) -> id to sectionPlaybackFacts(section, songIonianKey) }
    }
    val selectedSectionKey = selectedSectionId
        ?.takeIf { selectedId -> sectionsInSongOrder.any { it.key == selectedId } }
        ?: sectionsInSongOrder.firstOrNull()?.key
        ?: sections.keys.firstOrNull()
    val selectedSection = sections[selectedSectionKey]
        ?: sectionsInSongOrder.firstOrNull()?.value
        ?: sections.values.first()
    var isSimpleMode by rememberSaveable(song.slug) { mutableStateOf(false) }
    var playbackUiPage by rememberSaveable { mutableStateOf(PlaybackUiPage.STANDARD) }
    var localLockInMajor by rememberSaveable(song.slug) { mutableStateOf(false) }
    var playbackKeyDisplay by remember { mutableStateOf<PlaybackKeyDisplay?>(null) }
    var localVoiceVolume by rememberSaveable(song.slug) { mutableStateOf(DEFAULT_PLAYBACK_VOICE_VOLUME) }
    var localLoopSection by rememberSaveable(song.slug) { mutableStateOf(DEFAULT_LOOP_SECTION) }
    var localMelodyChordBalance by remember(song.slug) { mutableStateOf(DEFAULT_MELODY_CHORD_BALANCE) }
    val useRelativeIonianContext = playbackSettings?.lockInMajor ?: localLockInMajor
    val voiceVolume = playbackSettings?.voiceVolume ?: localVoiceVolume
    val loopSection = playbackSettings?.loopSection ?: localLoopSection
    val melodyChordBalance = playbackSettings?.melodyChordBalance ?: localMelodyChordBalance
    val onLockInMajorChange: (Boolean) -> Unit = { value ->
        if (playbackSettings != null) playbackSettings.updateLockInMajor(value) else localLockInMajor = value
    }
    val onVoiceVolumeChange: (Float) -> Unit = { value ->
        if (playbackSettings != null) playbackSettings.updateVoiceVolume(value) else localVoiceVolume = value
    }
    val onLoopSectionChange: (Boolean) -> Unit = { value ->
        if (playbackSettings != null) playbackSettings.updateLoopSection(value) else localLoopSection = value
    }
    val onMelodyChordBalanceChange: (Float) -> Unit = { value ->
        if (playbackSettings != null) playbackSettings.updateMelodyChordBalance(value) else localMelodyChordBalance = value
    }
    var continueIntoNextSection by remember { mutableStateOf(false) }
    val sectionContinuation = remember(
        sectionFacts,
        selectedSectionKey,
        loopSection,
        playOnceKey,
        playbackTempoPercent,
        song.slug
    ) {
        if (loopSection || playOnceKey != null) {
            emptyList()
        } else {
            songSectionContinuation(
                sectionFacts,
                selectedSectionKey.orEmpty(),
                song.slug,
                playbackTempoPercent
            )
        }
    }
    val selectedFacts = sectionFacts.firstOrNull { it.first == selectedSectionKey }?.second
        ?: sectionPlaybackFacts(selectedSection, songIonianKey)
    val context = LocalContext.current
    LaunchedEffect(context, selectedSectionKey, useRelativeIonianContext) {
        PlaybackFrameRate.apply(context)
    }
    var showTitleSheet by remember { mutableStateOf(false) }
    var showPlaybackHelp by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var playEnabled by remember { mutableStateOf(false) }
    var isPersistentMonitoring by remember { mutableStateOf(false) }
    val playAction = remember { arrayOf({}) }
    val resetAction = remember { arrayOf({}) }
    val homeNoteAction = remember(selectedSectionKey) { arrayOf({}) }
    val homeChordAction = remember(selectedSectionKey) { arrayOf({}) }
    val homeNoteDroneAction = remember(selectedSectionKey) { arrayOf({}) }
    val homeChordDroneAction = remember(selectedSectionKey) { arrayOf({}) }
    val droneKey by AudioEngine.droneKey.collectAsState()
    val persistentToggle = remember { arrayOf({}) }
    val persistentStop = remember { arrayOf({}) }
    val playbackArtistLabel = song.artist?.takeIf { it.isNotBlank() }?.let { song.displayArtist }
    val playbackTitleText = buildString {
        append(song.displayTitle)
        if (playbackArtistLabel != null) {
            append(" by ")
            append(playbackArtistLabel)
        }
    }
    val backgroundPlayback by PlaybackController.backgroundPlayback.collectAsState()
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // Playback still works in the background without it; only the controls are hidden.
        if (!granted) {
            Toast.makeText(context, R.string.playback_background_notifications_off, Toast.LENGTH_LONG).show()
        }
    }
    val onBackgroundPlaybackChange: (Boolean) -> Unit = { enabled ->
        PlaybackController.setBackgroundPlayback(context, enabled)
        if (enabled && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(playbackTitleText, song.displayTitle, playbackArtistLabel) {
        PlaybackController.setNowPlaying(song.displayTitle, playbackArtistLabel)
    }
    // Start while the app is visible; Android 12+ refuses foreground starts from the background.
    LaunchedEffect(backgroundPlayback, isPlaying) {
        if (backgroundPlayback && isPlaying) PlaybackMediaService.start(context)
    }
    LaunchedEffect(isPersistentMonitoring) {
        onPersistentMonitoringChange(isPersistentMonitoring)
        if (isPersistentMonitoring) onRequestCollapseDock()
    }
    var handledStopSignal by remember { mutableStateOf(stopPersistentSignal) }
    LaunchedEffect(stopPersistentSignal) {
        if (stopPersistentSignal == handledStopSignal) return@LaunchedEffect
        handledStopSignal = stopPersistentSignal
        persistentStop[0]()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag(PLAYBACK_SCREEN_TEST_TAG)
        ) {
            PlaybackScreenHeader(
                titleText = playbackTitleText.takeUnless {
                    isSimpleMode && playbackUiPage == PlaybackUiPage.STANDARD
                },
                onBack = onBack,
                onTitleClick = { showTitleSheet = true },
                useRelativeIonianContext = useRelativeIonianContext,
                onLockInMajorChange = onLockInMajorChange,
                keyDisplay = playbackKeyDisplay,
                onPlayHomeNote = { homeNoteAction[0]() },
                onPlayHomeChord = { homeChordAction[0]() },
                noteDroneOn = droneKey == HOME_NOTE_DRONE_KEY,
                chordDroneOn = droneKey == HOME_CHORD_DRONE_KEY,
                onToggleHomeNoteDrone = { homeNoteDroneAction[0]() },
                onToggleHomeChordDrone = { homeChordDroneAction[0]() },
                isMonitoring = isPersistentMonitoring,
                onToggleMonitoring = { persistentToggle[0]() },
                onJumpToPassage = initialPassage?.let { passage ->
                    { PlaybackController.seek(passage.first, resume = false) }
                },
                onShowHelp = { showPlaybackHelp = true },
                backgroundPlayback = backgroundPlayback,
                onBackgroundPlaybackChange = onBackgroundPlaybackChange,
                isConoscopicPage = playbackUiPage == PlaybackUiPage.CONOSCOPIC,
                onToggleConoscopicPage = {
                    playbackUiPage = if (playbackUiPage == PlaybackUiPage.CONOSCOPIC) {
                        PlaybackUiPage.STANDARD
                    } else {
                        PlaybackUiPage.CONOSCOPIC
                    }
                }
            )

            PlaybackTab(
                playOnceKey = playOnceKey,
                autoStart = autoStart || continueIntoNextSection,
                onSectionComplete = onSectionComplete,
                section = selectedSection,
                facts = selectedFacts,
                sectionContinuation = sectionContinuation,
                onEnginePerformance = { performanceId ->
                    val prefix = "${song.slug}:"
                    if (performanceId.startsWith(prefix)) {
                        val sectionId = performanceId.removePrefix(prefix)
                        if (sectionId != selectedSectionKey && sections.containsKey(sectionId)) {
                            onSectionChange(sectionId)
                        }
                    }
                },
                initialPassage = initialPassage,
                isSimpleMode = isSimpleMode,
                onSimpleModeChange = { isSimpleMode = it },
                playbackUiPage = playbackUiPage,
                useRelativeIonianContext = useRelativeIonianContext,
                songIonianKey = songIonianKey,
                currentWaveform = currentWaveform,
                onWaveformChange = onWaveformChange,
                onKeyDisplayChange = { playbackKeyDisplay = it },
                onHomeReferenceActions = { note, chord ->
                    homeNoteAction[0] = note
                    homeChordAction[0] = chord
                },
                onHomeDroneActions = { note, chord ->
                    homeNoteDroneAction[0] = note
                    homeChordDroneAction[0] = chord
                },
                globalTranspose = globalTranspose,
                tempoPercent = playbackTempoPercent,
                onTempoPercentChange = onPlaybackTempoPercentChange,
                arpeggioOptionIndex = playbackArpeggioOptionIndex,
                onArpeggioOptionIndexChange = onPlaybackArpeggioOptionIndexChange,
                rootDegreeCue = rootDegreeCue,
                onRootDegreeCueChange = onRootDegreeCueChange,
                voiceVolume = voiceVolume,
                loopSection = loopSection,
                melodyChordBalance = melodyChordBalance,
                onMelodyChordBalanceChange = onMelodyChordBalanceChange,
                onSectionFinished = {
                    val next = nextSectionInSongOrder(
                        sectionsInSongOrder.map { it.key },
                        selectedSectionKey.orEmpty()
                    )
                    if (next == null || next == selectedSectionKey) {
                        PlaybackController.play()
                    } else {
                        continueIntoNextSection = true
                        onSectionChange(next)
                    }
                },
                onAutoStartConsumed = { continueIntoNextSection = false },
                onSingingTargetsRequested = onSingingTargetsRequested,
                octaveOffset = octaveOffset,
                sessionKey = playbackSessionKey ?: "${song.slug}:${selectedSectionKey.orEmpty()}",
                persistentPitchSource = persistentPitchSource,
                modifier = Modifier.weight(1f),
                onTransportActions = { playing, enabled, play, reset ->
                    playAction[0] = play
                    resetAction[0] = reset
                    if (isPlaying != playing) isPlaying = playing
                    if (playEnabled != enabled) playEnabled = enabled
                },
                onPersistentPracticeActions = { active, toggle, stop ->
                    persistentToggle[0] = toggle
                    persistentStop[0] = stop
                    if (isPersistentMonitoring != active) isPersistentMonitoring = active
                }
            )

            PlaybackTransportBar(
                showSecondaryRow = !singingDockExpanded,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                currentWaveform = currentWaveform,
                onWaveformChange = onWaveformChange,
                transpose = globalTranspose,
                onTransposeChange = onTransposeChange,
                onReset = { resetAction[0]() },
                resetEnabled = true,
                isPlaying = isPlaying,
                playEnabled = playEnabled,
                onPlay = { playAction[0]() },
                onShowSongInfo = onShowSongInfo,
                isSimpleMode = isSimpleMode,
                onSimpleModeChange = { isSimpleMode = it },
                sectionOptions = sectionsInSongOrder.map { it.key to it.value.safeSectionName },
                selectedSectionId = selectedSectionKey.orEmpty(),
                selectedSectionLabel = selectedSection.safeSectionName,
                onSectionChange = onSectionChange,
                rootDegreeCue = rootDegreeCue,
                onRootDegreeCueChange = onRootDegreeCueChange,
                voiceVolume = voiceVolume,
                onVoiceVolumeChange = onVoiceVolumeChange,
                loopSection = loopSection,
                onLoopSectionChange = { onLoopSectionChange(it) },
                onPreviousSong = onPreviousSong,
                onNextSong = onNextSong,
                previousSongEnabled = previousSongEnabled,
                nextSongEnabled = nextSongEnabled
            )
        }
        if (showPlaybackHelp) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f))
                    .clickable { showPlaybackHelp = false }
                    .semantics { contentDescription = "Playback help overlay" }
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Playback help",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Divider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                        PlaybackHelpTip(
                            heading = "Cards & live pitch",
                            body = "Tap a card to hear it. Double-tap to sing it back. Use the microphone button for live pitch practice."
                        )
                        PlaybackHelpTip(
                            heading = "Dials & timeline",
                            body = "Drag dials vertically or horizontally for fine adjustments, or tap a dial to reset it. Swipe the timeline to scrub."
                        )
                        PlaybackHelpTip(
                            heading = "Singing dock",
                            body = "The singing dock\u2019s octave offset moves targets only. Expand the dock from its handle without starting the microphone."
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Tap anywhere to dismiss without activating a control.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (showTitleSheet) {
            ModalBottomSheet(onDismissRequest = { showTitleSheet = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = song.displayTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            if (playbackArtistLabel != null) {
                                Text(
                                    text = playbackArtistLabel,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = playbackTitleText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    }
                    val artistQuery = song.artist?.takeIf { it.isNotBlank() }
                    if (playbackArtistLabel != null && artistQuery != null) {
                        TextButton(
                            onClick = {
                                showTitleSheet = false
                                onArtistClick(artistQuery)
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "More by $playbackArtistLabel",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaybackHelpTip(heading: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
