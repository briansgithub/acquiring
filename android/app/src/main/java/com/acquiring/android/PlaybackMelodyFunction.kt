package com.acquiring.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

internal const val PLAYBACK_MELODY_FUNCTION_TEST_TAG = "PlaybackMelodyFunction"
internal const val PLAYBACK_ROOT_SCRUB_BAR_TEST_TAG = "PlaybackRootScrubBar"

@Composable
internal fun melodyFunctionColor(tone: MelodyFunctionTone): Color = when (tone) {
    MelodyFunctionTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    MelodyFunctionTone.STABLE -> Color(0xFF4CAF50)
    MelodyFunctionTone.LEANING -> Color(0xFF4FC3F7)
    MelodyFunctionTone.MOVING -> Color(0xFFFFB74D)
    MelodyFunctionTone.OUTSIDE -> Color(0xFFFF8A80)
}

@Composable
internal fun PlaybackRootScrubBar(
    beat: androidx.compose.runtime.State<Double>,
    scrubBeat: Double?,
    startBeat: Double,
    endBeat: Double,
    onScrub: (Double) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val upperBeat = endBeat.coerceAtLeast(startBeat + 0.001)
    val clampedBeat = (scrubBeat ?: beat.value).coerceIn(startBeat, upperBeat)
    val currentBeatNumber = clampedBeat.toInt()
    val totalBeats = ceil(upperBeat - 1.0).toInt().coerceAtLeast(currentBeatNumber)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Slider(
            value = clampedBeat.toFloat(),
            onValueChange = { onScrub(it.toDouble()) },
            onValueChangeFinished = onScrubFinished,
            valueRange = startBeat.toFloat()..upperBeat.toFloat(),
            modifier = Modifier
                .weight(1f)
                .testTag(PLAYBACK_ROOT_SCRUB_BAR_TEST_TAG)
                .semantics {
                    contentDescription = "Playback timeline, beat $currentBeatNumber"
                }
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier
                .widthIn(min = 58.dp)
                .clearAndSetSemantics {}
        ) {
            Text(
                text = "$currentBeatNumber / $totalBeats",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
