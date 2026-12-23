package com.acquiring.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothScoMicPolicyTest {

    @Test
    fun `selectPreferredSco prefers LarkBridge over other SCO devices`() {
        val other = AudioInputCandidate(id = 1, productName = "Car Audio", isBluetoothSco = true)
        val builtIn = AudioInputCandidate(id = 2, productName = "Pixel Mic", isBluetoothSco = false)
        val lark = AudioInputCandidate(id = 3, productName = "LarkBridge", isBluetoothSco = true)

        assertEquals(lark, BluetoothScoMicPolicy.selectPreferredSco(listOf(builtIn, other, lark)))
    }

    @Test
    fun `selectPreferredSco falls back to any SCO device or null when absent`() {
        val builtIn = AudioInputCandidate(id = 1, productName = "Pixel Mic", isBluetoothSco = false)
        val headset = AudioInputCandidate(id = 2, productName = "BT Headset", isBluetoothSco = true)

        assertNull(BluetoothScoMicPolicy.selectPreferredSco(listOf(builtIn)))
        assertEquals(headset, BluetoothScoMicPolicy.selectPreferredSco(listOf(builtIn, headset)))
    }

    @Test
    fun `silence detector triggers fallback after 1 second of digital silence or mSBC zero floor`() {
        val detector = ScoSilenceFallbackDetector(sampleRate = 16000, silenceFallbackMs = 1000L)
        // Simulate mSBC zero-floor dithering (~1-2 LSB) in 512-sample (32 ms) hops.
        val silentHop = ShortArray(512) { i -> if (i % 2 == 0) 1 else -2 }

        // 31 hops = 15,872 samples (< 16,000): should not trigger yet.
        repeat(31) {
            assertFalse(detector.observe(silentHop, 0, silentHop.size))
        }
        // 32nd hop pushes total to 16,384 samples (>= 16,000 = 1.0 s): triggers fallback.
        assertTrue(detector.observe(silentHop, 0, silentHop.size))
    }

    @Test
    fun `live audio resets consecutive silence counter and prevents false fallback`() {
        val detector = ScoSilenceFallbackDetector(sampleRate = 16000, silenceFallbackMs = 1000L)
        val silentHop = ShortArray(512) { 0 }
        // Quiet live Lark A1 room floor (~20 LSB).
        val quietLiveHop = ShortArray(512) { i -> if (i % 2 == 0) 20 else -20 }

        repeat(25) {
            assertFalse(detector.observe(silentHop, 0, silentHop.size))
        }
        // A single live hop resets the 1-second silence window.
        assertFalse(detector.observe(quietLiveHop, 0, quietLiveHop.size))

        repeat(25) {
            assertFalse(detector.observe(silentHop, 0, silentHop.size))
        }
        // Still below 1 s since the last live hop.
        assertFalse(detector.observe(silentHop, 0, silentHop.size))
    }
}
