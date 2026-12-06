package com.acquiring.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlin.math.roundToInt

internal val PLAYBACK_TRANSPORT_CONTROL = 44.dp
internal val PLAYBACK_TRANSPORT_SELECTOR = 72.dp
internal val PLAYBACK_TRANSPORT_PLAY = 88.dp
internal val PLAYBACK_TRANSPORT_GAP = 6.dp
internal val PLAYBACK_TRANSPORT_WIDTH = 376.dp
internal val PLAYBACK_SECTION_LOOP_WIDTH = 56.dp
internal const val PLAYBACK_SECTION_LOOP_TEST_TAG = "PlaybackSectionLoop"
internal val PLAYBACK_TRANSPORT_CORNER = 10.dp
internal const val PLAYBACK_VOICE_BUTTON_TEST_TAG = "PlaybackVoiceControls"
internal const val PLAYBACK_VOICE_VOLUME_TEST_TAG = "PlaybackVoiceVolume"

private val PLAYBACK_TRANSPORT_MAX_WIDTH = 460.dp

@Composable
internal fun playbackTransportOutline(): BorderStroke =
    BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f))

@Composable
private fun playbackTransportActiveOutline(): BorderStroke =
    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))

@Composable
internal fun PlaybackTransportIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    prominent: Boolean = false,
    width: Dp? = PLAYBACK_TRANSPORT_CONTROL,
    active: Boolean = false,
    content: @Composable () -> Unit
) {
    val sizeModifier = if (width != null) {
        modifier.size(width = width, height = PLAYBACK_TRANSPORT_CONTROL)
    } else {
        modifier.height(PLAYBACK_TRANSPORT_CONTROL)
    }
    val containerColor by animateColorAsState(
        targetValue = when {
            prominent -> MaterialTheme.colorScheme.primary
            active -> MaterialTheme.colorScheme.primaryContainer
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 150),
        label = "transportBtnBg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            prominent -> MaterialTheme.colorScheme.onPrimary
            active -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 150),
        label = "transportBtnFg"
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = sizeModifier,
        shape = RoundedCornerShape(PLAYBACK_TRANSPORT_CORNER),
        color = containerColor,
        contentColor = contentColor,
        border = when {
            prominent -> null
            active -> playbackTransportActiveOutline()
            else -> playbackTransportOutline()
        }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = if (width != null) {
                Modifier.size(width, PLAYBACK_TRANSPORT_CONTROL)
            } else {
                Modifier.fillMaxWidth().height(PLAYBACK_TRANSPORT_CONTROL)
            }
        ) {
            content()
        }
    }
}

