package com.acquiring.android

import kotlin.math.abs

/** Natural spoken read-aloud pitch range (C3 through B4), matching the pre-baked voice bank. */
internal const val SINGING_MELODY_LOW_MIDI = 48
internal const val SINGING_MELODY_HIGH_MIDI = 71

/** Sweet spot (E3 through E4) around af_heart's natural alto/mezzo speaking pitch. */
internal const val SPOKEN_VOICE_SWEET_LOW = 52
internal const val SPOKEN_VOICE_SWEET_HIGH = 64
internal const val SPOKEN_VOICE_SWEET_CENTER = 58

/** Legacy alias kept for compatibility with callers referencing the preferred lower octave. */
internal const val SPOKEN_MELODY_PREFERRED_LOW = 48
internal const val SPOKEN_MELODY_PREFERRED_HIGH = 59
internal const val SPOKEN_MELODY_C5 = 71

/**
 * Picks a single integer octave shift (multiple of 12) that keeps every pitch
 * in [midis] strictly inside [range], preferring the shift whose midpoint sits
 * closest to [SPOKEN_VOICE_SWEET_CENTER]. Returns null if the span exceeds [range].
 */
internal fun chooseSectionSpokenOctaveShift(
    midis: List<Int>,
    range: IntRange = SPOKEN_ROOT_DEGREE_PITCHES
): Int? {
    if (midis.isEmpty()) return 0
    val minMidi = midis.min()
    val maxMidi = midis.max()
    if (maxMidi - minMidi > range.last - range.first) return null
    val minK = Math.floorDiv((range.first - minMidi) + 11, 12)
    val maxK = Math.floorDiv(range.last - maxMidi, 12)
    if (minK > maxK) return null
    val midpoint = (minMidi + maxMidi) / 2.0
    var bestShift = minK * 12
    var bestDist = Double.POSITIVE_INFINITY
    for (k in minK..maxK) {
        val shift = k * 12
        val dist = abs(midpoint + shift - SPOKEN_VOICE_SWEET_CENTER)
        if (dist < bestDist) {
            bestDist = dist
            bestShift = shift
        }
    }
    return bestShift
}

/**
 * Chooses a single whole-section octave shift for chord root cues so the progression
 * stays as faithful as possible inside [range] without per-chord teleporting.
 */
internal fun chooseChordSpokenOctaveShift(
    roots: List<Int>,
    range: IntRange = SPOKEN_ROOT_DEGREE_PITCHES
): Int {
    if (roots.isEmpty()) return 0
    chooseSectionSpokenOctaveShift(roots, range)?.let { return it }
    val median = roots.sorted()[roots.size / 2]
    val centerK = kotlin.math.round((SPOKEN_VOICE_SWEET_CENTER - median) / 12.0).toInt()
    var bestShift = centerK * 12
    var bestScore = Double.POSITIVE_INFINITY
    for (k in (centerK - 2)..(centerK + 2)) {
        val shift = k * 12
        var overflow = 0
        for (midi in roots) {
            val shifted = midi + shift
            if (shifted < range.first) overflow += range.first - shifted
            else if (shifted > range.last) overflow += shifted - range.last
        }
        val score = overflow * 10.0 + abs(median + shift - SPOKEN_VOICE_SWEET_CENTER)
        if (score < bestScore) {
            bestScore = score
            bestShift = shift
        }
    }
    return bestShift
}

/**
 * Maps a melody's sounding MIDI pitches into [range] for the read-aloud voice.
 *
 * - If the whole section fits inside [range] under a single octave shift, applies
 *   that exact shift (zero direction flips, zero interval distortion).
 * - Otherwise runs a 2-state Viterbi DP over in-range pitch-class candidates to
 *   preserve melodic direction and written intervals, placing any unavoidable
 *   octave resets at [phraseBreaks] (rests / gaps).
 */
