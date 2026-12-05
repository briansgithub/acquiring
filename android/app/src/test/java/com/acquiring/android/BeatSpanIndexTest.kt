package com.acquiring.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeatSpanIndexTest {
    private data class Span(val beat: Double, val duration: Double)

    private fun index(vararg spans: Span) = BeatSpanIndex(spans.toList(), Span::beat, Span::duration)

    private fun visible(index: BeatSpanIndex<Span>, from: Double, to: Double): List<Span> =
        index.indicesOverlapping(from, to).map { index.items[it] }
            .filter { it.beat <= to && it.beat + it.duration >= from }

    @Test
    fun findsExactlyTheSpansAFullScanWouldDraw() {
        val spans = (0 until 200).map { Span(1.0 + it * 0.5 + (it % 3) * 0.1, 0.25 + (it % 5) * 0.5) }
        val index = BeatSpanIndex(spans.shuffled(java.util.Random(7)), Span::beat, Span::duration)
        for (from in listOf(0.0, 1.0, 13.3, 40.0, 99.9, 120.0)) {
            val to = from + 8.0
            val expected = spans.filter { it.beat <= to && it.beat + it.duration >= from }
            assertEquals("window $from", expected.toSet(), visible(index, from, to).toSet())
        }
    }

    @Test
    fun aLongSpanThatStartedOffScreenIsStillIncluded() {
        val index = index(Span(1.0, 16.0), Span(10.0, 1.0), Span(30.0, 1.0))
        assertEquals(listOf(Span(1.0, 16.0), Span(10.0, 1.0)), visible(index, 9.0, 12.0))
    }

    @Test
    fun searchesOnlyANarrowRangeOfALongSection() {
        val index = BeatSpanIndex((0 until 1000).map { Span(1.0 + it, 1.0) }, Span::beat, Span::duration)
        val range = index.indicesOverlapping(500.0, 508.0)
        assertTrue("range $range", range.count() <= 11)
    }

    @Test
    fun emptyAndInvertedWindowsFindNothing() {
        assertTrue(index().indicesOverlapping(1.0, 4.0).isEmpty())
        assertTrue(index(Span(2.0, 1.0)).indicesOverlapping(4.0, 1.0).isEmpty())
    }
}
