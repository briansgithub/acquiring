package com.acquiring.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val PLAYBACK_DIAL_START_ANGLE = 135f
internal const val PLAYBACK_DIAL_SWEEP_ANGLE = 270f

internal fun dialFractionForPosition(position: Offset, center: Offset): Float {
    var angle = Math.toDegrees(
        atan2(
            (position.y - center.y).toDouble(),
            (position.x - center.x).toDouble()
        )
    ).toFloat()
    if (angle < 0f) angle += 360f
    val relative = (angle - PLAYBACK_DIAL_START_ANGLE + 360f) % 360f
    return when {
        relative <= PLAYBACK_DIAL_SWEEP_ANGLE -> relative / PLAYBACK_DIAL_SWEEP_ANGLE
        relative < 315f -> 1f
        else -> 0f
    }
}

internal fun clampedDialFractionForDrag(
    candidateFraction: Float,
    previousFraction: Float
): Float {
    val delta = candidateFraction - previousFraction
    return when {
        delta > 0.5f -> 0f
        delta < -0.5f -> 1f
        else -> candidateFraction
    }
}

@Composable
internal fun PlaybackDial(
    label: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    ringLabels: List<String> = emptyList(),
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    defaultValue: Float? = null,
    bipolarFromDefault: Boolean = false
) {
    val haptics = LocalHapticFeedback.current
    val primary = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.20f)
    val knob = MaterialTheme.colorScheme.surfaceVariant
    val knobHighlight = MaterialTheme.colorScheme.surface
    val endpointColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
    val rangeSize = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / rangeSize).coerceIn(0f, 1f)
    val defaultFraction = defaultValue?.let { ((it - valueRange.start) / rangeSize).coerceIn(0f, 1f) }
    val isModified = defaultValue != null && abs(value - defaultValue) > rangeSize * 0.002f
    val knobBorderColor by animateColorAsState(
        targetValue = if (enabled && isModified) {
            primary.copy(alpha = 0.50f)
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        },
        animationSpec = tween(durationMillis = 150),
        label = "dialBorder"
    )
    val detentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.60f)
    val semanticsSteps = steps.coerceAtLeast(0)
    // A pair marks the two ends of the sweep. Longer lists stay off the dial;
    // the center readout is the current step.
    val endpoints = if (ringLabels.size == 2) ringLabels else emptyList()

    fun snap(raw: Float): Float {
        val bounded = raw.coerceIn(valueRange.start, valueRange.endInclusive)
        if (semanticsSteps <= 0) return bounded
        val intervals = semanticsSteps.toFloat()
        val snapped = ((bounded - valueRange.start) / rangeSize * intervals).roundToInt()
        return valueRange.start + snapped / intervals * rangeSize
    }

    val latestFraction by rememberUpdatedState(fraction)
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnTap by rememberUpdatedState(onTap)

    Column(
        modifier = modifier.alpha(if (enabled) 1f else 0.38f),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(100.dp)
                .semantics {
                    contentDescription = "$label: $valueLabel"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = value,
                        range = valueRange,
                        steps = (semanticsSteps - 1).coerceAtLeast(0)
                    )
                    if (enabled) {
                        setProgress { requested ->
                            latestOnValueChange(snap(requested))
                            true
                        }
                    } else {
                        disabled()
                    }
                }
                .then(
                    if (enabled && onTap != null) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = "Reset $label",
                            role = Role.Button,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnTap?.invoke()
                            }
                        )
                    } else {
                        Modifier
                    }
                )
                .pointerInput(enabled, valueRange, semanticsSteps, defaultValue) {
                    if (!enabled) return@pointerInput
                    var dragFraction = 0f
                    var lastEmitted = 0f
                    fun emitFraction(targetFraction: Float) {
                        val raw = valueRange.start + targetFraction * rangeSize
                        val snapped = snap(raw)
                        if (snapped != lastEmitted) {
                            val hitDetent = defaultValue != null &&
                                abs(snapped - defaultValue) <= rangeSize * 0.002f &&
                                abs(lastEmitted - defaultValue) > rangeSize * 0.002f
                            val coarseDiscrete = semanticsSteps in 1..12
                            if (hitDetent || coarseDiscrete) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            lastEmitted = snapped
                            latestOnValueChange(snapped)
                        }
                    }
                    detectDragGestures(
                        onDragStart = { position ->
                            lastEmitted = latestValue
                            val dialCenter = Offset(size.width / 2f, size.height / 2f)
                            if (hypot(position.x - dialCenter.x, position.y - dialCenter.y) >= 1e-3f) {
                                dragFraction = dialFractionForPosition(position, dialCenter)
                                emitFraction(dragFraction)
                            } else {
                                dragFraction = latestFraction
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val dialCenter = Offset(size.width / 2f, size.height / 2f)
                            if (hypot(change.position.x - dialCenter.x, change.position.y - dialCenter.y) < 1e-3f) {
                                return@detectDragGestures
                            }
                            val candidate = dialFractionForPosition(change.position, dialCenter)
                            dragFraction = clampedDialFractionForDrag(candidate, dragFraction)
                            emitFraction(dragFraction)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(100.dp)) {
                val stroke = 4.5.dp.toPx()
                val dialRadius = 29.dp.toPx()
                val arcRadius = 36.dp.toPx()
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)

                drawCircle(
                    color = Color.Black.copy(alpha = 0.22f),
                    radius = dialRadius,
                    center = center + Offset(0f, 2.5.dp.toPx())
                )
                drawCircle(knob, radius = dialRadius)
                drawCircle(knobHighlight.copy(alpha = 0.42f), radius = dialRadius * 0.78f)
                drawCircle(
                    color = knobBorderColor,
                    radius = dialRadius,
                    style = Stroke(width = 1.25.dp.toPx())
                )

                drawArc(
                    color = track,
                    startAngle = PLAYBACK_DIAL_START_ANGLE,
                    sweepAngle = PLAYBACK_DIAL_SWEEP_ANGLE,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )

                if (bipolarFromDefault && defaultFraction != null) {
                    val delta = fraction - defaultFraction
                    if (abs(delta) > 0.001f) {
                        val originAngle = PLAYBACK_DIAL_START_ANGLE + PLAYBACK_DIAL_SWEEP_ANGLE * defaultFraction
                        drawArc(
                            color = primary,
                            startAngle = originAngle,
                            sweepAngle = PLAYBACK_DIAL_SWEEP_ANGLE * delta,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                } else if (fraction > 0.001f) {
                    drawArc(
                        color = primary,
                        startAngle = PLAYBACK_DIAL_START_ANGLE,
                        sweepAngle = PLAYBACK_DIAL_SWEEP_ANGLE * fraction,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }

                if (defaultFraction != null) {
                    val detentAngle = Math.toRadians(
                        (PLAYBACK_DIAL_START_ANGLE + PLAYBACK_DIAL_SWEEP_ANGLE * defaultFraction).toDouble()
                    )
                    val tickInner = arcRadius + 3.dp.toPx()
                    val tickOuter = arcRadius + 6.5.dp.toPx()
                    drawLine(
                        color = if (!isModified && enabled) primary.copy(alpha = 0.85f) else detentColor,
                        start = Offset(
                            center.x + tickInner * cos(detentAngle).toFloat(),
                            center.y + tickInner * sin(detentAngle).toFloat()
                        ),
                        end = Offset(
                            center.x + tickOuter * cos(detentAngle).toFloat(),
                            center.y + tickOuter * sin(detentAngle).toFloat()
                        ),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                val angle = Math.toRadians(
                    (PLAYBACK_DIAL_START_ANGLE + PLAYBACK_DIAL_SWEEP_ANGLE * fraction).toDouble()
                )
                val indicatorRadius = dialRadius * 0.73f
                drawCircle(
                    color = primary,
                    radius = 3.dp.toPx(),
                    center = Offset(
                        center.x + indicatorRadius * cos(angle).toFloat(),
                        center.y + indicatorRadius * sin(angle).toFloat()
                    )
                )
            }
            if (endpoints.size == 2) {
                DialEndpointLabel(endpoints[0], 122f, endpointColor)
                DialEndpointLabel(endpoints[1], 58f, endpointColor)
            }
            Text(
                text = valueLabel,
                modifier = Modifier.align(Alignment.Center).clearAndSetSemantics {},
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = dialReadoutSize(valueLabel),
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = if (enabled) MaterialTheme.colorScheme.onSurface else primary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
        }
        Text(
            text = label,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .clearAndSetSemantics {},
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium.copy(lineHeight = 14.sp),
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
private fun BoxScope.DialEndpointLabel(text: String, angleDegrees: Float, color: Color) {
    Text(
        text = text,
        modifier = Modifier
            .align(Alignment.Center)
            .offset {
                val radius = 43.dp.toPx()
                val angle = Math.toRadians(angleDegrees.toDouble())
                IntOffset(
                    (radius * cos(angle)).roundToInt(),
                    (radius * sin(angle)).roundToInt()
                )
            }
            .clearAndSetSemantics {},
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false
    )
}

private fun dialReadoutSize(valueLabel: String) = when {
    valueLabel.length <= 4 -> 15.sp
    valueLabel.length <= 6 -> 13.sp
    else -> 11.sp
}
