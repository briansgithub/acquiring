package com.acquiring.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal const val PLAYBACK_MONITOR_PITCH_TEST_TAG = "playback.monitorPitch"
internal const val PLAYBACK_HELP_BUTTON_TEST_TAG = "playback.help"
internal const val PLAYBACK_LOCK_IN_MAJOR_TEST_TAG = "playback.lockInMajor"
internal const val PLAYBACK_BACKGROUND_TOGGLE_TEST_TAG = "playback.backgroundPlayback"

/** Tap plays the reference once; long-press toggles a held drone, shown by the filled card. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeReferenceCard(
    enabled: Boolean,
    droneOn: Boolean,
    description: String,
    testTag: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (droneOn) scheme.primary else scheme.primaryContainer,
        contentColor = if (droneOn) scheme.onPrimary else scheme.onPrimaryContainer,
        border = if (enabled) BorderStroke(1.dp, scheme.primary.copy(alpha = if (droneOn) 0.9f else 0.28f)) else null,
        modifier = Modifier
            .size(44.dp)
            .testTag(testTag)
            .semantics {
                contentDescription = description
                stateDescription = if (droneOn) "Drone on. Long press to stop." else "Long press for drone."
                role = Role.Button
            }
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) { content() }
    }
}

@Composable
internal fun PlaybackScreenHeader(
    titleText: String?,
    onBack: () -> Unit,
    onTitleClick: () -> Unit,
    useRelativeIonianContext: Boolean,
    onLockInMajorChange: (Boolean) -> Unit,
    keyDisplay: PlaybackKeyDisplay?,
    onPlayHomeNote: () -> Unit,
    onPlayHomeChord: () -> Unit,
    isMonitoring: Boolean,
    noteDroneOn: Boolean = false,
    chordDroneOn: Boolean = false,
    onToggleHomeNoteDrone: () -> Unit = {},
    onToggleHomeChordDrone: () -> Unit = {},
    onToggleMonitoring: () -> Unit,
    onJumpToPassage: (() -> Unit)? = null,
    onShowHelp: () -> Unit,
    backgroundPlayback: Boolean = false,
    onBackgroundPlaybackChange: (Boolean) -> Unit = {},
    isConoscopicPage: Boolean = false,
    onToggleConoscopicPage: (() -> Unit)? = null
) {
    val haptics = LocalHapticFeedback.current
    val homeButtonColors = ButtonDefaults.filledTonalButtonColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
    val homeButtonBorder = BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    )
    val lockBg by animateColorAsState(
        targetValue = if (useRelativeIonianContext) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 160),
        label = "lockBg"
    )
    val lockTint by animateColorAsState(
        targetValue = if (useRelativeIonianContext) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 160),
        label = "lockTint"
    )
    val monitorBg by animateColorAsState(
        targetValue = if (isMonitoring) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        animationSpec = tween(durationMillis = 160),
        label = "monitorBg"
    )
    val monitorFg by animateColorAsState(
        targetValue = if (isMonitoring) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 160),
        label = "monitorFg"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onBack,
                contentPadding = PaddingValues(start = 2.dp, end = 8.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowLeft,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Back",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = titleText?.let { "Playback \u00B7 $it" } ?: "Playback",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = titleText != null) { onTitleClick() }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .semantics { contentDescription = if (titleText != null) "Playback title" else "Playback" }
                )
            }
            if (onToggleConoscopicPage != null) {
                val conoscopicBg by animateColorAsState(
                    targetValue = if (isConoscopicPage) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(durationMillis = 160),
                    label = "conoscopicBg"
                )
                val conoscopicFg by animateColorAsState(
                    targetValue = if (isConoscopicPage) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(durationMillis = 160),
                    label = "conoscopicFg"
                )
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleConoscopicPage()
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = conoscopicBg,
                    contentColor = conoscopicFg,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isConoscopicPage) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
                        }
                    ),
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(40.dp)
                        .testTag(PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG)
                        .semantics {
                            contentDescription = "Conoscopic visualizer"
                            stateDescription = if (isConoscopicPage) "On" else "Off"
                            role = Role.Button
                        }
                ) {
                    val strokeColor = LocalContentColor.current
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(40.dp)) {
                        Canvas(modifier = Modifier.size(22.dp)) {
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            val outerR = size.minDimension * 0.44f
                            val innerR = size.minDimension * 0.23f
                            val ringStroke = Stroke(width = 1.5.dp.toPx())
                            drawCircle(
                                color = strokeColor,
                                radius = outerR,
                                center = Offset(cx, cy),
                                style = ringStroke
                            )
                            drawCircle(
                                color = strokeColor.copy(alpha = 0.72f),
                                radius = innerR,
                                center = Offset(cx, cy),
                                style = Stroke(width = 1.2.dp.toPx())
                            )
                            val crossWidth = 1.8.dp.toPx()
                            drawLine(
                                color = strokeColor,
                                start = Offset(cx - outerR, cy),
                                end = Offset(cx + outerR, cy),
                                strokeWidth = crossWidth
                            )
                            drawLine(
                                color = strokeColor,
                                start = Offset(cx, cy - outerR),
                                end = Offset(cx, cy + outerR),
                                strokeWidth = crossWidth
                            )
                        }
                    }
                }
            }
            BackgroundPlaybackToggle(
                checked = backgroundPlayback,
                onCheckedChange = onBackgroundPlaybackChange,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HomeReferenceCard(
                    enabled = keyDisplay != null,
                    droneOn = noteDroneOn,
                    description = "Play scale degree 1",
                    testTag = "PlaybackHomeNote",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPlayHomeNote()
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleHomeNoteDrone()
                    }
                ) {
                    ScaleDegreeText(label = "1\u0302", fontSize = 22.sp)
                }
                HomeReferenceCard(
                    enabled = keyDisplay != null,
                    droneOn = chordDroneOn,
                    description = "Play home chord",
                    testTag = "PlaybackHomeChord",
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPlayHomeChord()
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleHomeChordDrone()
                    }
                ) {
                    RomanNumeralText(display = RomanNumeralDisplay.fromChord("I", null), fontSize = 22.sp)
                }
            }
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onLockInMajorChange(!useRelativeIonianContext)
                },
                shape = RoundedCornerShape(10.dp),
                color = lockBg,
                border = if (useRelativeIonianContext) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
                } else {
                    null
                },
                modifier = Modifier
                    .size(44.dp)
                    .testTag(PLAYBACK_LOCK_IN_MAJOR_TEST_TAG)
                    .semantics {
                        contentDescription = "Lock in Major"
                        stateDescription = if (useRelativeIonianContext) "On" else "Off"
                        role = Role.Button
                    }
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = ImageVector.vectorResource(
                            if (useRelativeIonianContext) R.drawable.ic_lock else R.drawable.ic_lock_open
                        ),
                        contentDescription = null,
                        tint = lockTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                keyDisplay?.let { display ->
                    val keyPillBg by animateColorAsState(
                        targetValue = if (display.isLockedToMajor) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.38f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        animationSpec = tween(durationMillis = 180),
                        label = "keyPillBg"
                    )
                    val keyPillBorder by animateColorAsState(
                        targetValue = if (display.isLockedToMajor) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                        } else {
                            display.color.copy(alpha = 0.38f)
                        },
                        animationSpec = tween(durationMillis = 180),
                        label = "keyPillBorder"
                    )
                    val keyTextColor by animateColorAsState(
                        targetValue = display.color,
                        animationSpec = tween(durationMillis = 180),
                        label = "keyTextColor"
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = keyPillBg,
                        border = BorderStroke(width = 1.dp, color = keyPillBorder)
                    ) {
                        Text(
                            text = display.label,
                            textAlign = TextAlign.Center,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = keyTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("PlaybackKeySignature")
                        )
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                onJumpToPassage?.let { jump ->
                    TextButton(
                        onClick = jump,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(44.dp)
                            .testTag("PlaybackJumpToQuizPassage")
                            .semantics { contentDescription = "Jump to quiz passage" }
                    ) { Text("Jump", fontWeight = FontWeight.SemiBold) }
                }
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleMonitoring()
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag(PLAYBACK_MONITOR_PITCH_TEST_TAG)
                        .semantics {
                            contentDescription = "Pitch monitoring"
                            stateDescription = if (isMonitoring) "On" else "Off"
                            role = Role.Button
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = monitorBg,
                    contentColor = monitorFg
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_mic),
                            contentDescription = null,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onShowHelp,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag(PLAYBACK_HELP_BUTTON_TEST_TAG)
                        .semantics { contentDescription = "Playback help" }
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "?",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Divider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        )
    }
}

/**
 * Plays song and voice as a regular media stream: it keeps playing when the app is
 * minimized or the phone is locked, with a media notification to pause or resume.
 */
@Composable
internal fun BackgroundPlaybackToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val description = stringResource(R.string.playback_background_description)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.height(48.dp)
    ) {
        Text(
            text = stringResource(R.string.playback_background_label),
            fontSize = 10.sp,
            lineHeight = 11.sp,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            color = if (checked) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier
                .height(28.dp)
                .scale(0.72f)
                .testTag(PLAYBACK_BACKGROUND_TOGGLE_TEST_TAG)
                .semantics {
                    contentDescription = description
                    stateDescription = if (checked) "On" else "Off"
                }
        )
    }
}
