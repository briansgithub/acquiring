package com.acquiring.android

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/** Stateful oscillator shared by the preview and streaming playback paths. */
internal class SynthVoice(
    val frequencyHz: Double,
    private val waveform: AudioEngine.Waveform,
    private val sampleRate: Int
) {
    // Matched to iOS using frequency-weighted levels across representative notes:
    // 100 ms attacks for strings, nylon guitar and marimba; 300 ms for the others.
    // Apply once per voice so previews, chords and streaming share the same balance.
    private val instrumentGain = when (waveform) {
        AudioEngine.Waveform.SINE -> 1.00
        AudioEngine.Waveform.SQUARE -> 0.49
        AudioEngine.Waveform.SAWTOOTH -> 0.74
        AudioEngine.Waveform.TRIANGLE -> 1.18
        AudioEngine.Waveform.STRINGS -> 1.74
        AudioEngine.Waveform.ELECTRIC_PIANO -> 0.61
        AudioEngine.Waveform.WARM_ORGAN -> 1.22
        AudioEngine.Waveform.CHURCH_ORGAN -> 1.57
        AudioEngine.Waveform.CLARINET -> 1.13
        AudioEngine.Waveform.FLUTE -> 1.09
        AudioEngine.Waveform.REED_ORGAN -> 1.26
        AudioEngine.Waveform.MARIMBA -> 1.31
        AudioEngine.Waveform.VIBRAPHONE -> 0.65
    }

    private var phase = 0.0
    private var modPhase = 0.0
    private val delayLine: DoubleArray
    private var delayPointer = 0

    // Per-sample phase steps, worked out once per voice.
    private val phaseStep = frequencyHz / sampleRate
    private val pianoModStep = frequencyHz * 2.0 / sampleRate
    private val arpeggiatedPianoModStep = frequencyHz * 1.5 / sampleRate
    private val churchOrganModStep = frequencyHz * 0.5 / sampleRate
    private val vibraphoneModStep = frequencyHz * 4.0 / sampleRate
    private val fluteModStep = 5.2 / sampleRate

    // Pipe ranks from 16-foot through mixtures, referenced to the suboctave.
    // Filter once per voice so high notes do not fold upper ranks below Nyquist.
    private val churchOrganRatios: DoubleArray
    private val churchOrganWeights: DoubleArray

    init {
        val partials = if (waveform == AudioEngine.Waveform.CHURCH_ORGAN) {
            listOf(
                1.0 to 0.16, 2.0 to 0.44, 4.0 to 0.18, 6.0 to 0.10,
                8.0 to 0.07, 12.0 to 0.035, 16.0 to 0.015
            ).filter { (ratio, _) -> frequencyHz * 0.5 * ratio < sampleRate * 0.5 }
        } else {
            emptyList()
        }
        churchOrganRatios = DoubleArray(partials.size) { partials[it].first }
        churchOrganWeights = DoubleArray(partials.size) { partials[it].second }

        val period = sampleRate / frequencyHz
        delayLine = when (waveform) {
            AudioEngine.Waveform.STRINGS -> {
                val noise = DoubleArray(period.toInt().coerceAtLeast(2)) {
                    Math.random() * 2.0 - 1.0
                }
                for (index in 1 until noise.size) {
                    noise[index] = noise[index] * 0.35 + noise[index - 1] * 0.65
                }
                noise
            }

            else -> DoubleArray(0)
        }
    }

    fun nextSample(
        envelope: Double,
        elapsedSeconds: Double,
        arpeggiated: Boolean = false
    ): Double {
        val wave = when (waveform) {
            AudioEngine.Waveform.SINE -> UnitSine.of(phase)
            AudioEngine.Waveform.SQUARE -> if (phase < 0.5) 1.0 else -1.0
            AudioEngine.Waveform.SAWTOOTH -> phase * 2.0 - 1.0
            AudioEngine.Waveform.TRIANGLE -> {
                if (phase < 0.5) 4.0 * phase - 1.0 else 3.0 - 4.0 * phase
            }

            AudioEngine.Waveform.STRINGS -> {
                val output = delayLine[delayPointer]
                val next = (delayPointer + 1) % delayLine.size
                delayLine[delayPointer] = (output + delayLine[next]) * 0.497
                delayPointer = next
                output
            }

            AudioEngine.Waveform.ELECTRIC_PIANO -> {
                val modulationIndex = if (arpeggiated) 3.0 * envelope else 2.0 * envelope
                val modulator = UnitSine.of(modPhase) * modulationIndex
                val output = UnitSine.of(phase + modulator * INVERSE_TWO_PI)
                modPhase = wrapUnitPhase(modPhase + if (arpeggiated) arpeggiatedPianoModStep else pianoModStep)
                output
            }

            AudioEngine.Waveform.WARM_ORGAN -> {
                0.68 * UnitSine.of(phase) + 0.22 * UnitSine.of(phase * 2.0) + 0.10 * UnitSine.of(phase * 3.0)
            }

            AudioEngine.Waveform.CHURCH_ORGAN -> {
                var output = 0.0
                for (index in churchOrganRatios.indices) {
                    output += churchOrganWeights[index] * UnitSine.of(modPhase * churchOrganRatios[index])
                }
                modPhase = wrapUnitPhase(modPhase + churchOrganModStep)
                output
            }

            AudioEngine.Waveform.CLARINET -> {
                0.74 * UnitSine.of(phase) + 0.19 * UnitSine.of(phase * 3.0) + 0.07 * UnitSine.of(phase * 5.0)
            }

            AudioEngine.Waveform.FLUTE -> {
                val vibratoPhase = phase + 0.0025 * UnitSine.of(modPhase)
                val output = 0.91 * UnitSine.of(vibratoPhase) + 0.07 * UnitSine.of(vibratoPhase * 2.0) +
                    0.02 * UnitSine.of(vibratoPhase * 4.0)
                modPhase = wrapUnitPhase(modPhase + fluteModStep)
                output
            }

            AudioEngine.Waveform.REED_ORGAN -> {
                0.54 * UnitSine.of(phase) + 0.25 * UnitSine.of(phase * 2.0) +
                    0.14 * UnitSine.of(phase * 3.0) + 0.07 * UnitSine.of(phase * 4.0)
            }

            AudioEngine.Waveform.MARIMBA -> {
                val bodyDecay = exp(-3.0 * elapsedSeconds)
                val overtoneDecay = exp(-9.0 * elapsedSeconds)
                0.82 * UnitSine.of(phase) * bodyDecay +
                    0.18 * UnitSine.of(phase * 3.0) * overtoneDecay
            }

            AudioEngine.Waveform.VIBRAPHONE -> {
                val ring = exp(-0.75 * elapsedSeconds)
                val tremolo = 0.88 + 0.12 * UnitSine.of(5.5 * elapsedSeconds)
                val modulationIndex = 1.35 * exp(-1.6 * elapsedSeconds)
                val modulator = UnitSine.of(modPhase) * modulationIndex
                val output = UnitSine.of(phase + modulator * INVERSE_TWO_PI)
                modPhase = wrapUnitPhase(modPhase + vibraphoneModStep)
                output * ring * tremolo
            }
        }

        phase = wrapUnitPhase(phase + phaseStep)
        return wave * instrumentGain
    }

    private fun wrapUnitPhase(value: Double): Double = when {
        value >= 1.0 -> value - value.toInt()
        value < 0.0 -> value - kotlin.math.floor(value)
        else -> value
    }

    private companion object {
        const val INVERSE_TWO_PI = 1.0 / (2.0 * PI)
    }
}

/**
 * sin(2 * PI * cycles) from a table. Linear interpolation keeps the error below 3e-7,
 * far under one step of 16-bit output, at a fraction of the cost of [kotlin.math.sin].
 */
internal object UnitSine {
    private const val SIZE = 4096
    private val table = DoubleArray(SIZE + 1) { sin(2.0 * PI * it / SIZE) }

    fun of(cycles: Double): Double {
        val position = cycles * SIZE
        val whole = floor(position)
        val index = whole.toLong().toInt() and (SIZE - 1)
        val below = table[index]
        return below + (table[index + 1] - below) * (position - whole)
    }
}
