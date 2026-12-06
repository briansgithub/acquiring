package com.acquiring.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal class InertiaBoundaryReachedException : Exception()

private fun Modifier.dropdownScrollbar(
    scrollState: ScrollState,
    trackColor: Color,
    thumbColor: Color
): Modifier = drawWithContent {
    drawContent()
    val maxScroll = scrollState.maxValue
    if (maxScroll <= 0 || maxScroll == Int.MAX_VALUE || size.height <= 0f) {
        return@drawWithContent
    }

    val viewportHeight = size.height
    val contentHeight = viewportHeight + maxScroll
    val barWidth = 3.dp.toPx()
    val rightInset = 2.dp.toPx()
    val minimumThumbHeight = 24.dp.toPx()
    val thumbHeight = (viewportHeight * viewportHeight / contentHeight)
        .coerceIn(minimumThumbHeight.coerceAtMost(viewportHeight), viewportHeight)
    val thumbTravel = viewportHeight - thumbHeight
    val thumbOffset = thumbTravel * (scrollState.value.toFloat() / maxScroll.toFloat())
    val barX = size.width - rightInset - barWidth
    val cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)

    drawRoundRect(
        color = trackColor,
        topLeft = Offset(barX, 0f),
        size = Size(barWidth, viewportHeight),
        cornerRadius = cornerRadius
    )
    drawRoundRect(
        color = thumbColor,
        topLeft = Offset(barX, thumbOffset),
        size = Size(barWidth, thumbHeight),
        cornerRadius = cornerRadius
    )
}

/** Row height for the transpose menu's single-number entries. */
private val PLAYBACK_TRANSPOSE_ITEM_HEIGHT = 38.dp
internal const val PLAYBACK_INSTRUMENT_BUTTON_TEST_TAG = "PlaybackInstrumentButton"
internal const val PLAYBACK_TRANSPOSE_BUTTON_TEST_TAG = "PlaybackTransposeButton"
internal val PLAYBACK_TRANSPOSE_RANGE = -12..12

