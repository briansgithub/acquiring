package com.acquiring.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class PlaybackUiPage {
    STANDARD,
    CONOSCOPIC
}

internal const val PLAYBACK_CONOSCOPIC_TOGGLE_TEST_TAG = "playback.conoscopicToggle"
internal const val CONOSCOPIC_PAGE_TEST_TAG = "ConoscopicPlaybackPage"
internal const val CONOSCOPIC_APERTURE_TEST_TAG = "ConoscopicAperture"
internal const val CONOSCOPIC_HUD_TEST_TAG = "ConoscopicHud"
internal const val CONOSCOPIC_FREQ_MODE_TEST_TAG = "ConoscopicFrequencyMode"
internal const val CONOSCOPIC_COMPENSATOR_TEST_TAG = "ConoscopicCompensator"
internal const val CONOSCOPIC_POLARS_TEST_TAG = "ConoscopicPolars"
internal const val CONOSCOPIC_MELODY_TOGGLE_TEST_TAG = "ConoscopicMelodyToggle"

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
    errorMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val nextCompensator = when (preferences.compensator) {
        ConoscopicCompensator.OFF -> ConoscopicCompensator.FULL_WAVE_GYPSUM
        ConoscopicCompensator.FULL_WAVE_GYPSUM -> ConoscopicCompensator.QUARTER_WAVE_MICA
        ConoscopicCompensator.QUARTER_WAVE_MICA -> ConoscopicCompensator.OFF
    }
    val nextFrequencyMode = when (preferences.frequencyMode) {
        ConoscopicFrequencyMode.OCTAVE_FOLDED -> ConoscopicFrequencyMode.REGISTER_MAPPED
        ConoscopicFrequencyMode.REGISTER_MAPPED -> ConoscopicFrequencyMode.OCTAVE_FOLDED
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CONOSCOPIC_STAGE_BG)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(CONOSCOPIC_PAGE_TEST_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (preferences.showHud) {
            ConoscopicHarmonyHeaderStrip(
                hudFrame = hudFrame,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(CONOSCOPIC_HUD_TEST_TAG)
            )
        }

        // Hero circular conoscopic interference aperture
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .sizeIn(maxWidth = 400.dp, maxHeight = 400.dp)
                    .fillMaxSize()
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .clip(CircleShape)
                    .background(CONOSCOPIC_APERTURE_BG)
                    .border(
                        width = 1.5.dp,
                        color = Color.White.copy(alpha = 0.24f),
                        shape = CircleShape
                    )
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPreferencesChange(preferences.copy(showHud = !preferences.showHud))
                    }
                    .testTag(CONOSCOPIC_APERTURE_TEST_TAG)
                    .semantics {
                        contentDescription = "Conoscopic interference pattern. Tap to toggle optical readout."
                        stateDescription = if (preferences.showHud) "Readout visible" else "Readout hidden"
                        role = Role.Button
                    }
            ) {
                ConoscopicApertureCanvas(
                    frameClock = frameClock,
                    evaluateOpticalState = evaluateOpticalState,
                    showCrosshairs = preferences.showCrosshairs,
                    modifier = Modifier.fillMaxSize()
                )
                // Subtle cardinal polarizer tick marks on the microscope bezel rim
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension * 0.5f
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val tickLen = 7.dp.toPx()
                    val stroke = 1.2.dp.toPx()
                    val tickColor = Color.White.copy(alpha = 0.42f)
                    drawLine(tickColor, Offset(cx, 0f), Offset(cx, tickLen), stroke)
                    drawLine(tickColor, Offset(cx, size.height - tickLen), Offset(cx, size.height), stroke)
                    drawLine(tickColor, Offset(0f, cy), Offset(tickLen, cy), stroke)
                    drawLine(tickColor, Offset(size.width - tickLen, cy), Offset(size.width, cy), stroke)
                    // Subtle 45-deg compensator indicator ticks when compensator plate is active
                    if (preferences.compensator != ConoscopicCompensator.OFF) {
                        val diag = r * 0.70710677f
                        val inner = (r - tickLen) * 0.70710677f
                        val compColor = Color(0xFFFF80AB).copy(alpha = 0.75f)
                        drawLine(
                            compColor,
                            Offset(cx + inner, cy - inner),
                            Offset(cx + diag, cy - diag),
                            stroke * 1.4f
                        )
                        drawLine(
                            compColor,
                            Offset(cx - inner, cy + inner),
                            Offset(cx - diag, cy + diag),
                            stroke * 1.4f
                        )
                    }
                }
            }
        }

        if (preferences.showHud) {
            ConoscopicOpticalTelemetryPill(
                hudFrame = hudFrame,
                compensator = preferences.compensator,
                modifier = Modifier.fillMaxWidth()
            )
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
                label = "ν: ${preferences.frequencyMode.label}",
                active = preferences.frequencyMode == ConoscopicFrequencyMode.REGISTER_MAPPED,
                contentDesc = "Frequency mapping mode",
                stateDesc = preferences.frequencyMode.label,
                testTag = CONOSCOPIC_FREQ_MODE_TEST_TAG,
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
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(preferences.copy(parallelPolars = !preferences.parallelPolars))
                }
            )
            ConoscopicControlChip(
                label = if (preferences.includeMelody) "Melody: On" else "Melody: Off",
                active = preferences.includeMelody,
                contentDesc = "Include melody optical line",
                stateDesc = if (preferences.includeMelody) "On" else "Off",
                testTag = CONOSCOPIC_MELODY_TOGGLE_TEST_TAG,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPreferencesChange(preferences.copy(includeMelody = !preferences.includeMelody))
                }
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
private fun ConoscopicHarmonyHeaderStrip(
    hudFrame: ConoscopicHarmonicFrame,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(44.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Active Roman numeral badge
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

        // Active pitch -> optical frequency spectral line chips
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val lines = hudFrame.opticalState.lines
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
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                            )
                            Text(
                                text = "${line.pitchLabel} ${line.opticalFrequencyTHz.roundToInt()}T",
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
        if (kotlin.math.abs(rhoDeg) >= 5) {
            append("  ·  ρ ")
            if (rhoDeg > 0) append("+")
            append(rhoDeg)
            append("°")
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
private fun ConoscopicControlChip(
    label: String,
    active: Boolean,
    contentDesc: String,
    stateDesc: String,
    testTag: String,
    onClick: () -> Unit
) {
    val bg = if (active) MaterialTheme.colorScheme.primaryContainer else CONOSCOPIC_CARD_BG
    val fg = if (active) MaterialTheme.colorScheme.onPrimaryContainer else Color.White.copy(alpha = 0.90f)
    val borderColor = if (active) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    } else {
        CONOSCOPIC_CARD_BORDER
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .height(34.dp)
            .testTag(testTag)
            .semantics {
                contentDescription = contentDesc
                stateDescription = stateDesc
                role = Role.Button
            }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
