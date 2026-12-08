package com.acquiring.android

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

object AudioEngine {
    /**
     * The device's own output rate. Synthesising at anything else only buys a
     * resampling pass in front of whatever effects are attached to the session.
     */
    private val SAMPLE_RATE: Int get() = AppAudioOutput.sampleRate
    private const val MAX_STATIC_PLAYBACK_MS = 30_000
    /** Ramp applied when a card preview is retired early, matching the timeline handoff. */
    private const val PREVIEW_FADE_OUT_MS = 24
    private const val TAG = "AudioEngine"
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Declaration order is the menu order: categories alphabetically (Synths
    // before Waveforms), and within each category the entries sort by
    // displayName, not by entry name. The instrument menus render entries as-is.
    enum class Waveform(val displayName: String) {
        CHURCH_ORGAN("Church Organ"),
        ELECTRIC_PIANO("Electric Piano"),
        MARIMBA("Marimba"),
        REED_ORGAN("Reed Organ"),
        STRINGS("Strings"),
        CLARINET("Synth Clarinet"),
        FLUTE("Synth Flute"),
        VIBRAPHONE("Vibraphone"),
        WARM_ORGAN("Warm Organ"),
        SAWTOOTH("Sawtooth"),
        SINE("Sine"),
        SQUARE("Square"),
        TRIANGLE("Triangle")
    }

    enum class PlaybackChannel {
        MELODY, CHORD, PREVIEW,

        /** A held reference tone; owned by [startDrone]/[stopDrone], not by transport or card previews. */
        DRONE
    }

    // The drone is deliberately outside "all": pausing, resetting or tapping a card must not cut it.
    private val allPlaybackChannels = PlaybackChannel.entries.filter { it != PlaybackChannel.DRONE }.toSet()

    private val droneChannels = setOf(PlaybackChannel.DRONE)
    private const val DRONE_FIRST_CHUNK_MS = 2_000
    private const val DRONE_CHUNK_MS = 20_000
    private const val DRONE_CHUNK_OVERLAP_MS = 20L
    private const val DRONE_FADE_OUT_MS = 120
    private var droneJob: kotlinx.coroutines.Job? = null
    private val _droneKey = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Identifies what the drone is sounding (the caller's key), or null when it is off. */
    val droneKey: kotlinx.coroutines.flow.StateFlow<String?> = _droneKey

    /**
     * Holds [midiNotes] indefinitely on the DRONE channel. Static buffers are capped, so the tone
     * is rendered in chunks and the next one is synthesised while the current one plays.
     */
    fun startDrone(key: String, midiNotes: List<Int>) {
        stopDrone()
        val notes = midiNotes.toList()
        _droneKey.value = key
        val token = capturePlaybackToken(PlaybackChannel.DRONE)
        droneJob = engineScope.launch {
            var chunkMs = DRONE_FIRST_CHUNK_MS
            var current = prepareChord(notes, chunkMs, channel = PlaybackChannel.DRONE, playbackToken = token)
            while (isActive && current != null) {
                val startedAt = System.nanoTime()
                if (!startPreparedPlayback(current)) break
                val playedMs = chunkMs
                chunkMs = DRONE_CHUNK_MS
                current = prepareChord(notes, chunkMs, channel = PlaybackChannel.DRONE, playbackToken = token)
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                delay((playedMs - DRONE_CHUNK_OVERLAP_MS - elapsedMs).coerceAtLeast(0L))
            }
            if (isActive) _droneKey.compareAndSet(key, null)
        }
    }

    fun stopDrone() {
        droneJob?.cancel()
        droneJob = null
        _droneKey.value = null
        val sounding = synchronized(activeTracks) {
            invalidatePendingPlayback(droneChannels)
            PlaybackSnapshot(
                activeTracks.filter { it.channel in droneChannels }.mapTo(mutableSetOf()) { it.id }
            )
        }
        fadeOutAndStopPlayback(sounding, durationMs = DRONE_FADE_OUT_MS)
    }

    var currentWaveform = Waveform.CLARINET
    var globalTranspose = 0

    class PlaybackSnapshot internal constructor(internal val trackIds: Set<Long>)

    class PlaybackToken internal constructor(
        internal val channel: PlaybackChannel,
        internal val generation: Long
    )

    class PreparedPlayback internal constructor(
        internal val track: AudioTrack,
        internal val channel: PlaybackChannel,
        internal val sampleCount: Int,
        internal val fadeInMs: Int,
        internal val generation: Long
    ) {
        internal val consumed = AtomicBoolean(false)
    }

    private data class ActiveTrack(
        val id: Long,
        val track: AudioTrack,
        val channel: PlaybackChannel,
        val sampleCount: Int,
        var transitionGain: Float = 1f
    )

    private val activeTracks = mutableListOf<ActiveTrack>()
    private var nextTrackId = 1L
    // Incremented per layer whenever playback is replaced. A synthesis job
    // that started before its layer changed must not register a late track.
    private val playbackGenerations = LongArray(PlaybackChannel.entries.size)

    private fun invalidatePendingPlayback(channels: Set<PlaybackChannel>) {
        channels.forEach { channel -> playbackGenerations[channel.ordinal]++ }
    }

    internal fun staticPlaybackSampleCount(
        durationMs: Int,
        arpeggiate: Boolean,
        noteCount: Int,
        stepMs: Int
    ): Int {
        val maxStaticSamples = SAMPLE_RATE.toLong() * MAX_STATIC_PLAYBACK_MS / 1_000L
        val requestedSamples = if (arpeggiate && noteCount > 1) {
            val stepSamples = SAMPLE_RATE.toLong() * stepMs.coerceAtLeast(1) / 1_000L
            noteCount.toLong() * stepSamples.coerceAtLeast(200L)
        } else {
            SAMPLE_RATE.toLong() * durationMs.coerceAtLeast(1) / 1_000L
        }
        return requestedSamples.coerceIn(200L, maxStaticSamples).toInt()
    }

    internal fun staticTrackCanAcceptData(state: Int): Boolean =
        state == AudioTrack.STATE_INITIALIZED || state == AudioTrack.STATE_NO_STATIC_DATA

    fun capturePlaybackToken(channel: PlaybackChannel): PlaybackToken = synchronized(activeTracks) {
        PlaybackToken(channel, playbackGenerations[channel.ordinal])
    }

    fun isPlaybackTokenCurrent(token: PlaybackToken): Boolean = synchronized(activeTracks) {
        playbackGenerations[token.channel.ordinal] == token.generation
    }

    /**
     * Applies the fade a transition is part-way through. This is the only thing left on
     * AudioTrack.setVolume: every gain the listener controls is rendered into the samples
     * instead, so what a screen recorder captures is what the speaker was asked to play.
     */
    private fun applyTrackGain(active: ActiveTrack) {
        try {
            active.track.setVolume(active.transitionGain.coerceIn(0f, 1f))
        } catch (_: Exception) {}
    }

    fun hasPlayback(channels: Set<PlaybackChannel>): Boolean = synchronized(activeTracks) {
        activeTracks.any { it.channel in channels }
    }

    fun snapshotPlayback(channels: Set<PlaybackChannel>): PlaybackSnapshot = synchronized(activeTracks) {
        PlaybackSnapshot(activeTracks.filter { it.channel in channels }.mapTo(mutableSetOf()) { it.id })
    }

    /** Prevent an in-flight synthesis job from registering a stale track. */
    fun cancelPendingPlayback(channels: Set<PlaybackChannel> = allPlaybackChannels) {
        synchronized(activeTracks) { invalidatePendingPlayback(channels) }
    }

    fun pausePlayback(channels: Set<PlaybackChannel>) {
        synchronized(activeTracks) {
            activeTracks.filter { it.channel in channels }.forEach { active ->
                try {
                    if (active.track.playState == AudioTrack.PLAYSTATE_PLAYING) active.track.pause()
                } catch (_: Exception) {}
            }
        }
    }

    fun resumePlayback(channels: Set<PlaybackChannel>) {
        synchronized(activeTracks) {
            activeTracks.filter { it.channel in channels }.forEach { active ->
                try {
                    if (active.track.playState == AudioTrack.PLAYSTATE_PAUSED) active.track.play()
                } catch (_: Exception) {}
            }
        }
    }

    fun pauseAllPlayback() = pausePlayback(allPlaybackChannels)

    fun resumeAllPlayback() = resumePlayback(allPlaybackChannels)

    private fun removeTracks(trackIds: Set<Long>): List<ActiveTrack> = synchronized(activeTracks) {
        val removed = activeTracks.filter { it.id in trackIds }
        activeTracks.removeAll { it.id in trackIds }
        removed
    }

    private fun stopAndRelease(tracks: List<ActiveTrack>) {
        tracks.forEach { active ->
            try {
                active.track.stop()
                active.track.release()
            } catch (_: Exception) {}
        }
    }

    fun stopPlayback(channels: Set<PlaybackChannel>) {
        val tracks = synchronized(activeTracks) {
            invalidatePendingPlayback(channels)
            val removed = activeTracks.filter { it.channel in channels }
            activeTracks.removeAll { it.channel in channels }
            removed
        }
        stopAndRelease(tracks)
    }

    fun stopPlayback(snapshot: PlaybackSnapshot) {
        stopAndRelease(removeTracks(snapshot.trackIds))
    }

    /**
     * Gain multipliers a fade-out walks through before the track is stopped. The last
     * one is always exactly zero: a track released while still sounding leaves a step
     * behind, which is what a click is.
     */
    internal fun fadeOutGainRamp(durationMs: Int): List<Float> {
        val steps = (durationMs / 4).coerceIn(2, 12)
        return (1..steps).map { step -> 1f - step.toFloat() / steps }
    }

    fun fadeOutAndStopPlayback(snapshot: PlaybackSnapshot, durationMs: Int = 24) {
        if (snapshot.trackIds.isEmpty()) return
        if (durationMs <= 0) {
            stopPlayback(snapshot)
            return
        }

        engineScope.launch {
            val startingGains = synchronized(activeTracks) {
                activeTracks
                    .filter { it.id in snapshot.trackIds }
                    .associate { it.id to it.transitionGain }
            }
            val ramp = fadeOutGainRamp(durationMs)
            val stepDelayMs = (durationMs / ramp.size).toLong().coerceAtLeast(1L)
            for (fractionRemaining in ramp) {
                synchronized(activeTracks) {
                    activeTracks.filter { it.id in snapshot.trackIds }.forEach { active ->
                        active.transitionGain = (startingGains[active.id] ?: 1f) * fractionRemaining
                        applyTrackGain(active)
                    }
                }
                delay(stepDelayMs)
            }
            stopPlayback(snapshot)
        }
    }

    private fun fadeInPlayback(trackId: Long, durationMs: Int) {
        if (durationMs <= 0) return
        engineScope.launch {
            val steps = (durationMs / 4).coerceIn(2, 12)
            val stepDelayMs = (durationMs / steps).toLong().coerceAtLeast(1L)
            for (step in 1..steps) {
                val found = synchronized(activeTracks) {
                    val active = activeTracks.firstOrNull { it.id == trackId } ?: return@synchronized false
                    active.transitionGain = step.toFloat() / steps
                    applyTrackGain(active)
                    true
                }
                if (!found) return@launch
                delay(stepDelayMs)
            }
        }
    }

    /**
     * Retires whatever a card is currently sounding. A preview holds a flat envelope
     * until its last 23ms, so stopping one outright truncates it wherever the waveform
     * happens to be — audibly, on every re-tap. Ramp it down instead, and invalidate the
     * channel first so an in-flight synthesis job cannot register a track behind the fade.
     */
    fun stopPreviewPlayback() {
        val sounding = synchronized(activeTracks) {
            invalidatePendingPlayback(setOf(PlaybackChannel.PREVIEW))
            PlaybackSnapshot(
                activeTracks
                    .filter { it.channel == PlaybackChannel.PREVIEW }
                    .mapTo(mutableSetOf()) { it.id }
            )
        }
        fadeOutAndStopPlayback(sounding, durationMs = PREVIEW_FADE_OUT_MS)
    }

    fun stopAllPlayback() {
        val tracks = synchronized(activeTracks) {
            invalidatePendingPlayback(allPlaybackChannels)
            val removed = activeTracks.toList()
            activeTracks.clear()
            removed
        }
        stopAndRelease(tracks)
    }

    fun releasePreparedPlayback(prepared: PreparedPlayback) {
        if (!prepared.consumed.compareAndSet(false, true)) return
        try {
            prepared.track.release()
        } catch (_: Exception) {}
    }

    private fun activatePreparedPlaybackLocked(
        prepared: PreparedPlayback,
        skipMs: Int = 0
    ): ActiveTrack? {
        if (!prepared.consumed.compareAndSet(false, true)) return null
        return try {
            if (skipMs > 0 && prepared.sampleCount > 1) {
                val skipFrames = (SAMPLE_RATE.toLong() * skipMs.coerceAtLeast(0) / 1_000L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt()
                    .coerceIn(0, prepared.sampleCount - 1)
                prepared.track.setPlaybackHeadPosition(skipFrames)
            }
            val active = ActiveTrack(
                id = nextTrackId++,
                track = prepared.track,
                channel = prepared.channel,
                sampleCount = prepared.sampleCount,
                transitionGain = if (prepared.fadeInMs > 0) 0f else 1f
            )
            applyTrackGain(active)
            prepared.track.play()
            activeTracks.add(active)
            active
        } catch (error: Exception) {
            Log.w(TAG, "Unable to start prepared playback", error)
            try {
                prepared.track.release()
            } catch (_: Exception) {}
            null
        }
    }

    private fun monitorPlayback(active: ActiveTrack) {
        engineScope.launch {
            val sampleRate = SAMPLE_RATE.coerceAtLeast(1)
            while (true) {
                val remainingFrames = try {
                    if (active.track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        -1
                    } else {
                        active.sampleCount - active.track.playbackHeadPosition
                    }
                } catch (_: Exception) {
                    -1
                }
                if (remainingFrames <= 0) break
                val sleepMs = (remainingFrames * 1000L / sampleRate).coerceIn(20L, 120L)
                delay(sleepMs)
            }
            try {
                val shouldRelease = synchronized(activeTracks) {
                    val state = runCatching { active.track.playState }.getOrDefault(AudioTrack.PLAYSTATE_STOPPED)
                    if (state == AudioTrack.PLAYSTATE_PAUSED) {
                        false
                    } else {
                        activeTracks.remove(active)
                        true
                    }
                }
                if (shouldRelease) {
                    active.track.stop()
                    active.track.release()
                }
            } catch (_: Exception) {}
        }
    }

    fun startPreparedPlayback(prepared: PreparedPlayback, skipMs: Int = 0): Boolean {
        val active = synchronized(activeTracks) {
            if (playbackGenerations[prepared.channel.ordinal] != prepared.generation) {
                null
            } else {
                activatePreparedPlaybackLocked(prepared, skipMs)
            }
        }
        if (active == null) {
            releasePreparedPlayback(prepared)
            return false
        }
        if (prepared.fadeInMs > 0) fadeInPlayback(active.id, prepared.fadeInMs)
        monitorPlayback(active)
        return true
    }

    /**
     * Replaces the current timeline with tracks rendered during the current
     * generation. Synthesis and AudioTrack writes are already complete, so the
     * old-to-new handoff contains only stop/play operations.
     */
    fun replacePlaybackWithPrepared(
        channels: Set<PlaybackChannel>,
        preparedPlayback: List<PreparedPlayback>,
        skipMs: Int = 0
    ): Boolean {
        if (preparedPlayback.isEmpty() || preparedPlayback.any { it.channel !in channels }) return false

        val started = mutableListOf<Pair<ActiveTrack, PreparedPlayback>>()
        val replaced = synchronized(activeTracks) {
            val isCurrent = preparedPlayback.all { prepared ->
                !prepared.consumed.get() &&
                    playbackGenerations[prepared.channel.ordinal] == prepared.generation
            }
            if (!isCurrent) return@synchronized false

            val oldTracks = activeTracks.filter { it.channel in channels }
            activeTracks.removeAll { it.channel in channels }
            invalidatePendingPlayback(channels)
            stopAndRelease(oldTracks)

            preparedPlayback.forEach { prepared ->
                activatePreparedPlaybackLocked(prepared, skipMs)?.let { active ->
                    started += active to prepared
                }
            }
            started.size == preparedPlayback.size
        }

        if (!replaced) {
            val partialTracks = synchronized(activeTracks) {
                val partialIds = started.mapTo(mutableSetOf()) { (active, _) -> active.id }
                val removed = activeTracks.filter { it.id in partialIds }
                activeTracks.removeAll { it.id in partialIds }
                removed
            }
            stopAndRelease(partialTracks)
            preparedPlayback.forEach(::releasePreparedPlayback)
            return false
        }
        started.forEach { (active, prepared) ->
            if (prepared.fadeInMs > 0) fadeInPlayback(active.id, prepared.fadeInMs)
            monitorPlayback(active)
        }
        return true
    }

    private suspend fun prepareChordPlayback(
        midiNotes: List<Int>,
        durationMs: Int = 450,
        arpeggiate: Boolean = false,
        stepMs: Int = 80,
        volume: Float = 1.0f,
        channel: PlaybackChannel = PlaybackChannel.CHORD,
        fadeInMs: Int = 0,
        playbackToken: PlaybackToken? = null
    ): PreparedPlayback? {
        val validNotes = midiNotes.filter { it > 0 }.map { it + globalTranspose }
        if (validNotes.isEmpty()) return null
        val freqs = validNotes.map { midi -> 440.0 * Math.pow(2.0, (midi - 69) / 12.0) }
        return synthesizeNotes(
            freqs,
            durationMs,
            arpeggiate,
            stepMs,
            volume,
            channel,
            fadeInMs,
            playbackToken
        )
    }

    /**
     * Synthesizes and plays literal frequencies (Hz), bypassing MIDI/note quantization and the
     * app-wide transpose. Callers use this path for already-measured physical pitches, where
     * applying transpose again would no longer reproduce what the microphone captured.
     */
    suspend fun playExactFrequencies(
        frequenciesHz: List<Double>,
        durationMs: Int = 1000,
        volume: Float = 1.0f,
        channel: PlaybackChannel = PlaybackChannel.PREVIEW,
        fadeInMs: Int = 0,
        playbackToken: PlaybackToken? = null
    ) {
        val exactFrequencies = literalPlaybackFrequencies(frequenciesHz)
        if (exactFrequencies.isEmpty()) return
        val prepared = synthesizeNotes(
            exactFrequencies,
            durationMs,
            arpeggiate = false,
            stepMs = 80,
            volume = volume,
            channel = channel,
            fadeInMs = fadeInMs,
            playbackToken = playbackToken
        )
            ?: return
        if (!currentCoroutineContext().isActive) {
            releasePreparedPlayback(prepared)
            return
        }
        startPreparedPlayback(prepared)
    }

    internal fun literalPlaybackFrequencies(frequenciesHz: List<Double>): List<Double> =
        frequenciesHz.filter { it.isFinite() && it > 0.0 }

    /**
     * Fills one static playback buffer. Pure apart from [shouldAbort], which is polled every
     * 2048 samples so a caller can drop a buffer whose playback was superseded mid-render.
     */
    internal fun renderStaticSamples(
        freqs: List<Double>,
        durationMs: Int,
        arpeggiate: Boolean,
        stepMs: Int,
        waveform: Waveform,
        gain: Float = 1f,
        shouldAbort: () -> Boolean = { false }
    ): ShortArray? {
        val validNotes = freqs
        if (validNotes.isEmpty()) return null
        val renderedGain = gain.coerceIn(0f, 1f)

        val numNotes = validNotes.size
        val stepSamples = (SAMPLE_RATE.toLong() * stepMs.coerceAtLeast(1) / 1_000L)
            .coerceIn(200L, Int.MAX_VALUE.toLong())
            .toInt()
        val requestedSamples = staticPlaybackSampleCount(
            durationMs = durationMs,
            arpeggiate = arpeggiate,
            noteCount = numNotes,
            stepMs = stepMs
        )
        // An arpeggio has to finish on a slot boundary. Each slot fades itself in and
        // out, so a buffer cut part-way through one ends at full envelope, and the
        // AudioTrack turns that step into a click when playback stops.
        val numSamples = if (arpeggiate && numNotes > 1) {
            (requestedSamples / stepSamples).coerceAtLeast(1) * stepSamples
        } else {
            requestedSamples
        }

        val samples = ShortArray(numSamples)

        val sampleRate = SAMPLE_RATE
        val invSampleRate = 1.0 / sampleRate
        val voices = validNotes.map { frequency -> SynthVoice(frequency, waveform, sampleRate) }
        val attackSamples = (stepSamples * 0.08).toInt().coerceIn(10, 80)
        val releaseSamples = (stepSamples * 0.12).toInt().coerceIn(15, 120)
        val invAttackSamples = 1.0 / attackSamples
        val invReleaseSamples = 1.0 / releaseSamples

        for (i in 0 until numSamples) {
            if ((i and 2047) == 0 && shouldAbort()) return null
            var sum = 0.0

            if (!arpeggiate || numNotes <= 1) {
                // Simultaneous block chord
                val env = when {
                    i < 200 -> i * (1.0 / 200.0)
                    i > numSamples - 1000 -> ((numSamples - i) * (1.0 / 1000.0)).coerceAtLeast(0.0)
                    else -> 1.0
                }
                val elapsedSeconds = i * invSampleRate

                for (voice in voices) {
                    val wave = voice.nextSample(env, elapsedSeconds)
                    // Use a fixed scaling factor instead of 1/numNotes so that the 
                    // root note volume remains consistent relative to the melody 
                    // regardless of the chord's complexity.
                    sum += wave * 0.15 * env
                }
            } else {
                // Non-overlapping monophonic arpeggiated chord
                val noteIdx = (i / stepSamples).coerceIn(0, numNotes - 1)
                val noteSampleIdx = i % stepSamples
                val voice = voices[noteIdx]
                val noteElapsedSeconds = noteSampleIdx * invSampleRate

                val env = when {
                    noteSampleIdx < attackSamples -> noteSampleIdx * invAttackSamples
                    noteSampleIdx > stepSamples - releaseSamples -> (stepSamples - noteSampleIdx) * invReleaseSamples
                    else -> 1.0
                }

                val wave = voice.nextSample(env, noteElapsedSeconds, arpeggiated = true)
                // Match the perceived loudness of the block chord scaling.
                sum = wave * 0.25 * env
            }

            samples[i] = (sum * renderedGain * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return samples
    }

    private suspend fun synthesizeNotes(
        freqs: List<Double>,
        durationMs: Int,
        arpeggiate: Boolean,
        stepMs: Int,
        volume: Float,
        channel: PlaybackChannel,
        fadeInMs: Int,
        playbackToken: PlaybackToken?
    ): PreparedPlayback? = withContext(Dispatchers.Default) {
        if (playbackToken != null && playbackToken.channel != channel) return@withContext null
        val generation = playbackToken?.generation
            ?: synchronized(activeTracks) { playbackGenerations[channel.ordinal] }
        if (synchronized(activeTracks) { playbackGenerations[channel.ordinal] != generation }) {
            return@withContext null
        }
        val playbackContext = currentCoroutineContext()
        // Keep one preset for the entire rendered buffer. The dropdown may be
        // changed while synthesis is running, and preset-specific state (such
        // as a plucked-string delay line) is allocated below.
        val waveform = currentWaveform
        val validNotes = freqs
        if (validNotes.isEmpty()) return@withContext null

        val samples = renderStaticSamples(
            freqs = validNotes,
            durationMs = durationMs,
            arpeggiate = arpeggiate,
            stepMs = stepMs,
            waveform = waveform,
            gain = volume
        ) {
            // Synthesis can take longer than a short note. Stop promptly when
            // its parent playback job is cancelled or the timeline is replaced.
            !playbackContext.isActive ||
                synchronized(activeTracks) { playbackGenerations[channel.ordinal] != generation }
        } ?: return@withContext null
        val numSamples = samples.size

        // A paused/restarted timeline cancels its child playback jobs.  Do not
        // create a late AudioTrack after that cancellation has already happened.
        if (!playbackContext.isActive || synchronized(activeTracks) { playbackGenerations[channel.ordinal] != generation }) {
            return@withContext null
        }

        var trackToRelease: AudioTrack? = null
        try {
            val bufferSizeBytes = numSamples * 2
            val track = AudioTrack.Builder()
                // Every preview shares the app's session, so an equaliser attached to
                // it keeps one effect chain rather than rebuilding one per tap.
                .setSessionId(AppAudioOutput.sessionId)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSizeBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            trackToRelease = track
            check(staticTrackCanAcceptData(track.state)) {
                "Static AudioTrack failed to initialize (state=${track.state})"
            }

            var written = 0
            while (written < numSamples) {
                // The three-argument overload is the established blocking API for
                // MODE_STATIC tracks. Loop so a valid partial write is completed.
                val count = track.write(samples, written, numSamples - written)
                if (count <= 0) break
                written += count
            }
            if (written == numSamples) {
                if (!playbackContext.isActive ||
                    synchronized(activeTracks) { playbackGenerations[channel.ordinal] != generation }
                ) {
                    try {
                        track.release()
                    } catch (_: Exception) {}
                    return@withContext null
                }
                PreparedPlayback(
                    track = track,
                    channel = channel,
                    sampleCount = numSamples,
                    fadeInMs = fadeInMs,
                    generation = generation
                ).also { trackToRelease = null }
            } else {
                try {
                    track.release()
                } catch (_: Exception) {}
                trackToRelease = null
                null
            }
        } catch (error: Exception) {
            Log.w(TAG, "Unable to prepare static preview playback", error)
            try {
                trackToRelease?.release()
            } catch (_: Exception) {}
            null
        }
    }

    suspend fun prepareChord(
        midiNotes: List<Int>,
        durationMs: Int = 450,
        arpeggiate: Boolean = false,
        stepMs: Int = 80,
        volume: Float = 1.0f,
        channel: PlaybackChannel = PlaybackChannel.CHORD,
        fadeInMs: Int = 0,
        playbackToken: PlaybackToken? = null
    ): PreparedPlayback? = prepareChordPlayback(
        midiNotes = midiNotes,
        durationMs = durationMs,
        arpeggiate = arpeggiate,
        stepMs = stepMs,
        volume = volume,
        channel = channel,
        fadeInMs = fadeInMs,
        playbackToken = playbackToken
    )

    suspend fun playChord(
        midiNotes: List<Int>,
        durationMs: Int = 450,
        arpeggiate: Boolean = false,
        stepMs: Int = 80,
        volume: Float = 1.0f,
        channel: PlaybackChannel = PlaybackChannel.CHORD,
        fadeInMs: Int = 0,
        playbackToken: PlaybackToken? = null
    ): Boolean {
        val prepared = prepareChordPlayback(
            midiNotes = midiNotes,
            durationMs = durationMs,
            arpeggiate = arpeggiate,
            stepMs = stepMs,
            volume = volume,
            channel = channel,
            fadeInMs = fadeInMs,
            playbackToken = playbackToken
        ) ?: return false

        if (!currentCoroutineContext().isActive) {
            releasePreparedPlayback(prepared)
            return false
        }
        return startPreparedPlayback(prepared)
    }
}
