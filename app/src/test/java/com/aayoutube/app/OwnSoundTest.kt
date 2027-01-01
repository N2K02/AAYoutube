package com.aayoutube.app

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class OwnSoundTest {
    private val ours = setOf("11", "12")
    private fun played(until: Long = 30_000L) = OwnSound().apply { for (t in 1_000L..until step 1_400L) playing(ours, t); playing(ours, until) }

    @Test fun `our own output after a stop is no other app`() {
        val s = played()
        assertTrue("1.9 s after the change from Video to Music", s.onlyOurs(ours, 31_900))
        assertTrue("8 s after the end of a video", s.onlyOurs(setOf("11"), 38_000))
        assertFalse("it is silent by then", s.onlyOurs(ours, 30_000 + OwnSound.TAIL_MS + 1))
    }

    @Test fun `another app is one`() {
        val s = played()
        assertFalse(s.onlyOurs(ours + "40", 31_000))
        assertFalse("ours has gone already", s.onlyOurs(setOf("40"), 31_000))
        assertFalse(s.onlyOurs(emptySet(), 31_000))
        assertFalse("nothing of ours has played", OwnSound().onlyOurs(setOf("40"), 31_000))
    }

    @Test fun `another app that starts just before our player stops is not taken for ours`() {
        val s = played()
        s.playing(ours + "40", 30_500)
        s.playing(ours + "40", 31_500)
        assertFalse(s.onlyOurs(ours + "40", 32_000))
    }

    @Test fun `a page behind others reports seldom`() {
        val s = OwnSound().apply { playing(ours, 1_000); playing(ours, 61_000); stopped(95_000) }
        assertTrue(s.onlyOurs(ours, 103_000))
        assertFalse(s.onlyOurs(ours + "40", 103_000))
        assertFalse("nothing was ever looked at", OwnSound().apply { stopped(5_000) }.onlyOurs(ours, 5_500))
    }

    @Test fun `an output that went and one of an earlier time do not count`() {
        val s = played()
        s.playing(setOf("11"), 31_000)
        assertFalse(s.onlyOurs(ours, 31_500))
        s.playing(setOf("50"), 90_000)
        assertFalse(s.onlyOurs(setOf("11"), 90_500))
    }

    /** An app that takes the sound and loads for some seconds is not heard yet: only a stop of our own is no other app's. */
    @Test fun `only a stop of our own is looked at`() {
        val host = listOf(File("app/src/main/java/com/aayoutube/app/WebHost.kt"), File("../app/src/main/java/com/aayoutube/app/WebHost.kt"))
            .first { it.isFile }.readText()
        assertTrue(host.contains("ownStop && ownSound.onlyOurs(output, now)"))
        assertTrue(host.contains("music && ownSound.possibleTail(output, now)"))
        assertTrue("a change between Video and Music", host.contains("ownStop: Boolean = modeHandoffStartedAt != 0L"))
        assertTrue("the end of a video", host.contains("{ shown || carShown || inPip.value }, { otherMediaActive(true) }"))
    }

    @Test fun `only continuously observed single numbered output can be a possible tail`() {
        val one = setOf("11")
        val s = OwnSound()
        s.playing(one, 1_000)
        s.playing(one, 2_500)
        s.playing(one, 4_000)
        s.stopped(4_100)
        assertTrue(s.possibleTail(one, 6_000))
        assertTrue(s.quietGrace(6_000))
        assertFalse(s.quietGrace(7_600))
        assertTrue(s.possibleTail(one, 12_000)) // defer, never proof of focus
        assertFalse(s.possibleTail(one + "40", 6_000))
        assertFalse(s.possibleTail(setOf("40"), 6_000))
        assertFalse(s.possibleTail(setOf("?"), 6_000))
        s.stopped(9_000) // repeated paused report must not extend tail
        assertFalse(s.possibleTail(one, 17_101))
        s.clear()
        assertFalse(s.possibleTail(one, 6_000))
    }

    @Test fun `ambiguous or stale observations never authorize tail treatment`() {
        for (outputs in listOf(setOf("?"), setOf("11", "12"), setOf("11", "?"), emptySet())) {
            val s = OwnSound()
            s.playing(outputs, 1_000); s.playing(outputs, 4_000); s.stopped(4_100)
            assertFalse(s.possibleTail(outputs, 6_000))
        }
        val s = OwnSound()
        s.playing(setOf("11"), 1_000); s.playing(setOf("11"), 4_000)
        s.stopped(25_000)
        assertFalse(s.possibleTail(setOf("11"), 27_000))
        assertFalse(s.quietGrace(27_000))
        val another = OwnSound()
        another.playing(setOf("11"), 1_000); another.playing(setOf("11"), 4_000)
        another.playing(setOf("11","40"),4_500); another.stopped(4_600)
        assertFalse(another.possibleTail(setOf("11"),6_000))
        val unknown = OwnSound()
        unknown.playing(setOf("?"), 1_000); unknown.playing(setOf("?"), 4_000)
        assertFalse(unknown.onlyOurs(setOf("?"), 5_000))
    }
    @Test fun `Android's number is read from its description`() {
        assertEquals("4567", OwnSound.key("AudioPlaybackConfiguration piid:4567 deviceIds:[3] type:android.media.AudioTrack u/pid:-1/-1 state:started"))
        assertNull(OwnSound.key("something else"))
    }
}
