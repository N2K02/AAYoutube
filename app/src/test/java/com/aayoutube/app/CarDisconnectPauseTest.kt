package com.aayoutube.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Android Auto disconnect (car off, cable out, wireless lost) pauses like a headset unplug. */
class CarDisconnectPauseTest {
    private val playing = Snap(id = "v", playing = true, posMs = 60_000, durMs = 300_000)

    @Test fun onlyAConnectedToNotConnectedChangeCounts() {
        assertTrue(CarConnectionPolicy.disconnected(previous = 2, current = 0)) // projection
        assertTrue(CarConnectionPolicy.disconnected(previous = 1, current = 0)) // native AAOS
        assertFalse("app start reports 0 first", CarConnectionPolicy.disconnected(previous = -1, current = 0))
        assertFalse(CarConnectionPolicy.disconnected(previous = 0, current = 0))
        assertFalse(CarConnectionPolicy.disconnected(previous = 0, current = 2))
    }

    @Test fun pausesRunningOrWantedPlaybackOnly() {
        assertTrue(CarConnectionPolicy.shouldPauseOnDisconnect(playing, playbackWanted = true))
        assertTrue("buffering", CarConnectionPolicy.shouldPauseOnDisconnect(playing.copy(playing = false, buffering = true), true))
        assertTrue("recovering after a drop", CarConnectionPolicy.shouldPauseOnDisconnect(playing.copy(playing = false), true))
        assertFalse("already paused by the user", CarConnectionPolicy.shouldPauseOnDisconnect(playing.copy(playing = false, userPaused = true), false))
        assertFalse("not playing, not wanted", CarConnectionPolicy.shouldPauseOnDisconnect(playing.copy(playing = false), false))
        assertFalse("ended", CarConnectionPolicy.shouldPauseOnDisconnect(playing.copy(playing = false, ended = true), true))
        assertFalse("no video", CarConnectionPolicy.shouldPauseOnDisconnect(Snap(), true))
    }

    @Test fun connectionCallbackPausesBeforeTheCarTeardownAsADeliberatePause() {
        val web = listOf(File("src/main/java/com/aayoutube/app/WebHost.kt"),
            File("app/src/main/java/com/aayoutube/app/WebHost.kt")).first { it.isFile }.readText()
        val watch = web.substringAfter("private fun watchCarConnection(").substringBefore("// ----")
        val pause = watch.indexOf("pauseForCarDisconnect()")
        assertTrue(pause >= 0)
        assertTrue("pause first, then end audio retention", pause < watch.indexOf("onCarDisconnected()"))
        val fn = web.substringAfter("private fun pauseForCarDisconnect() {").substringBefore("\n    }")
        assertTrue(fn.contains("CarConnectionPolicy.shouldPauseOnDisconnect(s, playbackWanted)"))
        // cmd("pause") is a user-equivalent pause: playbackWanted=false, no automatic resume.
        assertTrue(fn.contains("cmd(\"pause\")"))
        // Reconnecting never resumes by itself after that pause.
        assertTrue(web.contains("if (alreadyProjected && !carShown && web != null && playbackWanted && !carDisconnected &&"))
    }
}
