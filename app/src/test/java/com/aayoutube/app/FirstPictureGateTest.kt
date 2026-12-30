package com.aayoutube.app

import com.aayoutube.app.FirstPictureGate.Step.*
import org.junit.Assert.*
import org.junit.Test

class FirstPictureGateTest {
    private fun gate() = FirstPictureGate(oldWidth = 1344, startedAtMs = 1_000)

    @Test fun nothingIsDrawnBeforeThePageHasTheNewSize() {
        val gate = gate()
        assertEquals(WAIT, gate.beforeDraw(1344, 1_000)) // the window hasn't changed yet
        assertEquals(ASK_PAGE, gate.beforeDraw(720, 1_016))
        assertEquals(WAIT, gate.beforeDraw(720, 1_032)) // asked once, not at every frame
        assertTrue(gate.pageSays(240.0, 240.0))
        assertEquals(WAIT, gate.beforeDraw(720, 1_048)) // it knows its size, the picture is still on its way
        gate.pageIsReady()
        assertEquals(DRAW, gate.beforeDraw(720, 1_064))
    }

    @Test fun aPageThatStillHasTheOldSizeIsAskedAgain() {
        val gate = gate()
        assertEquals(ASK_PAGE, gate.beforeDraw(720, 1_016))
        assertFalse(gate.pageSays(448.0, 240.0))
        assertEquals(ASK_PAGE, gate.beforeDraw(720, 1_032))
        assertFalse(gate.pageSays(null, 240.0))
        assertEquals(ASK_PAGE, gate.beforeDraw(720, 1_048))
        assertTrue(gate.pageSays(240.5, 240.0))
    }

    @Test fun aPageThatHangsHoldsNothingUpForLong() {
        val gate = gate()
        assertEquals(ASK_PAGE, gate.beforeDraw(720, 1_016))
        assertEquals(WAIT, gate.beforeDraw(720, 1_399))
        assertEquals(DRAW, gate.beforeDraw(720, 1_400))
        assertEquals(DRAW, gate().beforeDraw(1344, 1_400)) // the size never changed
    }

    @Test fun aWindowThatHasItsNewSizeAlreadyIsNotHeldUp() {
        val gate = FirstPictureGate(oldWidth = null, startedAtMs = 1_000)
        assertEquals(ASK_PAGE, gate.beforeDraw(720, 1_001))
    }

    @Test fun theVideosLastPictureStandsInUntilThePageIsReady() {
        val gate = gate()
        gate.coverIsThere()
        assertEquals(WAIT, gate.beforeDraw(1344, 1_010)) // still the old window: Android shows the video itself
        assertEquals(ASK_PAGE, gate.beforeDraw(720, 1_026))
        assertEquals(SHOW_COVER, gate.beforeDraw(720, 1_042))
        assertEquals(SHOW_COVER, gate.beforeDraw(720, 1_900)) // a slow page
        gate.pageIsReady()
        assertEquals(DRAW, gate.beforeDraw(720, 1_916))
    }

    @Test fun theLastPictureIsNotKeptForAPageThatHangs() {
        val gate = gate()
        gate.coverIsThere()
        gate.beforeDraw(720, 1_016)
        assertEquals(DRAW, gate.beforeDraw(720, 2_200))
    }
}
