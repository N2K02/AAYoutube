package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** In the car the sound begins once with every video: the focus is never free in between. */
class CarFocusTest {
    private fun read(name: String) = listOf(File("src/main/java/com/aayoutube/app/$name"),
        File("app/src/main/java/com/aayoutube/app/$name")).first { it.isFile }.readText()

    @Test fun onlyInTheCarAndOnlyForAVideoThatFollows() {
        assertTrue(CarFocusPolicy.bridges(inCar = true, userPaused = false, held = false))
        assertFalse("other apps go on as before on the phone", CarFocusPolicy.bridges(false, false, false))
        assertFalse(CarFocusPolicy.bridges(true, userPaused = true, held = false))
        assertFalse("another app has the sound", CarFocusPolicy.bridges(true, false, held = true))
    }

    @Test fun afterChromiumHasLetGoAndLongBeforeTheNextOneIsHeard() {
        assertTrue(CarFocusPolicy.AFTER_MS in 60L..200L)
        assertTrue("a slow network", CarFocusPolicy.LIMIT_MS >= 10_000L)
        assertTrue("not for good", CarFocusPolicy.LIMIT_MS <= 30_000L)
    }

    @Test fun aNextVideoThatOnlyLoadsHasNoFocusYet() {
        assertTrue(CarFocusPolicy.heard(playing = true, buffering = false))
        assertFalse("seen on a slow phone: two seconds without anybody", CarFocusPolicy.heard(playing = true, buffering = true))
        assertFalse(CarFocusPolicy.heard(playing = false, buffering = false))
        assertTrue(read("WebHost.kt").contains("CarFocusPolicy.heard(it.playing, it.buffering)"))
    }

    @Test fun bothWaysToTheNextVideoAreCovered() {
        val web = read("WebHost.kt")
        val byItself = web.substringAfter("NextVideoPolicy.begins(previous, incoming, goesOnHere())").substringBefore("\n        }")
        assertTrue(byItself.contains("keepCarSound()"))
        val pressed = web.substringAfter("PlaybackRoutePolicy.shouldClearPrevious(route, incomingId, previous.id)").substringBefore("val cleared = Snap(")
        assertTrue("Next opens a page: the old one was still playing", pressed.contains("previous.playing) keepCarSound()"))
        assertTrue(web.contains("carFocus.release(\"paused by the user\", unlessWaiting = true)"))
        assertTrue(web.substringAfter("fun release(preserveCarOwners").contains("carFocus.release("))
    }

    @Test fun aPausedVideoKeepsTheCarsSoundUntilAnotherAppWantsIt() {
        val playing = Snap(id = "a", playing = true)
        assertTrue(CarFocusPolicy.waits(inCar = true, before = playing, held = false))
        assertFalse("other apps go on as before on the phone", CarFocusPolicy.waits(false, playing, false))
        assertFalse("a page that opens paused takes nothing", CarFocusPolicy.waits(true, playing.copy(playing = false), false))
        assertFalse(CarFocusPolicy.waits(true, playing.copy(userPaused = true), false))
        assertFalse("another app has the sound", CarFocusPolicy.waits(true, playing, held = true))
        assertTrue("sound off between two songs", CarFocusPolicy.waits(true, Snap(id = "a", advancing = true), false))
        assertTrue("its own video takes the sound too", read("CarFocus.kt").contains("taken = paused() && CarFocusPolicy.taken(change)"))
        assertTrue(CarFocusPolicy.taken(android.media.AudioManager.AUDIOFOCUS_LOSS))
        assertTrue(CarFocusPolicy.taken(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        assertFalse("a direction", CarFocusPolicy.taken(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        assertFalse("it is ours again", CarFocusPolicy.taken(android.media.AudioManager.AUDIOFOCUS_GAIN))
        assertFalse("seen on an emulator: it counts our own player eight seconds after the pause",
            read("PlaybackService.kt").substringAfter("fun soundOnAgain").substringBefore("override fun onPlay").contains("isMusicActive"))
        val focus = read("CarFocus.kt")
        assertTrue(focus.contains("if (!waiting) main.postDelayed(limit"))
        assertTrue(read("WebHost.kt").contains("carFocus.release(\"the car is gone\")"))
    }

    @Test fun theOldSongFadesOutBeforeItsPageGoes() {
        val open = read("WebHost.kt").substringAfter("private fun open(id: String, startSec: Long) {").substringBefore("\n    }")
        assertTrue(open.indexOf("__aay.hush()") in 0 until open.indexOf("load(\"\$base/watch"))
    }

    @Test fun chromiumTakesItWithoutAMomentOfNobody() {
        val focus = read("CarFocus.kt")
        val ask = focus.substringAfter("private fun ask() {").substringBefore("\n    }")
        assertTrue("never from a video that is heard", ask.indexOf("if (heard()) return") in 0 until ask.indexOf("requestAudioFocus"))
        assertTrue(ask.contains("AUDIOFOCUS_LOSS) release("))
        assertFalse("a play that is only reported has no focus yet", read("WebHost.kt").contains("carFocus.release(\"it plays"))
    }
}
