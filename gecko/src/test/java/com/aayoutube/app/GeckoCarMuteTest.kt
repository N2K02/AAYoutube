package com.aayoutube.app

import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals

class GeckoCarMuteTest {

    private lateinit var mute: GeckoCarMute

    @Before
    fun setUp() {
        mute = GeckoCarMute()
    }

    @Test
    fun `first pause press returns PAUSE`() {
        val now = 10_000L
        val result = mute.pressed(paused = false, now = now)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `mute then unmute press returns PLAY`() {
        val now = 10_000L
        mute.pressed(paused = false, now = now)
        // Second press must be after SAME_PRESS_MS (300ms) to avoid dedup,
        // but within LATE_STATE_MS (2000ms) to still be recognized as unmute
        val result = mute.pressed(paused = true, now = now + 400)
        assertEquals(GeckoCarMute.Press.PLAY, result)
    }

    @Test
    fun `played resets mute state`() {
        val now = 10_000L
        mute.pressed(paused = false, now = now)
        mute.played()
        // After played(), a press should be a fresh PAUSE
        val result = mute.pressed(paused = false, now = now + 1000)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `over resets all state`() {
        val now = 10_000L
        mute.pressed(paused = false, now = now)
        mute.over()
        val result = mute.pressed(paused = false, now = now + 5000)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `already paused without car initiated pause stays paused`() {
        val now = 10_000L
        val result = mute.pressed(paused = true, now = now + 500)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `playKey learns car sends play on unmute`() {
        mute.playKey()
        mute.pressed(paused = false, now = 10_000L)
        assertEquals(GeckoCarMute.Press.PAUSE, mute.pressed(paused = true, now = 10_400L))
    }
    @Test
    fun `duplicate press is ignored until threshold`() {
        mute.pressed(paused = false, now = 10_000L)
        assertEquals(GeckoCarMute.Press.SAME, mute.pressed(paused = true, now = 10_299L))
        assertEquals(GeckoCarMute.Press.PLAY, mute.pressed(paused = true, now = 10_300L))
    }

    @Test
    fun `waiting ends at timeout`() {
        mute.pressed(paused = false, now = 10_000L)
        assertEquals(true, mute.waits(10_000L + GeckoCarMute.WAIT_MS - 1))
        assertEquals(false, mute.waits(10_000L + GeckoCarMute.WAIT_MS))
    }
}
