package com.acquiring.android

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackDialTest {
    private val center = Offset(50f, 50f)

    @Test
    fun dialFractionTracksTheFullHardwareArc() {
        assertEquals(0f, dialFractionForPosition(Offset(0f, 100f), center), 0.02f)
        assertEquals(0.5f, dialFractionForPosition(Offset(50f, 0f), center), 0.02f)
        assertEquals(1f, dialFractionForPosition(Offset(100f, 100f), center), 0.02f)
    }

    @Test
    fun dialFractionStillUsesAngleFarOutsideTheControl() {
        assertEquals(0.5f, dialFractionForPosition(Offset(50f, -500f), center), 0.02f)
    }

    @Test
    fun dragClampsAtMaxWhenRotatingClockwisePastBottomDeadZone() {
        var fraction = dialFractionForPosition(Offset(100f, 95f), center)
        assertEquals(1f, fraction, 0.05f)
        // Cross past 6 o'clock into the left half of the dead zone and onto the low end.
        fraction = clampedDialFractionForDrag(dialFractionForPosition(Offset(40f, 120f), center), fraction)
        assertEquals(1f, fraction, 0.001f)
        fraction = clampedDialFractionForDrag(dialFractionForPosition(Offset(0f, 100f), center), fraction)
        assertEquals(1f, fraction, 0.001f)
        // Reversing counterclockwise back onto the high end resumes tracking.
        fraction = clampedDialFractionForDrag(dialFractionForPosition(Offset(100f, 50f), center), fraction)
        assertEquals(0.833f, fraction, 0.02f)
    }

    @Test
    fun dragClampsAtMinWhenRotatingCounterclockwisePastBottomDeadZone() {
        var fraction = dialFractionForPosition(Offset(0f, 95f), center)
        assertEquals(0f, fraction, 0.05f)
        // Cross past 6 o'clock into the right half of the dead zone and onto the high end.
        fraction = clampedDialFractionForDrag(dialFractionForPosition(Offset(60f, 120f), center), fraction)
        assertEquals(0f, fraction, 0.001f)
        fraction = clampedDialFractionForDrag(dialFractionForPosition(Offset(100f, 100f), center), fraction)
        assertEquals(0f, fraction, 0.001f)
        // Reversing clockwise back onto the low end resumes tracking.
        fraction = clampedDialFractionForDrag(dialFractionForPosition(Offset(0f, 50f), center), fraction)
        assertEquals(0.167f, fraction, 0.02f)
    }
}
