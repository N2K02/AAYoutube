package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoverPolicyTest {
    private val heard = Snap(id = "dQw4w9WgXcQ", playing = true, posMs = 60_000, durMs = 298_000)

    @Test fun theOldPlayerGoesOnOnlyWhileAVideoIsHeardAndTheScreenChanges() {
        assertTrue(HandoverPolicy.overlaps("display", heard))
        // The same screen with a new window, or a black picture: there the old player is what is wrong.
        assertFalse(HandoverPolicy.overlaps("window", heard))
        assertFalse(HandoverPolicy.overlaps("window-black", heard))
        assertFalse(HandoverPolicy.overlaps("display", heard.copy(playing = false)))
        assertFalse(HandoverPolicy.overlaps("display", heard.copy(buffering = true)))
        assertFalse(HandoverPolicy.overlaps("display", heard.copy(userPaused = true)))
        assertFalse(HandoverPolicy.overlaps("display", heard.copy(ad = true)))
        assertFalse(HandoverPolicy.overlaps("display", heard.copy(live = true)))
        assertFalse("nearly over", HandoverPolicy.overlaps("display", heard.copy(posMs = 290_000)))
    }

    @Test fun theNewPlayerStartsWhereTheOldOneWillBe() {
        assertEquals(64_000, HandoverPolicy.startMs(heard, true))
        assertEquals(68_000, HandoverPolicy.startMs(heard.copy(rate = 2f), true))
        assertEquals(60_000, HandoverPolicy.startMs(heard, false))
    }

    @Test fun itEndsWhenTheNewOneIsHeard() {
        assertFalse(HandoverPolicy.arrived(heard.copy(playing = false)))
        assertFalse(HandoverPolicy.arrived(heard.copy(buffering = true)))
        assertTrue(HandoverPolicy.arrived(heard))
        assertTrue("two players never sound together for long", HandoverPolicy.MAX_MS <= 10_000)
    }
}
