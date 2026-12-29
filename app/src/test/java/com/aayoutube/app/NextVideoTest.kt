package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextVideoTest {
    private val playing = Snap(id = "one", playing = true)
    private val ended = Snap(id = "one", ended = true, follow = "next")

    @Test fun onlyARealEndWithSomethingToFollowKeepsThePhoneAwake() {
        assertTrue(NextVideoPolicy.begins(playing, ended, true))
        assertTrue(NextVideoPolicy.begins(playing, ended.copy(follow = "wait"), true))
        assertFalse("Autoplay off, or the last one", NextVideoPolicy.begins(playing, ended.copy(follow = ""), true))
        assertFalse("reported again, or given up", NextVideoPolicy.begins(ended, ended, true))
        assertFalse("background play is off", NextVideoPolicy.begins(playing, ended, false))
        assertFalse(NextVideoPolicy.begins(playing, ended.copy(userPaused = true), true))
        assertFalse(NextVideoPolicy.begins(playing, playing.copy(follow = "next"), true))
    }

    @Test fun theWaitIsShortAndYouTubeComesFirst() {
        for (seen in listOf(true, false)) {
            assertTrue("YouTube takes 2 to 3 s", NextVideoPolicy.helpMs(seen) >= 8_000L)
            assertTrue(NextVideoPolicy.helpMs(seen) < NextVideoPolicy.limitMs("next"))
        }
        assertTrue(NextVideoPolicy.limitMs("next") <= 60_000L)
        assertTrue(NextVideoPolicy.limitMs("wait") < NextVideoPolicy.limitMs("next"))
    }

    @Test fun nothingSleepsWhileTheNextVideoIsOnItsWay() {
        val between = ended.copy(advancing = true)
        assertTrue(ForegroundDemotePolicy.wantsWakeLock(between, false))
        assertTrue("the page changes and has no video yet", ForegroundDemotePolicy.wantsWakeLock(Snap(advancing = true), false))
        assertFalse("another app plays", ForegroundDemotePolicy.wantsWakeLock(between.copy(held = true), false))
        assertNull(ForegroundDemotePolicy.delayMs(between, false, 0L, 1L))
        val paused = between.copy(userPaused = true)
        assertFalse("Pause in between", ForegroundDemotePolicy.wantsWakeLock(paused, false))
        assertEquals(ForegroundDemotePolicy.USER_STOP_GRACE_MS, ForegroundDemotePolicy.delayMs(paused, false, 0L, 1L))
        assertEquals("next-video", ForegroundDemotePolicy.phase(between, false))
        assertFalse(ForegroundDemotePolicy.wantsWakeLock(ended, false))
        assertEquals(ForegroundDemotePolicy.USER_STOP_GRACE_MS, ForegroundDemotePolicy.delayMs(ended, false, 0L, 1L))
        assertTrue("leaving the car stops it too", CarConnectionPolicy.shouldPauseOnDisconnect(between, true))
        assertFalse(CarConnectionPolicy.shouldPauseOnDisconnect(ended, false))
    }

    @Test fun pauseQuitAndAnotherPageEndTheWait() {
        val web = listOf("src/main", "app/src/main").map { File(it, "java/com/aayoutube/app/WebHost.kt") }.first { it.isFile }.readText()
        val cmd = web.substringAfter("    fun cmd(name: String) {").substringBefore("fun scrollBy")
        assertTrue(cmd.contains("if (name == \"pause\") nextVideo.end(\"paused\") else nextVideo.leaveItToUser()"))
        assertTrue(web.contains("nextVideo.end(\"released\")"))
        assertTrue(web.contains("nextVideo.end(\"another page\")"))
        val publish = web.substringAfter("private fun publish(incoming: Snap) {").substringBefore("send(Msg.STATE")
        assertTrue(publish.contains("if (nextVideo.active) playbackWanted = true"))
        assertTrue(publish.contains("advancing = nextVideo.active"))
    }
}
