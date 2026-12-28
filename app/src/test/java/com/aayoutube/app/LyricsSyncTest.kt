package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsSyncTest {
    @Test fun advancesAtPlaybackSpeed() {
        assertEquals(4500L, LyricsSync.position(1000, true, false, 1.75f, 2000, 0))
    }

    @Test fun freezesWhenPausedOrBuffering() {
        assertEquals(1000L, LyricsSync.position(1000, false, false, 1f, 5000, 0))
        assertEquals(1000L, LyricsSync.position(1000, true, true, 1f, 5000, 0))
    }

    @Test fun offsetAdjustsAndClamps() {
        assertEquals(1250L, LyricsSync.position(1000, false, false, 1f, 0, 250))
        assertEquals(750L, LyricsSync.position(1000, false, false, 1f, 0, -250))
        assertEquals(0L, LyricsSync.position(100, false, false, 1f, 0, -500))
    }

    @Test fun playbackRateAndNegativeElapsed() {
        assertEquals(2000L, LyricsSync.position(1000, true, false, 2f, 500, 0))
        assertEquals(1000L, LyricsSync.position(1000, true, false, 1f, -100, 0))
    }

    @Test fun directVideoClockExtrapolatesFromMonotonicTimestamp() {
        val sample = LyricsClock("video", 11_000, true, false, 1.25f, 20_000)
        assertEquals(12_250L, sample.positionFor("video", 21_000, 0))
        assertEquals(12_000L, sample.positionFor("video", 21_000, -250))
        assertEquals(11_000L, sample.positionFor("video", 20_000, 0))
    }

    @Test fun directClockHandlesSeekPauseBufferingAndOldVideos() {
        val seeked = LyricsClock("video", 80_000, true, false, 1f, 30_000)
        assertEquals(80_250L, seeked.positionFor("video", 30_250, 0))
        assertNull(seeked.positionFor("previous", 30_250, 0))
        val paused = LyricsClock("video", 85_000, false, false, 1f, 30_000)
        assertEquals(85_000L, paused.positionFor("video", 31_000, 0))
        val buffering = LyricsClock("video", 85_000, true, true, 1f, 30_000)
        assertEquals(85_000L, buffering.positionFor("video", 31_000, 0))
        assertNull(paused.positionFor("video", 45_000, 0))
        assertNull(LyricsClock().positionFor("video", 30_000, 0))
        assertNull(seeked.positionFor("video", 35_000, 0))
    }

    @Test fun theClockWaitsForTheNextLineInsteadOfTicking() {
        val lines = listOf(LyricLine(1_000, "a"), LyricLine(5_000, "b"), LyricLine(5_400, "c"))
        assertEquals(1_000L, LyricsTiming.waitMs(lines, 2_000, true, 1f)) // far away: a slow check
        assertEquals(400L, LyricsTiming.waitMs(lines, 5_000, true, 1f))
        assertEquals(200L, LyricsTiming.waitMs(lines, 5_000, true, 2f))
        assertEquals(30L, LyricsTiming.waitMs(lines, 5_399, true, 1f)) // never a busy loop
        assertEquals(1_000L, LyricsTiming.waitMs(lines, 6_000, true, 1f))
        assertEquals(1_000L, LyricsTiming.waitMs(lines, 4_900, false, 1f))
        assertEquals(1_000L, LyricsTiming.waitMs(emptyList(), 0, true, 1f))
        // The line is reached at the end of the wait, whatever the speed.
        for (rate in listOf(0.25f, 0.75f, 1f, 1.25f, 1.75f, 2f)) for (from in 4_300L..4_999L step 37) {
            val wait = LyricsTiming.waitMs(lines, from, true, rate)
            if (wait < 1_000L) assertEquals(1, LyricsParser.current(lines, LyricsSync.position(from, true, false, rate, wait, 0)))
        }
    }

    @Test fun aSampleOutlivesThePagesRepeatInterval() {
        val sample = LyricsClock("video", 10_000, true, false, 1f, 20_000)
        assertEquals(12_500L, sample.positionFor("video", 22_500, 0))
        assertNull(sample.positionFor("video", 24_000, 0))
    }
}
