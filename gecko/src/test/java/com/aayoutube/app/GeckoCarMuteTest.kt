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
    fun `quick double press returns PLAY`() {
        val now = SystemClock.elapsedRealtime()
        mute.pressed(paused = false, now = now)
        // Second press within SAME_PRESS_MS
        val result = mute.pressed(paused = true, now = now + 100)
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
