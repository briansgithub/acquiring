package com.acquiring.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Previous keeps iOS's 40/60 share against each featured column (0.4 / 1.6). */
internal const val ROOT_ONLY_PREVIOUS_WEIGHT = 0.4f
internal const val ROOT_ONLY_FEATURED_WEIGHT = 0.6f
internal val ROOT_ONLY_PREVIOUS_HEIGHT = 128.dp
internal val ROOT_ONLY_FEATURED_HEIGHT = 162.dp
internal val ROOT_ONLY_MELODY_CARD_HEIGHT = 96.dp
private val ROOT_ONLY_CARD_RADIUS = 14.dp
internal const val PLAYBACK_ROOT_MELODY_CARD_TEST_TAG = "PlaybackRootMelodyCard"

internal fun showsRootOnlyPrevious(previous: SpelledPitch?): Boolean = previous != null

internal fun showsRootOnlyInterval(
    previous: SpelledPitch?,
    current: SpelledPitch?,
    interval: NamedInterval?
): Boolean = previous != null && current != null && interval != null && previous != current

@Composable
internal fun PlaybackRootOnlyMelodyRow(
    currentPitch: SpelledPitch?,
    currentLabel: String,
    functionText: String,
    functionColor: Color,
    onPreviewPitch: (SpelledPitch) -> Unit,
    onSingPitch: (SpelledPitch, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ROOT_ONLY_MELODY_CARD_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaybackEmptyCardSlot(
            modifier = Modifier.weight(ROOT_ONLY_PREVIOUS_WEIGHT),
            fixedHeight = ROOT_ONLY_MELODY_CARD_HEIGHT
        )
        PlaybackCurrentMelodyCard(
            pitch = currentPitch,
            label = currentLabel,
            functionText = functionText,
            functionColor = functionColor,
            onPlayPitch = onPreviewPitch,
            onSingPitch = onSingPitch,
            title = "Melody",
            height = ROOT_ONLY_MELODY_CARD_HEIGHT,
            modifier = Modifier
                .weight(ROOT_ONLY_FEATURED_WEIGHT)
                .testTag(PLAYBACK_ROOT_MELODY_CARD_TEST_TAG)
        )
        PlaybackEmptyCardSlot(
            modifier = Modifier.weight(ROOT_ONLY_FEATURED_WEIGHT),
            fixedHeight = ROOT_ONLY_MELODY_CARD_HEIGHT
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlaybackRootOnlyRow(
    previousPitch: SpelledPitch?,
    currentPitch: SpelledPitch?,
    previousLabel: String,
    currentLabel: String,
    interval: NamedInterval?,
    onPreviewPitch: (SpelledPitch) -> Unit,
    onPreviewInterval: (SpelledPitch, SpelledPitch) -> Unit,
    onSingCurrent: () -> Unit,
    onSingInterval: () -> Unit,
    showPitchGauge: Boolean,
    pitchGaugeResult: MicrophonePitchTracker.PitchResult?,
    pitchGaugeLabel: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ROOT_ONLY_FEATURED_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (showsRootOnlyPrevious(previousPitch) && previousPitch != null) {
            RootOnlyDegreeCard(
                title = "Previous Root",
                label = previousLabel,
                description = "Play previous root scale degree.",
                maximumDegreeFontSize = 42.sp,
                modifier = Modifier
                    .weight(ROOT_ONLY_PREVIOUS_WEIGHT)
                    .height(ROOT_ONLY_PREVIOUS_HEIGHT),
                enabled = previousLabel.isNotEmpty(),
                isPrior = true,
                onClick = { onPreviewPitch(previousPitch) }
            )
        } else {
            PlaybackEmptyCardSlot(
                modifier = Modifier.weight(ROOT_ONLY_PREVIOUS_WEIGHT),
                fixedHeight = ROOT_ONLY_PREVIOUS_HEIGHT
            )
        }
        if (currentPitch != null) {
            RootOnlyDegreeCard(
                title = "Current Root",
                label = currentLabel,
                description = "Play current root scale degree. Double tap to sing it back.",
                maximumDegreeFontSize = 52.sp,
                modifier = Modifier
                    .weight(ROOT_ONLY_FEATURED_WEIGHT)
                    .fillMaxHeight(),
                enabled = currentLabel.isNotEmpty(),
                onClick = { onPreviewPitch(currentPitch) },
                onDoubleClick = onSingCurrent,
                showPitchGauge = showPitchGauge,
                pitchGaugeResult = pitchGaugeResult,
                pitchGaugeLabel = pitchGaugeLabel
            )
        } else {
            PlaybackEmptyCardSlot(
                modifier = Modifier.weight(ROOT_ONLY_FEATURED_WEIGHT),
                fixedHeight = ROOT_ONLY_FEATURED_HEIGHT
            )
        }
        if (showsRootOnlyInterval(previousPitch, currentPitch, interval) &&
            previousPitch != null &&
            currentPitch != null &&
            interval != null
        ) {
            RootOnlyIntervalCard(
                interval = interval,
                modifier = Modifier
                    .weight(ROOT_ONLY_FEATURED_WEIGHT)
                    .fillMaxHeight(),
                onClick = { onPreviewInterval(previousPitch, currentPitch) },
                onDoubleClick = onSingInterval
            )
        } else {
            PlaybackEmptyCardSlot(
                modifier = Modifier.weight(ROOT_ONLY_FEATURED_WEIGHT),
                fixedHeight = ROOT_ONLY_FEATURED_HEIGHT
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RootOnlyDegreeCard(
    title: String,
    label: String,
    description: String,
    maximumDegreeFontSize: TextUnit,
    modifier: Modifier,
    enabled: Boolean,
    isPrior: Boolean = false,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    showPitchGauge: Boolean = false,
    pitchGaugeResult: MicrophonePitchTracker.PitchResult? = null,
    pitchGaugeLabel: String = ""
) {
    val haptics = LocalHapticFeedback.current
    val containerColor = if (isPrior) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.primary
    }
    val contentColor = if (isPrior) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    val border = if (isPrior) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
    } else {
        null
    }
    val gestureModifier = if (onDoubleClick != null) {
        modifier
            .semantics { contentDescription = description }
            .combinedClickable(
                enabled = enabled,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onDoubleClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDoubleClick()
                }
            )
    } else {
        modifier
            .semantics { contentDescription = description }
            .clickable(enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
    }
    Surface(
        modifier = gestureModifier,
        shape = RoundedCornerShape(ROOT_ONLY_CARD_RADIUS),
        color = containerColor,
        contentColor = contentColor,
        border = border
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
            if (showPitchGauge && pitchGaugeResult != null) {
                PitchGauge(
                    pitchResult = pitchGaugeResult,
                    targetLabel = pitchGaugeLabel,
                    modifier = Modifier.matchParentSize()
                )
            }
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.80f),
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (label.isNotEmpty()) {
                        ScaleDegreeText(
                            label = label,
                            fontSize = maximumDegreeFontSize,
                            minFontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RootOnlyIntervalCard(
    interval: NamedInterval,
    modifier: Modifier,
    onClick: () -> Unit,
    onDoubleClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = modifier
            .semantics {
                contentDescription =
                    "Play root interval ${interval.spokenName}. Double tap to sing it back."
            }
            .combinedClickable(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onDoubleClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDoubleClick()
                }
            ),
        shape = RoundedCornerShape(ROOT_ONLY_CARD_RADIUS),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Interval",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.72f),
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    text = interval.shorthand,
                    textAlign = TextAlign.Center,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}
