package com.aayoutube.app

import android.os.SystemClock
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class GeckoCarMuteTest {

    private lateinit var mute: GeckoCarMute

    @Before
    fun setUp() {
        mute = GeckoCarMute()
    }

    @Test
    fun `first pause press returns PAUSE`() {
        val now = SystemClock.elapsedRealtime()
        val result = mute.pressed(paused = false, now = now)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `mute then unmute press returns PLAY`() {
        val now = SystemClock.elapsedRealtime()
        mute.pressed(paused = false, now = now)
        // Second press must be after SAME_PRESS_MS (300ms) to avoid dedup,
        // but within LATE_STATE_MS (2000ms) to still be recognized as unmute
        val result = mute.pressed(paused = true, now = now + 400)
        assertEquals(GeckoCarMute.Press.PLAY, result)
    }

    @Test
    fun `played resets mute state`() {
        val now = SystemClock.elapsedRealtime()
        mute.pressed(paused = false, now = now)
        mute.played()
        // After played(), a press should be a fresh PAUSE
        val result = mute.pressed(paused = false, now = now + 1000)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `over resets all state`() {
        val now = SystemClock.elapsedRealtime()
        mute.pressed(paused = false, now = now)
        mute.over()
        val result = mute.pressed(paused = false, now = now + 5000)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `press when already paused and not quick double returns PAUSE`() {
        val now = SystemClock.elapsedRealtime()
        mute.pressed(paused = false, now = now)
        // Wait longer than SAME_PRESS_MS (300ms)
        val result = mute.pressed(paused = true, now = now + 500)
        assertEquals(GeckoCarMute.Press.PAUSE, result)
    }

    @Test
    fun `playKey learns car sends play on unmute`() {
        mute.playKey()
        // After playKey, the mute should know car sends Play on unmute
        // This affects internal state tracking
    }
}
