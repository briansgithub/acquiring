package com.acquiring.android

import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class PlaybackEngineTest {

    @Test
    fun arpeggioOptions_areOrderedWithOffAndOneStraddlingTheTop() {
        assertEquals(
            listOf("1/4", "1/3", "1/2", "off", "1", "2", "3", "4"),
            PLAYBACK_ARPEGGIO_OPTIONS.map { it.label }
        )
        assertEquals("off", PLAYBACK_ARPEGGIO_OPTIONS[DEFAULT_PLAYBACK_ARPEGGIO_OPTION_INDEX].label)
    }

    @Test
    fun fractionalArpeggioRates_completeOneCycleAcrossMultipleBeats() {
        assertEquals(1, arpeggioToneIndex(4.0 / 3.0, 3, 0.25))
        assertEquals(2, arpeggioToneIndex(4.0 - 1e-9, 3, 0.25))
        assertEquals(0, arpeggioToneIndex(4.0, 3, 0.25))
        assertEquals(2, arpeggioToneIndex(3.0 - 1e-9, 3, 1.0 / 3.0))
        assertEquals(0, arpeggioToneIndex(3.0, 3, 1.0 / 3.0))
        assertEquals(2, arpeggioToneIndex(2.0 - 1e-9, 3, 0.5))
        assertEquals(0, arpeggioToneIndex(2.0, 3, 0.5))
    }

    @Test
    fun arpeggioToneIndex_usesEveryToneBeforeRestartingAtTheBeatBoundary() {
        val singleCycleTriad = (0 until 3).map { slot ->
            arpeggioToneIndex(slot / 3.0, noteCount = 3, cyclesPerBeat = 1.0)
        }
        val triadSlots = (0 until 6).map { slot ->
            arpeggioToneIndex(slot / 6.0, noteCount = 3, cyclesPerBeat = 2.0)
        }
        val fourCycleSeventhChord = (0 until 16).map { slot ->
            arpeggioToneIndex(slot / 16.0, noteCount = 4, cyclesPerBeat = 4.0)
        }

        assertEquals(listOf(0, 1, 2), singleCycleTriad)
        assertEquals(listOf(0, 1, 2, 0, 1, 2), triadSlots)
        assertEquals(List(4) { listOf(0, 1, 2, 3) }.flatten(), fourCycleSeventhChord)
        assertEquals(2, arpeggioToneIndex(1.0 - 1e-9, 3, 2.0))
        assertEquals(3, arpeggioToneIndex(1.0 - 1e-9, 4, 4.0))
        assertEquals(0, arpeggioToneIndex(1.0, 3, 2.0))
        assertEquals(0, arpeggioToneIndex(1.0, 4, 4.0))
        assertEquals(0, arpeggioToneIndex(0.75, 4, 0.0))
    }

    @Test
    fun renderer_appliesArpeggioChangeWithoutMovingOrSilencingTheCurrentBeat() {
        val chord = event(1, 1.0, 4.0, PlaybackAudioLayer.CHORD, 48, 52, 55)
        val renderer = PlaybackPcmRenderer(
            PlaybackTimeline(endBeat = 5.0, events = listOf(chord)),
            config(),
            sampleRate = 1_000
        )
        renderer.renderInto(ShortArray(125))
        val beatBeforeChange = renderer.currentBeat
        val arpeggiated = ShortArray(125)

        renderer.updateConfig(config().copy(arpeggiateCycles = 2.0))
        renderer.renderInto(arpeggiated)

        assertEquals(beatBeforeChange + 0.125, renderer.currentBeat, 1e-9)
        assertTrue(arpeggiated.any { it.toInt() != 0 })
    }

    private fun config(
        bpm: Double = 60.0,
        chordMode: PlaybackChordMode = PlaybackChordMode.FULL,
        transpose: Int = 0
    ) = PlaybackConfig(
        bpm = bpm,
        transpose = transpose,
        waveform = AudioEngine.Waveform.SAWTOOTH,
        chordMode = chordMode,
        melodyGain = 1f,
        chordGain = 1f
    )

    @Test
    fun renderer_emitsDenseAndSimultaneousOnsetsAtTheirOutputFrame() {
        val timeline = PlaybackTimeline(
            endBeat = 2.0,
            events = listOf(
                event(1, 1.10, 1.20, PlaybackAudioLayer.MELODY, 60),
                event(2, 1.10, 1.50, PlaybackAudioLayer.CHORD, 48, 52, 55),
                event(3, 1.25, 1.30, PlaybackAudioLayer.MELODY, 62)
            )
        )
        val renderer = PlaybackPcmRenderer(timeline, config(), sampleRate = 1_000)

        val rendered = renderer.renderInto(ShortArray(400))

        assertEquals(listOf(1L, 2L, 3L), rendered.startedEvents.map { it.id })
        assertTrue(rendered.startedEvents[0].frameOffset in 99..101)
        assertEquals(rendered.startedEvents[0].frameOffset, rendered.startedEvents[1].frameOffset)
        assertTrue(rendered.startedEvents[2].frameOffset in 249..251)
    }

    @Test
    fun renderer_wrapsWithoutDroppingOrDuplicatingLoopHead() {
        val timeline = PlaybackTimeline(
            endBeat = 1.5,
            events = listOf(event(7, 1.0, 1.1, PlaybackAudioLayer.MELODY, 60))
        )
        val renderer = PlaybackPcmRenderer(timeline, config(), sampleRate = 1_000)

        val rendered = renderer.renderInto(ShortArray(1_100))

        assertEquals(listOf(0, 500, 1_000), rendered.startedEvents.map { it.frameOffset })
        assertEquals(1.1, renderer.currentBeat, 1e-9)
    }

    @Test
    fun renderer_playOnceStopsAtEndInsteadOfLooping() {
        val timeline=PlaybackTimeline(endBeat=1.5,
            events=listOf(event(7,1.0,1.1,PlaybackAudioLayer.MELODY,60)),completionKey="entry-1")
        val renderer=PlaybackPcmRenderer(timeline,config(),sampleRate=1_000)
        val rendered=renderer.renderInto(ShortArray(1_100))
        assertEquals(listOf(0),rendered.startedEvents.map { it.frameOffset })
        assertEquals(1.5,renderer.currentBeat,0.0)
        assertTrue(renderer.finished)
    }

    @Test
    fun renderer_songModeSplicesTheQueuedSectionInTheSameBlock() {
        val first = PlaybackTimeline(
            endBeat = 1.5,
            events = listOf(event(1, 1.0, 1.5, PlaybackAudioLayer.MELODY, 60)),
            completionKey = SECTION_PLAY_THROUGH_KEY
        )
        val second = PlaybackTimeline(
            endBeat = 2.0,
            events = listOf(event(2, 1.0, 2.0, PlaybackAudioLayer.MELODY, 67)),
            completionKey = SECTION_PLAY_THROUGH_KEY
        )
        val renderer = PlaybackPcmRenderer(first, config(), sampleRate = 1_000)
        renderer.continuation = ArrayDeque(
            listOf(QueuedSection(second, bpm = 60.0, performanceId = "song:b"))
        )
        val samples = ShortArray(1_000)

        renderer.renderInto(samples)

        assertFalse(renderer.finished)
        assertEquals(1.5, renderer.currentBeat, 1e-9)
        val splice = renderer.consumeSplices().single()
        assertEquals("song:b", splice.performanceId)
        assertEquals(500, splice.frame)
        assertTrue(samples.copyOfRange(700, 1_000).any { it.toInt() != 0 })
    }

    @Test
    fun renderer_completionKeySwapKeepsTheBeatAndRestoresWrapping() {
        val timeline = PlaybackTimeline(
            endBeat = 1.5,
            events = listOf(event(7, 1.0, 1.1, PlaybackAudioLayer.MELODY, 60))
        )
        val renderer = PlaybackPcmRenderer(timeline, config(), sampleRate = 1_000)
        renderer.renderInto(ShortArray(200))
        val beat = renderer.currentBeat
        assertEquals(1.2, beat, 1e-9)

        renderer.replaceTimeline(timeline.copy(completionKey = SECTION_PLAY_THROUGH_KEY))

        assertEquals(beat, renderer.currentBeat, 1e-9)
        renderer.renderInto(ShortArray(1_000))
        assertEquals(timeline.endBeat, renderer.currentBeat, 1e-9)
        assertTrue(renderer.finished)

        renderer.replaceTimeline(timeline)
        assertEquals(timeline.endBeat, renderer.currentBeat, 1e-9)
        assertFalse(renderer.finished)
        renderer.renderInto(ShortArray(100))
        assertEquals(1.1, renderer.currentBeat, 1e-9)
        assertFalse(renderer.finished)
    }

    @Test
    fun engine_signalsCompletionOnlyAfterWrittenAudioDrains() {
        val sink=FakeSink(blockAfterPlay=true)
        val engine=PlaybackEngine(config(),sampleRate=1_000) { sink }
        try {
            engine.load(PlaybackTimeline(endBeat=1.05,events=emptyList(),completionKey="queue-entry"),true)
            awaitPhase(engine,PlaybackPhase.PLAYING)
            assertFalse(engine.state.value.phase==PlaybackPhase.COMPLETED)
            sink.advancePlaybackHeadToWritten()
            awaitPhase(engine,PlaybackPhase.COMPLETED)
            assertEquals("queue-entry",engine.state.value.completionKey)
            assertTrue(engine.isCurrentCompletion(engine.state.value))
            engine.pause()
            assertFalse(engine.isCurrentCompletion(engine.state.value))
        } finally { sink.unblockWrites();engine.release() }
    }

    @Test
    fun engine_updateCompletionKeepsThePausedBeatAndThenFinishes() {
        val sink = FakeSink(blockAfterPlay = true)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            val timeline = simpleTimeline()
            engine.load(timeline, continuePlaying = false)
            awaitPhase(engine, PlaybackPhase.STOPPED)
            engine.seek(2.5, resume = false)
            awaitCondition {
                engine.state.value.phase == PlaybackPhase.PAUSED &&
                    engine.state.value.beat == 2.5
            }
            assertFalse(
                engine.updateCompletion(
                    timeline.copy(events = listOf(event(9, 1.0, 2.0, PlaybackAudioLayer.MELODY, 64)))
                )
            )
            assertTrue(engine.updateCompletion(timeline.copy(completionKey = "section-play-through")))
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(200)
            while (System.nanoTime() < deadline) {
                assertEquals(2.5, engine.state.value.beat, 0.0)
                assertEquals(PlaybackPhase.PAUSED, engine.state.value.phase)
                Thread.sleep(10)
            }

            val ending = PlaybackTimeline(endBeat = 1.05, events = emptyList())
            engine.load(ending, continuePlaying = false)
            awaitPhase(engine, PlaybackPhase.STOPPED)
            assertTrue(engine.updateCompletion(ending.copy(completionKey = "section-play-through")))
            engine.play()
            awaitPhase(engine, PlaybackPhase.PLAYING)
            sink.advancePlaybackHeadToWritten()
            awaitPhase(engine, PlaybackPhase.COMPLETED)
            assertEquals("section-play-through", engine.state.value.completionKey)
            assertTrue(engine.isCurrentCompletion(engine.state.value))
            assertEquals(1.05, engine.state.value.beat, 1e-6)
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    @Test
    fun renderer_seekToEndRemainsAtEndUntilRenderingResumes() {
        val timeline = PlaybackTimeline(
            endBeat = 4.0,
            events = listOf(event(1, 1.0, 3.0, PlaybackAudioLayer.MELODY, 60))
        )
        val renderer = PlaybackPcmRenderer(timeline, config(), sampleRate = 1_000)

        renderer.seek(timeline.endBeat)

        assertEquals(timeline.endBeat, renderer.currentBeat, 0.0)
    }

    @Test
    fun renderer_appliesTempoChangeWithoutMovingTheCurrentBeat() {
        val timeline = PlaybackTimeline(
            endBeat = 5.0,
            events = listOf(event(1, 1.0, 4.0, PlaybackAudioLayer.MELODY, 60))
        )
        val renderer = PlaybackPcmRenderer(timeline, config(bpm = 60.0), sampleRate = 1_000)

        renderer.renderInto(ShortArray(500))
        assertEquals(1.5, renderer.currentBeat, 1e-9)
        renderer.updateConfig(config(bpm = 120.0))
        renderer.renderInto(ShortArray(250))

        assertEquals(2.0, renderer.currentBeat, 1e-9)
    }

    @Test
    fun renderer_crossfadesPitchAndChordModeWithoutAZeroLengthGap() {
        val chord = PlaybackTimelineEvent(
            id = 1,
            startBeat = 1.0,
            endBeat = 4.0,
            layer = PlaybackAudioLayer.CHORD,
            fullMidiNotes = intArrayOf(60, 64, 67),
            rootMidiNote = 48
        )
        val renderer = PlaybackPcmRenderer(
            PlaybackTimeline(endBeat = 5.0, events = listOf(chord)),
            config(),
            sampleRate = 1_000
        )
        renderer.renderInto(ShortArray(100))
        val beatBeforeChange = renderer.currentBeat
        renderer.updateConfig(config(chordMode = PlaybackChordMode.ROOT_ONLY, transpose = 12))
        val transition = ShortArray(100)

        renderer.renderInto(transition)

        assertEquals(beatBeforeChange + 0.1, renderer.currentBeat, 1e-9)
        assertTrue(transition.any { it.toInt() != 0 })
    }

    @Test
    fun renderer_handlesMultiMinuteEventsWithBoundedBlocks() {
        val timeline = PlaybackTimeline(
            endBeat = 302.0,
            events = listOf(event(1, 1.0, 301.0, PlaybackAudioLayer.CHORD, 48, 52, 55))
        )
        val renderer = PlaybackPcmRenderer(timeline, config(), sampleRate = 1_000)
        val block = ShortArray(256)

        repeat(40) { renderer.renderInto(block) }

        assertEquals(11.24, renderer.currentBeat, 1e-8)
        assertTrue(block.any { it.toInt() != 0 })
    }

    @Test
    fun renderer_realtimePathMatchesTheDiagnosticRenderPath() {
        val timeline = PlaybackTimeline(
            endBeat = 3.0,
            events = listOf(
                event(1, 1.0, 2.0, PlaybackAudioLayer.MELODY, 60),
                event(2, 1.0, 2.5, PlaybackAudioLayer.CHORD, 48, 52, 55)
            )
        )
        val diagnosticRenderer = PlaybackPcmRenderer(timeline, config(), sampleRate = 1_000)
        val realtimeRenderer = PlaybackPcmRenderer(timeline, config(), sampleRate = 1_000)
        val diagnosticBuffer = ShortArray(512)
        val realtimeBuffer = ShortArray(512)

        diagnosticRenderer.renderInto(diagnosticBuffer)
        realtimeRenderer.renderAudioInto(realtimeBuffer)

        assertArrayEquals(diagnosticBuffer, realtimeBuffer)
        assertEquals(diagnosticRenderer.currentBeat, realtimeRenderer.currentBeat, 0.0)
    }

    @Test
    fun engine_reportsPlayedFramesInsteadOfThePrimedRenderPosition() {
        val sink = FakeSink(blockAfterPlay = true)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = false)
            engine.play()
            awaitPhase(engine, PlaybackPhase.PLAYING)

            assertEquals(1.0, engine.state.value.beat, 1e-9)
            assertTrue(sink.writtenFrames.get() >= 256L)
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    @Test
    fun engine_completesPartialWritesAndStopsWritingAfterPause() {
        val sink = FakeSink(maxWriteFrames = 37, writeDelayMs = 1)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            awaitPhase(engine, PlaybackPhase.PLAYING)
            assertTrue(sink.writeCalls.get() > 1)

            engine.pause()
            awaitPhase(engine, PlaybackPhase.PAUSED)
            val stoppedAt = sink.writtenFrames.get()
            Thread.sleep(30)

            assertEquals(stoppedAt, sink.writtenFrames.get())
        } finally {
            engine.release()
        }
    }

    @Test
    fun engine_primesNoMoreThanTheGrownBufferTheTrackGranted() {
        // The track never grants more than the starting 80 ms, so a buffer grown after an
        // underrun must stay at what was granted or the next prime overfills a stopped track.
        val sink = FakeSink(
            writeDelayMs = 20,
            grantedBufferFrames = 80,
            stoppedCapacityFrames = 80,
            underrunEveryWrite = true
        )
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            awaitPhase(engine, PlaybackPhase.PLAYING)
            awaitCondition { sink.bufferRequests.any { it > 80 } }

            engine.pause()
            awaitPhase(engine, PlaybackPhase.PAUSED)
            engine.play()
            awaitPhase(engine, PlaybackPhase.PLAYING)

            assertEquals(null, engine.state.value.error)
        } finally {
            engine.release()
        }
    }

    @Test
    fun engine_startsATrackThatFillsBeforePrimingFinishes() {
        // A blocking write to a stopped, full AudioTrack returns 0 rather than waiting.
        // That was shown as "Playback audio write failed (0)".
        val sink = FakeSink(stoppedCapacityFrames = 50)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            awaitPhase(engine, PlaybackPhase.PLAYING)

            assertEquals(null, engine.state.value.error)
            assertTrue(sink.playCalls.get() >= 1)
        } finally {
            engine.release()
        }
    }

    @Test
    fun engine_stillReportsATrackThatNeverAcceptsAudio() {
        val sink = FakeSink(stoppedCapacityFrames = 0, maxWriteFrames = 0)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            awaitPhase(engine, PlaybackPhase.ERROR)

            assertEquals("Playback audio write failed (0)", engine.state.value.error)
        } finally {
            engine.release()
        }
    }

    @Test
    fun engine_pacesPlayheadOnlyUpdatesToWhatIsDrawn() {
        // Each 256-frame block takes ~5 ms here, so unpaced the engine would publish
        // ~100 playhead samples in each half-second window.
        val sink = FakeSink(writeDelayMs = 5)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        val updates = AtomicInteger(0)
        val collectors = CoroutineScope(Dispatchers.Unconfined)
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            awaitPhase(engine, PlaybackPhase.PLAYING)
            collectors.launch { engine.state.collect { updates.incrementAndGet() } }

            val visibleWritesBefore = sink.writeCalls.get()
            Thread.sleep(500)
            val visibleWrites = sink.writeCalls.get() - visibleWritesBefore
            val visibleUpdates = updates.getAndSet(0)

            engine.setPlayheadVisible(false)
            Thread.sleep(500)
            val hiddenUpdates = updates.getAndSet(0)

            assertTrue("visible $visibleUpdates of $visibleWrites blocks", visibleUpdates < visibleWrites / 2)
            assertTrue("hidden $hiddenUpdates", hiddenUpdates <= 4)
            assertTrue("visible $visibleUpdates vs hidden $hiddenUpdates", visibleUpdates > hiddenUpdates * 3)

            // A phase change is never held back by the pacing.
            engine.pause()
            awaitPhase(engine, PlaybackPhase.PAUSED)
        } finally {
            collectors.cancel()
            engine.release()
        }
    }

    @Test
    fun engine_pauseDuringPrimingNeverStartsTheSink() {
        val sink = FakeSink(blockFirstWrite = true)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            assertTrue(sink.firstWriteEntered.await(3, TimeUnit.SECONDS))
            engine.pause()
            sink.unblockWrites()
            awaitPhase(engine, PlaybackPhase.PAUSED)

            assertEquals(0, sink.playCalls.get())
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    @Test
    fun engine_lifecyclePauseCancelsQueuedResumeAndRetainsTheScrubBeat() {
        val sink = FakeSink(blockFirstWrite = true)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            assertTrue(sink.firstWriteEntered.await(3, TimeUnit.SECONDS))

            engine.seek(2.25, resume = true)
            engine.pauseForLifecycle()
            sink.unblockWrites()

            awaitCondition {
                engine.state.value.phase == PlaybackPhase.PAUSED &&
                    engine.state.value.beat == 2.25
            }
            assertFalse(engine.isPlaybackRequested)
            assertEquals(0, sink.playCalls.get())
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    @Test
    fun engine_scrubResumeIntentReflectsCommandsImmediately() {
        val sink = FakeSink(blockAfterPlay = true)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = false)

            assertFalse(engine.pauseForScrub())
            engine.seek(2.0, resume = false)
            engine.play()
            assertTrue(engine.pauseForScrub())
            assertFalse(engine.pauseForScrub())
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    @Test
    fun engine_reloadCarriesTheRequestedTransportEvenWhileThePhaseTrails() {
        val sink = FakeSink(blockAfterPlay = true)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = false)
            assertFalse(engine.isPlaybackRequested)

            // A section swap immediately after the tap: the worker is still inside a
            // blocking write, so only the requested state names what the user asked for.
            engine.play()
            assertTrue(engine.isPlaybackRequested)
            engine.load(simpleTimeline(), continuePlaying = engine.isPlaybackRequested)
            assertTrue(engine.isPlaybackRequested)

            engine.pause()
            assertFalse(engine.isPlaybackRequested)
            engine.load(simpleTimeline(), continuePlaying = engine.isPlaybackRequested)
            assertFalse(engine.isPlaybackRequested)
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    @Test
    fun engine_pausedScrubToEndPublishesAndKeepsTheEndBeat() {
        val sink = FakeSink()
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        try {
            engine.load(simpleTimeline(), continuePlaying = false)
            awaitPhase(engine, PlaybackPhase.STOPPED)
            engine.seek(4.0, resume = false)

            assertEquals(4.0, engine.state.value.beat, 0.0)
            awaitCondition {
                engine.state.value.phase == PlaybackPhase.PAUSED &&
                    engine.state.value.beat == 4.0
            }
        } finally {
            engine.release()
        }
    }

    @Test
    fun engine_recreatesOneDeadSinkWithoutEnteringError() {
        val created = AtomicInteger(0)
        val first = FakeSink(failWithDeadObject = true)
        val second = FakeSink(writeDelayMs = 1)
        val engine = PlaybackEngine(config(), sampleRate = 1_000) {
            if (created.getAndIncrement() == 0) first else second
        }
        try {
            engine.load(simpleTimeline(), continuePlaying = true)
            awaitCondition { created.get() >= 2 }
            awaitPhase(engine, PlaybackPhase.PLAYING)

            assertFalse(engine.state.value.phase == PlaybackPhase.ERROR)
        } finally {
            engine.release()
        }
    }

    private fun simpleTimeline() = PlaybackTimeline(
        endBeat = 4.0,
        events = listOf(event(1, 1.0, 3.0, PlaybackAudioLayer.MELODY, 60))
    )

    private fun event(
        id: Long,
        start: Double,
        end: Double,
        layer: PlaybackAudioLayer,
        vararg notes: Int
    ) = PlaybackTimelineEvent(
        id = id,
        startBeat = start,
        endBeat = end,
        layer = layer,
        fullMidiNotes = notes
    )

    // 1 kHz at 60 BPM: one beat is 1000 frames. Section A runs 200 frames; the
    // 256-frame prime renders A's end and the splice into B before anything is heard.
    private val sectionA = PlaybackTimeline(
        endBeat = 1.2,
        events = listOf(event(31, 1.0, 1.2, PlaybackAudioLayer.MELODY, 60)),
        completionKey = SECTION_PLAY_THROUGH_KEY
    )
    private val sectionB = PlaybackTimeline(
        endBeat = 1.1,
        events = listOf(event(32, 1.0, 1.1, PlaybackAudioLayer.MELODY, 67)),
        completionKey = SECTION_PLAY_THROUGH_KEY
    )

    private fun startSongModeHandoff(sink: FakeSink): PlaybackEngine {
        val engine = PlaybackEngine(config(), sampleRate = 1_000) { sink }
        sink.holdPlaybackHeadAt(0)
        engine.load(sectionA, continuePlaying = false, performanceId = "song:a")
        engine.setSectionContinuation(
            "song:a",
            listOf(QueuedSection(sectionB, bpm = 60.0, performanceId = "song:b"))
        )
        engine.play()
        awaitPhase(engine, PlaybackPhase.PLAYING)
        return engine
    }

    @Test
    fun engine_publishesTheSectionBeingHeardNotTheOneRenderedAhead() {
        val sink = FakeSink(blockAfterPlay = true)
        val engine = startSongModeHandoff(sink)
        try {
            // B is already written into the buffer, but the head is still at A's start.
            assertEquals("song:a", engine.state.value.performanceId)
            assertEquals(1.0, engine.state.value.beat, 1e-9)

            sink.holdPlaybackHeadAt(220)
            sink.unblockWrites()
            awaitCondition { engine.state.value.performanceId == "song:b" }
            assertEquals(1.02, engine.state.value.beat, 1e-6)
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    @Test
    fun engine_pauseBeforeAWrittenSpliceIsHeardDoesNotPinTheNextSectionAtItsEnd() {
        val sink = FakeSink(blockAfterPlay = true)
        val engine = startSongModeHandoff(sink)
        try {
            // A is heard at beat 1.15, past B's 1.1 end; the splice at frame 200 is queued.
            sink.holdPlaybackHeadAt(150)
            engine.pause()
            sink.unblockWrites()
            awaitPhase(engine, PlaybackPhase.PAUSED)

            val paused = engine.state.value
            assertEquals("song:b", paused.performanceId)
            assertEquals(sectionB.startBeat, paused.beat, 1e-9)
        } finally {
            sink.unblockWrites()
            engine.release()
        }
    }

    private fun awaitPhase(engine: PlaybackEngine, phase: PlaybackPhase) {
        awaitCondition { engine.state.value.phase == phase }
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue("Timed out waiting for asynchronous audio state", condition())
    }

    private class FakeSink(
        private val maxWriteFrames: Int = Int.MAX_VALUE,
        private val writeDelayMs: Long = 0,
        private val blockAfterPlay: Boolean = false,
        private val blockFirstWrite: Boolean = false,
        failWithDeadObject: Boolean = false,
        /** Largest buffer the track grants, whatever size is asked for. */
        private val grantedBufferFrames: Int = Int.MAX_VALUE,
        /** Frames a stopped track queues before a blocking write returns 0, as AudioTrack does. */
        private val stoppedCapacityFrames: Long = Long.MAX_VALUE,
        /** Reports a new underrun on every write while playing, so the engine grows its buffer. */
        private val underrunEveryWrite: Boolean = false
    ) : PlaybackAudioSink {
        val writtenFrames = AtomicLong(0)
        val writeCalls = AtomicInteger(0)
        val playCalls = AtomicInteger(0)
        val firstWriteEntered = CountDownLatch(1)
        private val deadObjectPending = AtomicBoolean(failWithDeadObject)
        private val writeGate = CountDownLatch(if (blockAfterPlay || blockFirstWrite) 1 else 0)
        @Volatile private var playing = false
        @Volatile private var released = false
        private val playedFrames = AtomicLong(0)
        private val queuedWhileStopped = AtomicLong(0)
        private val underruns = AtomicInteger(0)
        val bufferRequests: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf())

        override val playbackHeadFrames: Long get() = playedFrames.get()
        override val underrunCount: Int get() = underruns.get()
        override fun setBufferSizeInFrames(frames: Int): Int {
            bufferRequests += frames
            return minOf(frames, grantedBufferFrames)
        }

        override fun write(samples: ShortArray, offset: Int, size: Int): Int {
            writeCalls.incrementAndGet()
            firstWriteEntered.countDown()
            if (deadObjectPending.compareAndSet(true, false)) return AudioTrack.ERROR_DEAD_OBJECT
            if ((blockAfterPlay && playing) || (blockFirstWrite && writeCalls.get() == 1)) {
                writeGate.await()
            }
            if (released) return AudioTrack.ERROR_DEAD_OBJECT
            if (writeDelayMs > 0) Thread.sleep(writeDelayMs)
            var written = minOf(size, maxWriteFrames)
            if (!playing) {
                val room = (stoppedCapacityFrames - queuedWhileStopped.get()).coerceAtLeast(0L)
                written = minOf(written.toLong(), room).toInt()
                queuedWhileStopped.addAndGet(written.toLong())
            } else if (underrunEveryWrite) {
                underruns.incrementAndGet()
            }
            writtenFrames.addAndGet(written.toLong())
            if (playing && !headHeld) playedFrames.addAndGet(written.toLong())
            return written
        }

        override fun play() {
            playCalls.incrementAndGet()
            playing = true
            queuedWhileStopped.set(0)
        }

        override fun pause() {
            playing = false
        }

        override fun flush() {
            playedFrames.set(0)
            queuedWhileStopped.set(0)
        }

        override fun release() {
            released = true
            unblockWrites()
        }

        /** Pins the playback head, as a deep output buffer does while blocks queue ahead of it. */
        @Volatile var headHeld = false

        fun holdPlaybackHeadAt(frames: Long) {
            headHeld = true
            playedFrames.set(frames)
        }

        fun unblockWrites() = writeGate.countDown()
        fun advancePlaybackHeadToWritten() { playedFrames.set(writtenFrames.get()) }
    }
}
