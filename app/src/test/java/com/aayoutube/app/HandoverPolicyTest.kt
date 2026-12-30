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

    @Test fun theOldPlayerGoesOnForASecondNewPageButNotForEver() {
        assertEquals(HandoverPolicy.MAX_MS, HandoverPolicy.leftMs(2_000))
        assertEquals(5_000, HandoverPolicy.leftMs(25_000))
        assertEquals(0, HandoverPolicy.leftMs(30_000))
        assertEquals(0, HandoverPolicy.leftMs(60_000))
    }

    @Test fun aPageThatCameTooLateGoesOnWhereTheOldOneStopped() {
        assertEquals(70_000L, HandoverPolicy.catchUpMs(heard.copy(posMs = 64_000), heard.id, 70_000))
        assertEquals("near enough", null, HandoverPolicy.catchUpMs(heard.copy(posMs = 69_500), heard.id, 70_000))
        assertEquals("never back", null, HandoverPolicy.catchUpMs(heard.copy(posMs = 90_000), heard.id, 70_000))
        assertEquals("another video", null, HandoverPolicy.catchUpMs(heard.copy(posMs = 0), "other", 70_000))
        assertEquals("met the old one", null, HandoverPolicy.catchUpMs(heard, heard.id, 0))
    }

    @Test fun itEndsWhenTheNewOneIsHeard() {
        assertFalse(HandoverPolicy.arrived(heard.copy(playing = false)))
        assertFalse(HandoverPolicy.arrived(heard.copy(buffering = true)))
        assertFalse("an ad is not the video", HandoverPolicy.arrived(heard.copy(ad = true)))
        assertTrue(HandoverPolicy.arrived(heard))
        assertTrue("the car's network needed more than 10 s", HandoverPolicy.MAX_MS >= 15_000)
        assertTrue("the new page stays silent for as long, see quietMs in aay.js", HandoverPolicy.MAX_MS + 1_000 <= 20_000)
    }
}