@Composable
internal fun PlaybackOutlinedSelector(
    label: String,
    modifier: Modifier = Modifier,
    width: Dp? = PLAYBACK_TRANSPORT_SELECTOR,
    caption: String? = null,
    usesSubheadline: Boolean = false,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    testTag: String,
    stateDescription: String = label,
    active: Boolean = false,
    menuContent: @Composable () -> Unit
) {
    val sizedModifier = if (width == null) modifier.fillMaxWidth() else modifier.width(width)
    val containerColor by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(durationMillis = 150),
        label = "selectorBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 150),
        label = "selectorFg"
    )
    Box(modifier = sizedModifier) {
        Surface(
            onClick = { onExpandedChange(!expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .height(PLAYBACK_TRANSPORT_CONTROL)
                .testTag(testTag)
                .semantics {
                    contentDescription = caption ?: label
                    this.stateDescription = stateDescription
                    role = Role.Button
                },
            shape = RoundedCornerShape(PLAYBACK_TRANSPORT_CORNER),
            color = containerColor,
            contentColor = contentColor,
            border = if (active) playbackTransportActiveOutline() else playbackTransportOutline()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PLAYBACK_TRANSPORT_CONTROL)
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (caption != null) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalContentColor.current.copy(alpha = 0.78f),
                        maxLines = 1
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1
                    )
                } else {
                    Text(
                        text = label,
                        style = if (usesSubheadline) {
                            MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
                        } else {
                            MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        menuContent()
    }
}

@Composable
internal fun PlaybackTransportBar(
    showSecondaryRow: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    currentWaveform: AudioEngine.Waveform,
    onWaveformChange: (AudioEngine.Waveform) -> Unit,
    transpose: Int,
    onTransposeChange: (Int) -> Unit,
    onReset: () -> Unit,
    resetEnabled: Boolean,
    isPlaying: Boolean,
    playEnabled: Boolean,
    onPlay: () -> Unit,
    onShowSongInfo: () -> Unit,
    isSimpleMode: Boolean,
    onSimpleModeChange: (Boolean) -> Unit,
    sectionOptions: List<Pair<String, String>>,
    selectedSectionId: String,
    selectedSectionLabel: String,
    onSectionChange: (String) -> Unit,
    rootDegreeCue: PlaybackRootDegreeCue = PlaybackRootDegreeCue.OFF,
    onRootDegreeCueChange: (PlaybackRootDegreeCue) -> Unit = {},
    voiceVolume: Float = DEFAULT_PLAYBACK_VOICE_VOLUME,
    onVoiceVolumeChange: (Float) -> Unit = {},
    loopSection: Boolean = DEFAULT_LOOP_SECTION,
    onLoopSectionChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    onPreviousSong: (() -> Unit)? = null,
    onNextSong: (() -> Unit)? = null,
    previousSongEnabled: Boolean = true,
    nextSongEnabled: Boolean = true
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Divider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = PLAYBACK_TRANSPORT_MAX_WIDTH)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(PLAYBACK_TRANSPORT_GAP)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PLAYBACK_TRANSPORT_GAP),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlaybackTransportIconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleFavorite()
                        },
                        active = isFavorite,
                        modifier = Modifier
                            .testTag(PLAYBACK_FAVORITE_STAR_TEST_TAG)
                            .semantics {
                                contentDescription = if (isFavorite) {
                                    "Remove from ${PlaylistIds.FAVORITES_NAME}"
                                } else {
                                    "Add to ${PlaylistIds.FAVORITES_NAME}"
                                }
                                stateDescription = if (isFavorite) "Favorited" else "Not favorited"
                                role = Role.Button
                            }
                    ) {
                        Icon(
                            imageVector = if (isFavorite) {
                                Icons.Filled.Star
                            } else {
                                ImageVector.vectorResource(R.drawable.ic_star_outline)
                            },
                            contentDescription = null,
                            tint = if (isFavorite) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                LocalContentColor.current
                            },
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    PlaybackInstrumentMenu(
                        selectedInstrument = currentWaveform,
                        onInstrumentSelected = onWaveformChange
                    )
                    PlaybackTransposeMenu(
                        transpose = transpose,
                        onTransposeSelected = onTransposeChange,
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(min = 60.dp)
                    )
                    PlaybackVoiceControls(
                        cue = rootDegreeCue,
                        onCueChange = onRootDegreeCueChange,
                        volume = voiceVolume,
                        onVolumeChange = onVoiceVolumeChange,
                        width = PLAYBACK_TRANSPORT_CONTROL
                    )
                    PlaybackTransportIconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onReset()
                        },
                        enabled = resetEnabled,
                        modifier = Modifier.semantics { contentDescription = "Reset" }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(19.dp))
                    }
                    PlaybackTransportIconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPlay()
                        },
                        enabled = playEnabled,
                        prominent = true,
                        width = null,
                        modifier = Modifier
                            .weight(1.25f)
                            .widthIn(min = 72.dp)
                            .semantics {
                                contentDescription = if (isPlaying) "Pause" else "Play"
                            }
                    ) {
                        if (isPlaying) {
                            val iconTint = LocalContentColor.current
                            Canvas(modifier = Modifier.size(18.dp)) {
                                val barWidth = size.width * 0.28f
                                val barHeight = size.height * 0.78f
                                val top = (size.height - barHeight) / 2f
                                val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                drawRoundRect(
                                    color = iconTint,
                                    topLeft = Offset(size.width * 0.16f, top),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = radius
                                )
                                drawRoundRect(
                                    color = iconTint,
                                    topLeft = Offset(size.width * 0.56f, top),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = radius
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
                if (showSecondaryRow || onPreviousSong != null || onNextSong != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PLAYBACK_TRANSPORT_GAP),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showSecondaryRow) {
                            PlaybackTransportIconButton(
                                onClick = onShowSongInfo,
                                modifier = Modifier
                                    .testTag(PLAYBACK_INFO_BUTTON_TEST_TAG)
                                    .semantics { contentDescription = "Song information" }
                            ) {
                                Icon(
                                    Icons.Outlined.Info,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            PlaybackModeSelector(
                                isSimpleMode = isSimpleMode,
                                onSimpleModeChange = onSimpleModeChange
                            )
                            if (sectionOptions.size > 1) {
                                PlaybackSectionSelector(
                                    options = sectionOptions,
                                    selectedSectionId = selectedSectionId,
                                    selectedSectionLabel = selectedSectionLabel,
                                    onSectionChange = onSectionChange,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            PlaybackSectionLoopToggle(
                                loopSection = loopSection,
                                onToggle = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onLoopSectionChange(!loopSection)
                                }
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                        onPreviousSong?.let { previous ->
                            PlaybackTransportIconButton(
                                onClick = previous,
                                enabled = previousSongEnabled,
                                modifier = Modifier
                                    .testTag("PlaybackPreviousSong")
                                    .semantics { contentDescription = "Previous song" }
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowLeft,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        onNextSong?.let { next ->
                            PlaybackTransportIconButton(
                                onClick = next,
                                enabled = nextSongEnabled,
                                modifier = Modifier
                                    .testTag("PlaybackNextSong")
                                    .semantics { contentDescription = "Next song" }
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaybackModeSelector(
    isSimpleMode: Boolean,
    onSimpleModeChange: (Boolean) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val label = if (isSimpleMode) "Root" else "Full"
    PlaybackOutlinedSelector(
        label = label,
        caption = null,
        width = 64.dp,
        active = isSimpleMode,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        testTag = PLAYBACK_MODE_SWITCH_TEST_TAG,
        stateDescription = if (isSimpleMode) "Root Only" else "Full Chords"
    ) {
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Full Chords",
                        fontWeight = if (!isSimpleMode) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (!isSimpleMode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                },
                leadingIcon = { RadioButton(selected = !isSimpleMode, onClick = null) },
                onClick = {
                    onSimpleModeChange(false)
                    expanded = false
                }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Root Only",
                        fontWeight = if (isSimpleMode) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSimpleMode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                },
                leadingIcon = { RadioButton(selected = isSimpleMode, onClick = null) },
                onClick = {
                    onSimpleModeChange(true)
                    expanded = false
                }
            )
        }
    }
}

private val voiceOptionGroups = listOf(
    "Melody" to listOf(
        PlaybackRootDegreeCue.MELODY_FUNCTION,
        PlaybackRootDegreeCue.MELODY_CHORD_TONE
    ),
    "Chord" to listOf(
        PlaybackRootDegreeCue.SPOKEN_NUMBER,
        PlaybackRootDegreeCue.SUNG_NUMBER_WITH_DETAILS
    ),
    "Pulses" to listOf(
        PlaybackRootDegreeCue.ROOT_PULSES,
        PlaybackRootDegreeCue.HARMONIC_DISTANCE
    )
)

@Composable
private fun VoiceSectionHeading(title: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() }
        )
        Divider(
            modifier = Modifier.padding(top = 3.dp),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        )
    }
}

@Composable
private fun VoiceOptionRow(
    option: PlaybackRootDegreeCue,
    selectedCue: PlaybackRootDegreeCue,
    onSelect: (PlaybackRootDegreeCue) -> Unit
) {
    val isSelected = option == selectedCue
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    Color.Transparent
                }
            )
            .heightIn(min = 44.dp)
            .clickable { onSelect(option) }
            .padding(start = 16.dp, end = 12.dp)
            .testTag("PlaybackRootDegree-${option.name}")
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = option.controlLabel,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isSelected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f)
        )
        RadioButton(
            selected = isSelected,
            onClick = null,
            modifier = Modifier.size(20.dp)
        )
    }
}

private val PlaybackRootDegreeCue.controlLabel: String
    get() = when (this) {
        PlaybackRootDegreeCue.OFF -> "Off"
        PlaybackRootDegreeCue.ROOT_PULSES -> "Root Pulses"
        PlaybackRootDegreeCue.HARMONIC_DISTANCE -> "Harmonic Distance"
        PlaybackRootDegreeCue.SPOKEN_NUMBER -> "Spoken Number"
        PlaybackRootDegreeCue.SUNG_NUMBER_WITH_DETAILS -> "Sung Number + Details"
        PlaybackRootDegreeCue.MELODY_FUNCTION -> "Melody function"
        PlaybackRootDegreeCue.MELODY_CHORD_TONE -> "Melody chord tones"
    }

@Composable
private fun PlaybackSectionLoopToggle(
    loopSection: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = if (loopSection) "Loop" else "Song"
    PlaybackTransportIconButton(
        onClick = onToggle,
        width = PLAYBACK_SECTION_LOOP_WIDTH,
        active = loopSection,
        modifier = modifier
            .testTag(PLAYBACK_SECTION_LOOP_TEST_TAG)
            .semantics {
                contentDescription = if (loopSection) {
                    "Looping this section"
                } else {
                    "Playing through the song"
                }
                stateDescription = label
                role = Role.Button
            }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun PlaybackVoiceControls(
    cue: PlaybackRootDegreeCue,
    onCueChange: (PlaybackRootDegreeCue) -> Unit,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 56.dp
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val isCueActive = cue != PlaybackRootDegreeCue.OFF
    PlaybackTransportIconButton(
        onClick = { expanded = !expanded },
        width = width,
        active = isCueActive,
        modifier = modifier
            .testTag(PLAYBACK_VOICE_BUTTON_TEST_TAG)
            .semantics {
                contentDescription = "Voice settings"
                stateDescription = cue.controlLabel
                role = Role.Button
            }
    ) {
        val voiceIconTint = LocalContentColor.current
        Box(modifier = Modifier.size(width, PLAYBACK_TRANSPORT_CONTROL)) {
            Canvas(Modifier.size(22.dp).align(Alignment.Center)) {
                val stroke = Stroke(width = size.minDimension * 0.088f, cap = StrokeCap.Round)
                val headRadius = size.minDimension * 0.18f
                drawCircle(
                    color = voiceIconTint,
                    radius = headRadius,
                    center = Offset(size.width * 0.39f, size.height * 0.29f),
                    style = stroke
                )
                val shoulders = Path().apply {
                    moveTo(size.width * 0.10f, size.height * 0.88f)
                    cubicTo(size.width * 0.11f, size.height * 0.57f, size.width * 0.67f, size.height * 0.57f, size.width * 0.69f, size.height * 0.88f)
                }
                drawPath(shoulders, voiceIconTint, style = stroke)
                val nearWave = Path().apply {
                    moveTo(size.width * 0.67f, size.height * 0.35f)
                    cubicTo(size.width * 0.83f, size.height * 0.40f, size.width * 0.83f, size.height * 0.60f, size.width * 0.67f, size.height * 0.65f)
                }
                val farWave = Path().apply {
                    moveTo(size.width * 0.79f, size.height * 0.20f)
                    cubicTo(size.width * 1.04f, size.height * 0.35f, size.width * 1.04f, size.height * 0.65f, size.width * 0.79f, size.height * 0.80f)
                }
                drawPath(nearWave, voiceIconTint, style = stroke)
                drawPath(farWave, voiceIconTint, style = stroke)
            }
            if (isCueActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 5.dp, end = 5.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
    if (expanded) {
        Dialog(onDismissRequest = { expanded = false }) {
            Surface(
                modifier = Modifier.widthIn(min = 290.dp, max = 340.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 580.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 16.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = "Metadata Speak Aloud",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    VoiceOptionRow(PlaybackRootDegreeCue.OFF, cue) { selected ->
                        onCueChange(selected)
                        expanded = false
                    }
                    voiceOptionGroups.forEach { (group, options) ->
                        VoiceSectionHeading(group)
                        options.forEach { option ->
                            VoiceOptionRow(option, cue) { selected ->
                                onCueChange(selected)
                                expanded = false
                            }
                        }
                    }
                    Divider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
                    )
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .alpha(if (cue.usesVoice) 1f else 0.6f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Voice volume",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${(volume * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = volume,
                            onValueChange = onVolumeChange,
                            modifier = Modifier
                                .testTag(PLAYBACK_VOICE_VOLUME_TEST_TAG)
                                .semantics { contentDescription = "Voice volume" }
                        )
                    }
                    TextButton(
                        onClick = { expanded = false },
                        modifier = Modifier.align(Alignment.End).padding(end = 12.dp)
                    ) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun PlaybackSectionSelector(
    options: List<Pair<String, String>>,
    selectedSectionId: String,
    selectedSectionLabel: String,
    onSectionChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        PlaybackOutlinedSelector(
            label = selectedSectionLabel,
            width = null,
            usesSubheadline = true,
            expanded = expanded,
            onExpandedChange = { expanded = it },
            testTag = PLAYBACK_SECTION_BUTTON_TEST_TAG,
            stateDescription = selectedSectionLabel,
            modifier = Modifier.fillMaxWidth()
        ) {
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (id, name) ->
                    val isSelected = id == selectedSectionId
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = name,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            onSectionChange(id)
                            expanded = false
                        },
                        modifier = Modifier.testTag("PlaybackSection-$id")
                    )
                }
            }
        }
    }
}