internal fun spokenMelodyRegister(
    soundingMidis: List<Int?>,
    phraseBreaks: List<Boolean> = emptyList(),
    range: IntRange = SPOKEN_ROOT_DEGREE_PITCHES
): List<Int?> {
    val spoken = arrayOfNulls<Int>(soundingMidis.size)
    val validIndices = ArrayList<Int>(soundingMidis.size)
    val validMidis = ArrayList<Int>(soundingMidis.size)
    val afterBreak = ArrayList<Boolean>(soundingMidis.size)
    var sawGap = false
    soundingMidis.forEachIndexed { index, midi ->
        if (midi == null || midi <= 0) {
            sawGap = true
        } else {
            validIndices += index
            validMidis += midi
            afterBreak += sawGap || phraseBreaks.getOrElse(index) { false }
            sawGap = false
        }
    }
    if (validMidis.isEmpty()) return spoken.toList()

    chooseSectionSpokenOctaveShift(validMidis, range)?.let { shift ->
        for (i in validIndices.indices) {
            spoken[validIndices[i]] = validMidis[i] + shift
        }
        return spoken.toList()
    }

    val count = validMidis.size
    val candidates = Array(count) { i ->
        val pc = Math.floorMod(validMidis[i], 12)
        val cands = (range.first..range.last).filter { Math.floorMod(it, 12) == pc }
        if (cands.isNotEmpty()) cands else listOf(foldSpokenVoiceMidi(validMidis[i], range))
    }

    fun unaryCost(cand: Int): Double {
        val outsideSweet = when {
            cand < SPOKEN_VOICE_SWEET_LOW -> SPOKEN_VOICE_SWEET_LOW - cand
            cand > SPOKEN_VOICE_SWEET_HIGH -> cand - SPOKEN_VOICE_SWEET_HIGH
            else -> 0
        }
        return outsideSweet * 0.15 + abs(cand - SPOKEN_VOICE_SWEET_CENTER) * 0.01
    }

    fun transitionCost(prevCand: Int, currCand: Int, prevWritten: Int, currWritten: Int, isBreak: Boolean): Double {
        val writtenDelta = currWritten - prevWritten
        val spokenDelta = currCand - prevCand
        val intervalError = abs(spokenDelta - writtenDelta)
        val directionFlip = (writtenDelta > 0 && spokenDelta <= 0) ||
            (writtenDelta < 0 && spokenDelta >= 0) ||
            (writtenDelta == 0 && spokenDelta != 0)
        val weight = if (isBreak) 0.25 else 1.0
        return weight * (intervalError * 4.0 + if (directionFlip) 100.0 else 0.0)
    }

    val dp = Array(count) { i -> DoubleArray(candidates[i].size) { Double.POSITIVE_INFINITY } }
    val parent = Array(count) { i -> IntArray(candidates[i].size) { -1 } }

    for (s in candidates[0].indices) {
        dp[0][s] = unaryCost(candidates[0][s])
    }
    for (i in 1 until count) {
        val prevWritten = validMidis[i - 1]
        val currWritten = validMidis[i]
        val isBreak = afterBreak[i]
        for (s in candidates[i].indices) {
            val currCand = candidates[i][s]
            val u = unaryCost(currCand)
            var bestCost = Double.POSITIVE_INFINITY
            var bestPrev = 0
            for (p in candidates[i - 1].indices) {
                val cost = dp[i - 1][p] + transitionCost(candidates[i - 1][p], currCand, prevWritten, currWritten, isBreak) + u
                if (cost < bestCost) {
                    bestCost = cost
                    bestPrev = p
                }
            }
            dp[i][s] = bestCost
            parent[i][s] = bestPrev
        }
    }

    var state = dp[count - 1].indices.minBy { dp[count - 1][it] }
    for (i in count - 1 downTo 0) {
        spoken[validIndices[i]] = candidates[i][state]
        if (i > 0) state = parent[i][state]
    }
    return spoken.toList()
}

internal fun melodyFunctionCardText(description: MelodyFunctionDescription): String =
    spokenMelodyFunction(description)?.replaceFirstChar { it.titlecase() } ?: "Rest"
