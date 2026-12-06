package com.acquiring.android

import kotlin.math.abs

/**
 * Median-then-exponential smoothing over MIDI note numbers, with octave-error rejection.
 *
 * Smoothing deliberately happens in the MIDI (log-frequency) domain rather than on cents, so
 * that the `midi` and `centsError` of a published [MicrophonePitchTracker.PitchResult.Estimate]
 * are always derived from the same number and cannot disagree. Consumers that recompute cents
 * from `midi` therefore see exactly what the gauge sees.
 *
 * Split out of [MicrophonePitchTracker] so the filtering can be exercised without a microphone.
 */
class PitchSmoother private constructor(
    var targetMidi: Int,
    private val settings: PitchSmoothingSettings
) {

    constructor(targetMidi: Int) : this(
        targetMidi = targetMidi,
        settings = PitchTrackingMode.STANDARD.smoothing
    )

    internal constructor(targetMidi: Int, trackingMode: PitchTrackingMode) : this(
        targetMidi = targetMidi,
        settings = trackingMode.smoothing
    )

    private val recent = DoubleArray(settings.medianWindow)
    private val medianScratch = if (settings.medianWindow > 3) DoubleArray(settings.medianWindow) else null
    private var recentCount = 0
    private var recentHead = 0
    private var smoothedMidi = 0.0
    private var validFrames = 0
    private var rejectedFrames = 0
    private var lastConfidence = 0.0

    /**
     * Feeds one raw per-frame estimate.
     *
     * @return the estimate to publish, or null while the filter is still warming up or is
     *   discarding what looks like an octave error.
     */
    fun accept(midi: Double, confidence: Double): MicrophonePitchTracker.PitchResult.Estimate? {
        // YIN occasionally locks onto a harmonic or subharmonic, landing a full octave away.
        // Letting those into the median drags the estimate and can flip the tessitura octave.
        if (validFrames > 0 && abs(midi - smoothedMidi) > settings.octaveRejectSemitones) {
            rejectedFrames++
            // A jump that persists is the singer actually moving to a new note, not a
            // detector glitch — re-seed rather than rejecting forever.
            if (rejectedFrames >= settings.octaveRejectMaxFrames) reset()
            return null
        }
        rejectedFrames = 0

        val window = settings.medianWindow
        recent[recentHead] = midi
        recentHead = (recentHead + 1) % window
        if (recentCount < window) recentCount++
        if (recentCount < window) return null

        val median = when (window) {
            1 -> recent[0]
            3 -> {
                val a = recent[0]
                val b = recent[1]
                val c = recent[2]
                if (a <= b) {
                    when {
                        b <= c -> b
                        a <= c -> c
                        else -> a
                    }
                } else {
                    when {
                        a <= c -> a
                        b <= c -> c
                        else -> b
                    }
                }
            }
            else -> {
                val scratch = medianScratch!!
                recent.copyInto(scratch)
                scratch.sort()
                scratch[window / 2]
            }
        }
        smoothedMidi = if (validFrames == 0) {
            median
        } else {
            smoothedMidi * (1.0 - settings.emaAdmit) + median * settings.emaAdmit
        }
        validFrames++
        lastConfidence = confidence

        if (validFrames < settings.minFramesBeforePublish) return null

        return MicrophonePitchTracker.PitchResult.Estimate(
            midi = smoothedMidi,
            centsError = 100.0 * (smoothedMidi - targetMidi),
            confidence = confidence
        )
    }

    /**
     * Re-aims the filter at a new reference pitch.
     *
     * The microphone signal has not changed - only the note being measured against - so the
     * pitch history stays. Clearing it would blind the tracker through a warm-up it does not
     * need, and re-seeding it with a synthesised value would report an accuracy the singer
     * has not been measured to have. Keeping [smoothedMidi] also keeps the octave-rejection
     * window in [accept] centred on what the singer is actually producing, so a target move
     * wider than [PitchSmoothingSettings.octaveRejectSemitones] no longer discards their
     * genuine held pitch as a detector glitch.
     *
     * @return the last measured estimate re-scored against [newTarget], or null when nothing
     *   publishable has been measured yet.
     */
    fun setTarget(newTarget: Int): MicrophonePitchTracker.PitchResult.Estimate? {
        targetMidi = newTarget
        if (validFrames < settings.minFramesBeforePublish) return null
        return MicrophonePitchTracker.PitchResult.Estimate(
            midi = smoothedMidi,
            centsError = 100.0 * (smoothedMidi - newTarget),
            confidence = lastConfidence
        )
    }

    /** Starts a fresh scoring history for a new note target. */
    fun retarget(newTargetMidi: Int) {
        targetMidi = newTargetMidi
        reset()
    }

    fun reset() {
        recentCount = 0
        recentHead = 0
        smoothedMidi = 0.0
        validFrames = 0
        rejectedFrames = 0
        lastConfidence = 0.0
    }

    companion object {
        /** Semitones away from the running estimate before a frame is treated as an octave error. */
        const val OCTAVE_REJECT_SEMITONES = 6.0

        /** Consecutive rejected frames after which the jump is accepted as a real note change. */
        const val OCTAVE_REJECT_MAX_FRAMES = 3

        const val MEDIAN_WINDOW = 3
        const val MIN_FRAMES_BEFORE_PUBLISH = 2
        const val EMA_RETAIN = 0.7
        const val EMA_ADMIT = 0.3
    }
}

internal data class PitchSmoothingSettings(
    val medianWindow: Int,
    val minFramesBeforePublish: Int,
    val emaAdmit: Double,
    val octaveRejectSemitones: Double,
    val octaveRejectMaxFrames: Int
) {
    init {
        require(medianWindow > 0 && medianWindow % 2 == 1)
        require(minFramesBeforePublish > 0)
        require(emaAdmit in 0.0..1.0)
        require(octaveRejectSemitones > 0.0)
        require(octaveRejectMaxFrames > 0)
    }
}

internal enum class PitchTrackingMode(
    val windowSizeOverride: Int?,
    val hopSizeOverride: Int?,
    val smoothing: PitchSmoothingSettings
) {
    STANDARD(
        windowSizeOverride = null,
        hopSizeOverride = null,
        smoothing = PitchSmoothingSettings(
            medianWindow = PitchSmoother.MEDIAN_WINDOW,
            minFramesBeforePublish = PitchSmoother.MIN_FRAMES_BEFORE_PUBLISH,
            emaAdmit = PitchSmoother.EMA_ADMIT,
            octaveRejectSemitones = PitchSmoother.OCTAVE_REJECT_SEMITONES,
            octaveRejectMaxFrames = PitchSmoother.OCTAVE_REJECT_MAX_FRAMES
        )
    ),
    MELODY_FAST(
        windowSizeOverride = 1024,
        hopSizeOverride = 256,
        smoothing = PitchSmoothingSettings(
            medianWindow = 1,
            minFramesBeforePublish = 1,
            emaAdmit = 1.0,
            octaveRejectSemitones = PitchSmoother.OCTAVE_REJECT_SEMITONES,
            octaveRejectMaxFrames = 1
        )
    )
}
