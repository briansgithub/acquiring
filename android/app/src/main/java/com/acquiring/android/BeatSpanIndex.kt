package com.acquiring.android

/**
 * Timeline spans (notes, chords) sorted by start beat, so each drawn frame can find the
 * ones that may overlap the visible beats by binary search instead of testing them all.
 */
internal class BeatSpanIndex<T>(
    spans: List<T>,
    private val startOf: (T) -> Double,
    durationOf: (T) -> Double
) {
    val items: List<T> = spans.sortedBy(startOf)
    private val starts = DoubleArray(items.size) { startOf(items[it]) }
    private val longest = items.maxOfOrNull(durationOf)?.coerceAtLeast(0.0) ?: 0.0

    /**
     * Indices into [items] of every span that can overlap [fromBeat, toBeat]. It may include
     * a few that end just before [fromBeat]; callers still test exact visibility.
     */
    fun indicesOverlapping(fromBeat: Double, toBeat: Double): IntRange {
        if (items.isEmpty() || toBeat < fromBeat) return IntRange.EMPTY
        val first = firstStartAtOrAfter(fromBeat - longest)
        val end = firstStartAtOrAfter(Math.nextUp(toBeat))
        return first until end
    }

    private fun firstStartAtOrAfter(beat: Double): Int {
        var low = 0
        var high = starts.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (starts[middle] < beat) low = middle + 1 else high = middle
        }
        return low
    }
}
