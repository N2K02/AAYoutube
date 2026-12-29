package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PositionClockTest {
    private val video = Snap(id = "one", playing = true, posMs = 60_000, durMs = 200_000)
    private fun after(ms: Long, reported: Snap, asked: Snap = reported) =
        PositionClock().apply { note(reported, 5_000) }.positionMs(asked, 5_000 + ms)

    @Test fun aHiddenPagesOldReportIsBroughtUpToDate() {
        assertEquals(60_000, after(0, video))
        assertEquals("a report every ten seconds", 69_500, after(9_500, video))
        assertEquals(79_000, after(9_500, video.copy(rate = 2f)))
    }

    @Test fun nothingIsAssumedWhereTheVideoStands() {
        for (s in listOf(video.copy(playing = false), video.copy(buffering = true), video.copy(ad = true), video.copy(live = true)))
            assertEquals(60_000, after(9_000, s))
        assertEquals("paused since the report", 60_000, after(9_000, video, video.copy(playing = false)))
    }

    @Test fun aSeekOrAnotherVideoCountsAtOnce() {
        assertEquals(120_000, after(9_000, video, video.copy(posMs = 120_000)))
        assertEquals(60_000, after(9_000, video, video.copy(id = "two")))
    }

    @Test fun itNeverRunsAwayOrPastTheEnd() {
        assertEquals(60_000 + PositionClock.LONGEST_MS, after(300_000, video))
        assertEquals(199_000, after(9_000, video.copy(posMs = 195_000)))
        assertEquals(199_500, after(9_000, video.copy(posMs = 199_500)))
    }
}
