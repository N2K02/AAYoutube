package com.aayoutube.app

import org.junit.Before
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertEquals

class GeckoForegroundDemotePolicyTest {

    private lateinit var policy: GeckoForegroundDemotePolicy

    @Before
    fun setUp() {
        policy = GeckoForegroundDemotePolicy()
    }

    @Test
    fun `initial state is not foreground`() {
        assertFalse(policy.shouldBeForeground(playing = false, carAttached = false))
    }

    @Test
    fun `playing always means foreground`() {
        policy.onPlay()
        assertTrue(policy.shouldBeForeground(playing = true, carAttached = false))
    }

    @Test
    fun `car attached keeps foreground even when paused`() {
        policy.onPlay()
        policy.onPause(userInitiated = false)
        assertTrue(policy.shouldBeForeground(playing = false, carAttached = true))
    }

    @Test
    fun `pause starts grace period`() {
        policy.onPlay()
        policy.onPause(userInitiated = false)
        // During grace period, shouldBeForeground should return true (GRACE phase)
        assertTrue(policy.shouldBeForeground(playing = false, carAttached = false))
    }

    @Test
    fun `remaining grace ms is positive after pause`() {
        policy.onPlay()
        policy.onPause(userInitiated = false)
        val remaining = policy.remainingGraceMs()
        assertTrue(remaining > 0, "Grace period should be active after pause, got $remaining")
    }

    @Test
    fun `finish resets to initial state`() {
        policy.onPlay()
        policy.onFinish()
        assertFalse(policy.shouldBeForeground(playing = false, carAttached = false))
    }

    @Test
    fun `play after pause restarts playing state`() {
        policy.onPlay()
        policy.onPause(userInitiated = false)
        policy.onPlay()
        assertTrue(policy.shouldBeForeground(playing = true, carAttached = false))
        assertEquals(0L, policy.remainingGraceMs(), "No grace period during playback")
    }

    @Test
    fun `second pause in grace does not reset timer`() {
        policy.onPlay()
        policy.onPause(userInitiated = false)
        Thread.sleep(100)
        val remaining1 = policy.remainingGraceMs()
        // onPause while already in GRACE does not reset pausedAt
        policy.onPause(userInitiated = true)
        val remaining2 = policy.remainingGraceMs()
        assertTrue(remaining2 <= remaining1, "Grace timer should not reset on re-pause from GRACE phase")
        assertTrue(remaining2 > 0, "Grace timer should still be active")
    }
}