@Composable
internal fun PlaybackInstrumentMenu(
    selectedInstrument: AudioEngine.Waveform,
    onInstrumentSelected: (AudioEngine.Waveform) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selectedLabel = selectedInstrument.displayName

    Box(modifier) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier
                .size(PLAYBACK_TRANSPORT_CONTROL)
                .testTag(PLAYBACK_INSTRUMENT_BUTTON_TEST_TAG)
                .semantics {
                    contentDescription = "Instrument"
                    stateDescription = selectedLabel
                    role = Role.Button
                },
            shape = RoundedCornerShape(PLAYBACK_TRANSPORT_CORNER),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = playbackTransportOutline()
        ) {
            val iconColor = LocalContentColor.current
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(PLAYBACK_TRANSPORT_CONTROL)
            ) {
                Canvas(modifier = Modifier.size(20.dp)) {
                    val strokeWidth = size.minDimension * 0.105f
                    val headRadiusX = size.width * 0.16f
                    val headRadiusY = size.height * 0.125f
                    drawOval(
                        color = iconColor,
                        topLeft = Offset(size.width * 0.10f, size.height * 0.66f),
                        size = Size(headRadiusX * 2f, headRadiusY * 2f)
                    )
                    drawOval(
                        color = iconColor,
                        topLeft = Offset(size.width * 0.56f, size.height * 0.56f),
                        size = Size(headRadiusX * 2f, headRadiusY * 2f)
                    )
                    val stems = Path().apply {
                        moveTo(size.width * 0.40f, size.height * 0.76f)
                        lineTo(size.width * 0.40f, size.height * 0.22f)
                        lineTo(size.width * 0.86f, size.height * 0.12f)
                        lineTo(size.width * 0.86f, size.height * 0.66f)
                    }
                    drawPath(
                        path = stems,
                        color = iconColor,
                        style = Stroke(
                            width = strokeWidth,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(232.dp)
        ) {
            val grouped = AudioEngine.Waveform.entries.groupBy(AudioEngine.Waveform::categoryName).entries.toList()
            grouped.forEachIndexed { groupIndex, (category, instruments) ->
                if (groupIndex > 0) {
                    Divider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                    )
                }
                Text(
                    text = category,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .semantics { heading() }
                )
                instruments.forEach { instrument ->
                    val isSelected = instrument == selectedInstrument
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = instrument.displayName,
                                maxLines = 1,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        },
                        leadingIcon = {
                            RadioButton(selected = isSelected, onClick = null)
                        },
                        onClick = {
                            onInstrumentSelected(instrument)
                            expanded = false
                        },
                        modifier = Modifier.testTag("PlaybackInstrument-${instrument.name}")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackTransposeMenu(
    transpose: Int,
    onTransposeSelected: (Int) -> Unit,
    modifier: Modifier = Modifier.width(PLAYBACK_TRANSPORT_SELECTOR)
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val transposeText = if (transpose > 0) "+$transpose" else "$transpose"
    val isTransposed = transpose != 0
    val containerColor by animateColorAsState(
        targetValue = if (isTransposed) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(durationMillis = 150),
        label = "transposeBg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isTransposed) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 150),
        label = "transposeFg"
    )

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(PLAYBACK_TRANSPORT_CONTROL)
                .menuAnchor()
                .testTag(PLAYBACK_TRANSPOSE_BUTTON_TEST_TAG)
                .semantics {
                    contentDescription = "Transpose"
                    stateDescription = transposeText
                    role = Role.Button
                },
            shape = RoundedCornerShape(PLAYBACK_TRANSPORT_CORNER),
            color = containerColor,
            contentColor = contentColor,
            border = if (isTransposed) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
            } else {
                playbackTransportOutline()
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Transpose",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalContentColor.current.copy(alpha = 0.78f),
                    maxLines = 1
                )
                Text(
                    text = transposeText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold
                )
            }
        }
        ExposedDropdownMenuWithScrollbar(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            centerScrollOnExpand = true
        ) {
            PLAYBACK_TRANSPOSE_RANGE.forEach { option ->
                val isSelected = option == transpose
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (option > 0) "+$option" else "$option",
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = if (isSelected || option == 0) FontWeight.Bold else FontWeight.Normal,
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
                        // 0 is the written key; tapping it always resets transpose.
                        onTransposeSelected(option)
                        expanded = false
                    },
                    modifier = Modifier
                        .height(PLAYBACK_TRANSPOSE_ITEM_HEIGHT)
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                Color.Transparent
                            }
                        )
                        .testTag("PlaybackTranspose-$option"),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExposedDropdownMenuBoxScope.ExposedDropdownMenuWithScrollbar(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    onLoadMore: (() -> Unit)? = null,
    centerScrollOnExpand: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val scrollState = rememberScrollState()

    // Opening a symmetric range (say -12..+12) at the top buries the identity
    // value. Half of maxValue centres the middle item whatever the item height
    // and menu height work out to be.
    if (centerScrollOnExpand) {
        LaunchedEffect(expanded, scrollState.maxValue) {
            if (expanded && scrollState.maxValue > 0) {
                scrollState.scrollTo(scrollState.maxValue / 2)
            }
        }
    }

    if (onLoadMore != null) {
        LaunchedEffect(scrollState.value, scrollState.maxValue) {
            if (scrollState.maxValue > 0 && scrollState.value >= scrollState.maxValue - 100) {
                onLoadMore()
            }
        }
    }

    val maximumMenuHeight = (
        LocalConfiguration.current.screenHeightDp * 0.45f
    ).dp.coerceIn(200.dp, 400.dp)
    ExposedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maximumMenuHeight)
                .dropdownScrollbar(
                    scrollState = scrollState,
                    trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f),
                    thumbColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
                .verticalScroll(scrollState)
        ) {
            content()
        }
    }
}
