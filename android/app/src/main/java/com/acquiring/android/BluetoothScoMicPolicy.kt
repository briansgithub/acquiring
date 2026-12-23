package com.acquiring.android

import kotlin.math.sqrt

/**
 * Pure selection and digital-silence fallback policy for Bluetooth HFP SCO microphones
 * (such as LarkBridge). Split out of [MicrophonePitchTracker] so the routing rules and
 * 1-second silence fallback can be exercised without Android audio hardware.
 */
internal data class AudioInputCandidate(
    val id: Int,
    val productName: String,
    val isBluetoothSco: Boolean
)

internal object BluetoothScoMicPolicy {
    const val PREFERRED_BRIDGE_NAME = "LarkBridge"
    const val DEFAULT_SILENCE_FALLBACK_MS = 1000L

    /**
     * mSBC encoding of digital zeros produces an RMS floor around ~1.25 LSB (-88 dBFS),
     * whereas a live Lark A1 in even a quiet room has peak 5..44 and significantly higher
     * RMS. Any chunk below 8.0 LSB (~-72 dBFS) is treated as digital silence.
     */
    const val DIGITAL_SILENCE_MAX_RMS_PCM = 8.0

    /**
     * Picks the preferred Bluetooth SCO candidate: an explicit LarkBridge match first,
     * otherwise the first available Bluetooth SCO device, or null if none exist.
     */
    fun selectPreferredSco(candidates: List<AudioInputCandidate>): AudioInputCandidate? {
        val sco = candidates.filter { it.isBluetoothSco }
        if (sco.isEmpty()) return null
        return sco.firstOrNull { it.productName.contains(PREFERRED_BRIDGE_NAME, ignoreCase = true) }
            ?: sco.first()
    }
}

/**
 * Watches PCM chunks read from a Bluetooth SCO [android.media.AudioRecord]. If SCO delivers
 * continuous digital silence for [silenceFallbackMs] (e.g. LarkBridge is connected for calls
 * but the Lark transmitter / USB mic is off), signals the tracker to release SCO and fall
 * back seamlessly to the phone's built-in microphone.
 */
internal class ScoSilenceFallbackDetector(
    private val sampleRate: Int,
    silenceFallbackMs: Long = BluetoothScoMicPolicy.DEFAULT_SILENCE_FALLBACK_MS,
    private val maxSilentRmsPcm: Double = BluetoothScoMicPolicy.DIGITAL_SILENCE_MAX_RMS_PCM
) {
    private val thresholdSamples: Long =
        ((sampleRate.toLong() * silenceFallbackMs) / 1000L).coerceAtLeast(1L)
    private var consecutiveSilentSamples: Long = 0L

    /**
     * Records [count] samples starting at [offset] in [buffer]. Returns true once continuous
     * digital silence reaches the fallback threshold.
     */
    fun observe(buffer: ShortArray, offset: Int, count: Int): Boolean {
        if (count <= 0) return false
        var sumSq = 0.0
        val end = (offset + count).coerceAtMost(buffer.size)
        val actual = end - offset
        if (actual <= 0) return false
        for (i in offset until end) {
            val s = buffer[i].toDouble()
            sumSq += s * s
        }
        val rms = sqrt(sumSq / actual.toDouble())
        if (rms < maxSilentRmsPcm) {
            consecutiveSilentSamples += actual.toLong()
            return consecutiveSilentSamples >= thresholdSamples
        } else {
            consecutiveSilentSamples = 0L
            return false
        }
    }

    fun reset() {
        consecutiveSilentSamples = 0L
    }
}
