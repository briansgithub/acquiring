package com.acquiring.android

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.log2

class MicrophonePitchTracker(
    private val context: Context? = null,
    private val sampleRate: Int = 16000,
    private val windowSize: Int = 2048,
    private val hopSize: Int = 512
) : PitchSource {
    private val _pitchFlow = MutableStateFlow<PitchResult>(PitchResult.NoSignal)
    override val pitchFlow: StateFlow<PitchResult> = _pitchFlow.asStateFlow()

    private var job: Job? = null

    /** Signals the capture loop to wind down. The loop, not the caller, releases the recorder. */
    @Volatile
    private var running = false

    @Volatile
    private var currentTargetMidi = 0

    @Volatile
    private var currentTrackingMode: PitchTrackingMode? = null

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    sealed class PitchResult {
        object NoSignal : PitchResult()
        data class Estimate(
            val midi: Double,
            val centsError: Double,
            val confidence: Double,
            /**
             * True when this is the previous live reading being held through a brief
             * dropout rather than a fresh measurement. Safe to keep displaying so the
             * gauge does not flicker on a consonant; never safe to measure from.
             */
            val isHeld: Boolean = false
        ) : PitchResult()
        data class Error(val message: String) : PitchResult()
    }

    override fun start(targetMidi: Int) {
        start(targetMidi, PitchTrackingMode.STANDARD)
    }

    internal fun start(targetMidi: Int, trackingMode: PitchTrackingMode) {
        if (running && currentTrackingMode == trackingMode) {
            currentTargetMidi = targetMidi
            return
        }

        // Wind the previous session down and hand the new one a job that waits for it.
        // Joining here rather than in stop() keeps the caller (the Compose main thread)
        // off the blocking teardown path, while still guaranteeing the old AudioRecord is
        // fully released before a new one is built.
        val previous = job
        running = false
        previous?.cancel()
        _pitchFlow.value = PitchResult.NoSignal

        currentTargetMidi = targetMidi
        currentTrackingMode = trackingMode

        val analysisWindowSize = trackingMode.windowSizeOverride ?: windowSize
        val analysisHopSize = trackingMode.hopSizeOverride ?: hopSize

        job = scope.launch {
            previous?.join()
            running = true
            captureLoop(
                trackingMode = trackingMode,
                analysisWindowSize = analysisWindowSize,
                analysisHopSize = analysisHopSize
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun CoroutineScope.captureLoop(
        trackingMode: PitchTrackingMode,
        analysisWindowSize: Int,
        analysisHopSize: Int
    ) {
        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        if (minBufferSize == AudioRecord.ERROR_BAD_VALUE || minBufferSize == AudioRecord.ERROR) {
            _pitchFlow.value = PitchResult.Error("Unsupported audio configuration")
            return
        }

        val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var activeRecorder: AudioRecord? = null
        var scoClaimed = false

        fun releaseRecorder(rec: AudioRecord?) {
            if (rec == null) return
            try {
                if (rec.state == AudioRecord.STATE_INITIALIZED) rec.stop()
            } catch (_: Exception) {
            }
            rec.release()
        }

        fun clearSco() {
            if (scoClaimed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    audioManager?.clearCommunicationDevice()
                } catch (_: Exception) {
                }
            }
            scoClaimed = false
        }

        fun openBuiltInRecorder(): Pair<AudioRecord, String> {
            // UNPROCESSED gives the rawest signal, but the constructor succeeds on devices
            // that do not actually support it and quietly hands back processed audio, so the
            // platform capability flag is what decides whether it is worth asking for.
            val unprocessedSupported = audioManager
                ?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

            val opened = (if (unprocessedSupported) {
                createAudioRecord(
                    MediaRecorder.AudioSource.UNPROCESSED,
                    minBufferSize,
                    analysisHopSize
                )?.let { it to "UNPROCESSED" }
            } else null)
                ?: createAudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    minBufferSize,
                    analysisHopSize
                )?.let { it to "VOICE_RECOGNITION" }
                ?: createAudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    minBufferSize,
                    analysisHopSize
                )?.let { it to "MIC" }
                ?: throw IllegalStateException("Could not initialize AudioRecord")

            val builtInInput = audioManager
                ?.getDevices(AudioManager.GET_DEVICES_INPUTS)
                ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            if (builtInInput != null) {
                opened.first.setPreferredDevice(builtInInput)
            }
            return opened
        }

        fun tryOpenBluetoothScoRecorder(): Pair<AudioRecord, String>? {
            if (audioManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                return null
            }
            val mode = audioManager.mode
            if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE) {
                return null
            }
            val commDevices = audioManager.availableCommunicationDevices
            val commChoice = BluetoothScoMicPolicy.selectPreferredSco(
                commDevices.map {
                    AudioInputCandidate(
                        id = it.id,
                        productName = it.productName?.toString().orEmpty(),
                        isBluetoothSco = it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    )
                }
            ) ?: return null
            val scoOut = commDevices.firstOrNull { it.id == commChoice.id } ?: return null
            val inputDevices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val inputChoice = BluetoothScoMicPolicy.selectPreferredSco(
                inputDevices.map {
                    AudioInputCandidate(
                        id = it.id,
                        productName = it.productName?.toString().orEmpty(),
                        isBluetoothSco = it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    )
                }
            )
            val scoIn = inputChoice?.let { choice ->
                inputDevices.firstOrNull { it.id == choice.id }
            }

            if (!audioManager.setCommunicationDevice(scoOut)) {
                return null
            }
            scoClaimed = true

            val opened = createAudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                minBufferSize,
                analysisHopSize
            )?.let { it to "BT_SCO_VOICE_RECOGNITION(${scoOut.productName})" }
                ?: createAudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    minBufferSize,
                    analysisHopSize
                )?.let { it to "BT_SCO_MIC(${scoOut.productName})" }

            if (opened == null) {
                clearSco()
                return null
            }
            if (scoIn != null) {
                opened.first.setPreferredDevice(scoIn)
            }
            return opened
        }

        try {
            val initial = tryOpenBluetoothScoRecorder() ?: openBuiltInRecorder()
            activeRecorder = initial.first
            if (BuildConfig.DEBUG) {
                Log.i(
                    TAG,
                    "Capture started: source=${initial.second} rate=${sampleRate}Hz " +
                        "window=$analysisWindowSize hop=$analysisHopSize " +
                        "mode=$trackingMode sco=$scoClaimed"
                )
            }
        } catch (e: Exception) {
            clearSco()
            _pitchFlow.value = PitchResult.Error(e.message ?: "Unknown initialization error")
            return
        }

        try {
            activeRecorder!!.startRecording()

            val buffer = ShortArray(analysisWindowSize + analysisHopSize)
            val rollingBuffer = ShortArray(analysisWindowSize)
            val yinScratch = PitchDetector.YinScratchBuffers(analysisWindowSize)
            val scoSilenceDetector = ScoSilenceFallbackDetector(sampleRate)
            var writeIdx = 0

            val smoother = PitchSmoother(currentTargetMidi, trackingMode)
            var lastSmootherTargetMidi = currentTargetMidi
            var lastValidTime = 0L

            while (isActive && running) {
                val recorder = activeRecorder ?: break
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) break

                // Yield SCO immediately if a real phone call starts so the car call path
                // takes over with zero contention.
                if (scoClaimed && audioManager != null &&
                    (audioManager.mode == AudioManager.MODE_IN_CALL ||
                        audioManager.mode == AudioManager.MODE_RINGTONE)
                ) {
                    if (BuildConfig.DEBUG) {
                        Log.i(TAG, "Phone call detected; releasing BT SCO mic immediately")
                    }
                    break
                }

                // Update smoother with latest target in case it changed mid-loop
                val currentTarget = currentTargetMidi
                if (currentTarget != lastSmootherTargetMidi) {
                    // Re-score what the microphone is already hearing against the new note.
                    // The reading is real, so publishing it immediately keeps the gauge live
                    // through the transition instead of blanking for a warm-up.
                    val wasHeld = (_pitchFlow.value as? PitchResult.Estimate)?.isHeld == true
                    smoother.setTarget(currentTarget)?.let {
                        // The smoother keeps its reading through a dropout, so re-scoring
                        // one carries the hold with it rather than laundering it as live.
                        _pitchFlow.value = it.copy(isHeld = wasHeld)
                    }
                    lastSmootherTargetMidi = currentTarget
                }

                val read = recorder.read(buffer, writeIdx, analysisHopSize)
                if (read > 0) {
                    if (scoClaimed && scoSilenceDetector.observe(buffer, writeIdx, read)) {
                        if (BuildConfig.DEBUG) {
                            Log.i(
                                TAG,
                                "BT SCO delivered ${BluetoothScoMicPolicy.DEFAULT_SILENCE_FALLBACK_MS}ms " +
                                    "of digital silence; releasing SCO and falling back to built-in mic"
                            )
                        }
                        releaseRecorder(activeRecorder)
                        activeRecorder = null
                        clearSco()
                        val fallback = openBuiltInRecorder()
                        activeRecorder = fallback.first
                        activeRecorder!!.startRecording()
                        writeIdx = 0
                        smoother.reset()
                        _pitchFlow.value = PitchResult.NoSignal
                        if (BuildConfig.DEBUG) {
                            Log.i(TAG, "Fallback capture active: source=${fallback.second}")
                        }
                        continue
                    }

                    writeIdx += read

                    if (writeIdx >= analysisWindowSize) {
                        System.arraycopy(
                            buffer,
                            writeIdx - analysisWindowSize,
                            rollingBuffer,
                            0,
                            analysisWindowSize
                        )

                        val estimate = PitchDetector.estimatePitch(
                            rollingBuffer,
                            sampleRate,
                            threshold = 0.15,
                            minFreq = 65.0,
                            maxFreq = 1000.0,
                            minRms = MIN_SIGNAL_RMS,
                            scratch = yinScratch
                        )

                        processEstimate(estimate, currentTargetMidi) { result ->
                            val now = System.currentTimeMillis()
                            if (result is PitchResult.Estimate) {
                                lastValidTime = now
                                smoother.accept(result.midi, result.confidence)?.let {
                                    _pitchFlow.value = it
                                }
                            } else if (now - lastValidTime > 200) {
                                _pitchFlow.value = PitchResult.NoSignal
                                smoother.reset()
                            } else {
                                // Hold the last live reading briefly so the gauge does not
                                // flicker on a consonant or a breath, but say plainly that
                                // it is held: nothing downstream may measure from it. Only
                                // the first frame of a dropout emits, so a sustained gap is
                                // one state change rather than one per hop.
                                (_pitchFlow.value as? PitchResult.Estimate)
                                    ?.takeIf { !it.isHeld }
                                    ?.let { _pitchFlow.value = it.copy(isHeld = true) }
                            }
                        }

                        // Shift buffer to make room for next hop
                        System.arraycopy(
                            buffer,
                            analysisHopSize,
                            buffer,
                            0,
                            writeIdx - analysisHopSize
                        )
                        writeIdx -= analysisHopSize
                    }
                } else if (read < 0) {
                    _pitchFlow.value = PitchResult.Error("Audio read error: $read")
                    break
                }
                ensureActive()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _pitchFlow.value = PitchResult.Error(e.message ?: "Unknown capture error")
        } finally {
            // Teardown belongs to the capture coroutine: stop() only signals, so the blocking
            // read() above has always returned by the time the recorder is released. Releasing
            // from the caller's thread while this one sat inside read() was a use-after-free.
            releaseRecorder(activeRecorder)
            activeRecorder = null
            clearSco()
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(
        source: Int,
        minBufferSize: Int,
        analysisHopSize: Int
    ): AudioRecord? {
        return try {
            // AudioRecord sizes its buffer in BYTES; a 16-bit mono frame is 2 bytes. Hold
            // several hops so a scheduling hiccup during analysis cannot overrun the capture.
            val desiredBytes = analysisHopSize * BYTES_PER_SAMPLE * HOP_BUFFER_MULTIPLE
            val recorder = AudioRecord(
                source,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufferSize.coerceAtLeast(desiredBytes)
            )
            if (recorder.state == AudioRecord.STATE_INITIALIZED) recorder else {
                recorder.release()
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun processEstimate(
        estimate: PitchDetector.PitchEstimate,
        targetMidi: Int,
        onResult: (PitchResult) -> Unit
    ) {
        // RMS/noise-floor gating: Very sensitive thresholds
        if (estimate.rms < MIN_SIGNAL_RMS || estimate.frequencyHz <= 0.0 || estimate.confidence < 0.4) {
            onResult(PitchResult.NoSignal)
            return
        }

        val detectedMidi = 69.0 + 12.0 * log2(estimate.frequencyHz / 440.0)
        val centsError = 100.0 * (detectedMidi - targetMidi)

        // Always provide an estimate if signal is periodic, even if very far away.
        // This ensures the pinned bar appears instead of hiding entirely.
        onResult(PitchResult.Estimate(detectedMidi, centsError, estimate.confidence))
    }

    override fun stop() {
        running = false
        job?.cancel()
        job = null
        _pitchFlow.value = PitchResult.NoSignal
    }

    override fun release() {
        stop()
        scope.cancel()
    }

    private companion object {
        const val TAG = "PitchTracker"
        const val BYTES_PER_SAMPLE = 2
        const val HOP_BUFFER_MULTIPLE = 8
        const val MIN_SIGNAL_RMS = 0.0005
    }
}
