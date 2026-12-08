package com.acquiring.android

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

internal val NO_SIGNAL_PITCH_FLOW: StateFlow<MicrophonePitchTracker.PitchResult> =
    MutableStateFlow<MicrophonePitchTracker.PitchResult>(MicrophonePitchTracker.PitchResult.NoSignal).asStateFlow()

internal enum class MicrophonePitchOwner {
    PLAYBACK_PERSISTENT,
    SINGING_TOOL
}

/**
 * A [PitchSource] lease that can only control the shared microphone while it owns it.
 *
 * Call [claim] before starting a new interaction. Once another lease claims the microphone,
 * delayed stop/start calls from this lease are ignored so they cannot disrupt the new owner.
 */
internal interface ExclusivePitchSource : PitchSource {
    val ownsMicrophone: StateFlow<Boolean>
    fun claim(trackingMode: PitchTrackingMode = PitchTrackingMode.STANDARD)
}

/** Serializes the app's playback-related microphone interactions over one pitch tracker. */
internal class MicrophonePitchCoordinator(
    private val delegate: PitchSource
) {
    private val lock = Any()
    private val ownership = MicrophonePitchOwner.entries.associateWith { MutableStateFlow(false) }
    private var owner: MicrophonePitchOwner? = null
    private var ownerTrackingMode = PitchTrackingMode.STANDARD
    private var isReleased = false

    fun sourceFor(requestedOwner: MicrophonePitchOwner): ExclusivePitchSource =
        OwnedPitchSource(requestedOwner)

    fun release() {
        synchronized(lock) {
            if (isReleased) return
            isReleased = true
            delegate.release()
            owner = null
            ownerTrackingMode = PitchTrackingMode.STANDARD
            ownership.values.forEach { it.value = false }
        }
    }

    private fun claim(
        requestedOwner: MicrophonePitchOwner,
        trackingMode: PitchTrackingMode
    ) {
        synchronized(lock) {
            if (isReleased) return
            ownerTrackingMode = trackingMode
            if (owner == requestedOwner) return
            delegate.stop()
            owner?.let { ownership.getValue(it).value = false }
            owner = requestedOwner
            ownership.getValue(requestedOwner).value = true
        }
    }

    private fun start(requestedOwner: MicrophonePitchOwner, targetMidi: Int) {
        synchronized(lock) {
            if (isReleased || owner != requestedOwner) return
            val tracker = delegate as? MicrophonePitchTracker
            if (tracker != null) {
                tracker.start(targetMidi, ownerTrackingMode)
            } else {
                delegate.start(targetMidi)
            }
        }
    }

    private fun retarget(requestedOwner: MicrophonePitchOwner, targetMidi: Int) {
        synchronized(lock) {
            if (isReleased || owner != requestedOwner) return
            delegate.retarget(targetMidi)
        }
    }

    private fun stop(requestedOwner: MicrophonePitchOwner) {
        synchronized(lock) {
            if (isReleased || owner != requestedOwner) return
            delegate.stop()
            owner = null
            ownerTrackingMode = PitchTrackingMode.STANDARD
            ownership.getValue(requestedOwner).value = false
        }
    }

    private inner class OwnedPitchSource(
        private val requestedOwner: MicrophonePitchOwner
    ) : ExclusivePitchSource {
        override val ownsMicrophone: StateFlow<Boolean> =
            ownership.getValue(requestedOwner).asStateFlow()
        override val pitchFlow: StateFlow<MicrophonePitchTracker.PitchResult> =
            OwnedPitchFlow(delegate.pitchFlow, ownsMicrophone)

        override fun claim(trackingMode: PitchTrackingMode) =
            this@MicrophonePitchCoordinator.claim(requestedOwner, trackingMode)

        override fun start(targetMidi: Int) =
            this@MicrophonePitchCoordinator.start(requestedOwner, targetMidi)

        override fun retarget(targetMidi: Int) =
            this@MicrophonePitchCoordinator.retarget(requestedOwner, targetMidi)

        override fun stop() = this@MicrophonePitchCoordinator.stop(requestedOwner)

        override fun release() = stop()
    }

    private class OwnedPitchFlow(
        private val delegate: StateFlow<MicrophonePitchTracker.PitchResult>,
        private val owns: StateFlow<Boolean>
    ) : StateFlow<MicrophonePitchTracker.PitchResult> {
        override val value: MicrophonePitchTracker.PitchResult
            get() = if (owns.value) delegate.value else MicrophonePitchTracker.PitchResult.NoSignal

        override val replayCache: List<MicrophonePitchTracker.PitchResult>
            get() = listOf(value)

        override suspend fun collect(
            collector: FlowCollector<MicrophonePitchTracker.PitchResult>
        ): Nothing {
            combine(delegate, owns) { pitch, owned ->
                if (owned) pitch else MicrophonePitchTracker.PitchResult.NoSignal
            }.distinctUntilChanged().collect(collector)
            awaitCancellation()
        }
    }
}
