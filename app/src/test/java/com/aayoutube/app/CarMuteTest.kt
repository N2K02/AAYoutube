package com.aayoutube.app

import com.aayoutube.app.CarMute.Press
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dec 30, 2026, on a drive: the car's mute button paused the video, and the button's second press left it paused. */
class CarMuteTest {
    private fun read(name: String) = File("src/main/java/com/aayoutube/app/$name").readText()

    @Test fun soundOffAndOnAgain() {
        val mute = CarMute()
        assertEquals(Press.PAUSE, mute.pressed(paused = false, free = true, now = 10_000))
        assertEquals(Press.PLAY, mute.pressed(paused = true, free = true, now = 70_000))
        assertEquals("and off again", Press.PAUSE, mute.pressed(false, true, 80_000))
    }

    @Test fun onePressThatArrivesTwiceIsOnePress() {
        val mute = CarMute()
        mute.pressed(false, true, 10_000)
        assertEquals(Press.SAME, mute.pressed(true, true, 10_020))
        assertEquals(Press.PLAY, mute.pressed(true, true, 12_000))
        assertEquals("it doesn't pause what it has just started", Press.SAME, mute.pressed(true, true, 12_020))
    }

    @Test fun aPersonsOwnPauseStays() {
        val mute = CarMute()
        assertEquals("paused on the phone", Press.PAUSE, mute.pressed(paused = true, free = true, now = 10_000))
        assertEquals(Press.PAUSE, mute.pressed(true, true, 20_000))
        // Paused by the car, played, then paused on the phone.
        mute.pressed(false, true, 30_000)
        mute.over(40_000)
        assertEquals(Press.PAUSE, mute.pressed(true, true, 50_000))
        // The notification's, a headset's or the app's own request ends it too.
        mute.pressed(false, true, 60_000)
        mute.over()
        assertEquals(Press.PAUSE, mute.pressed(true, true, 70_000))
    }

    @Test fun pauseOnTheCarsScreenIsNotTheMuteButton() {
        val mute = CarMute()
        mute.pressed(paused = false, free = true, now = 10_000) // a command, from Android Auto's Pause
        mute.key(20_000)
        assertEquals("sound off while it is paused", Press.PAUSE, mute.pressed(true, true, 20_003))
        mute.key(30_000)
        assertEquals("and on", Press.PAUSE, mute.pressed(true, true, 30_003))
        // The button twice, as a key.
        mute.key(40_000)
        assertEquals(Press.PAUSE, mute.pressed(false, true, 40_003))
        mute.key(50_000)
        assertEquals(Press.PLAY, mute.pressed(true, true, 50_003))
    }

    @Test fun aStateFromBeforeThePauseDoesNotEndIt() {
        val mute = CarMute()
        mute.pressed(false, true, 10_000)
        mute.over(10_200)
        assertEquals(Press.PLAY, mute.pressed(true, true, 15_000))
    }

    @Test fun notDuringACallOrAnotherAppsMusic() {
        val mute = CarMute()
        mute.pressed(false, true, 10_000)
        assertEquals(Press.PAUSE, mute.pressed(true, free = false, now = 20_000))
        assertEquals("the call is over", Press.PLAY, mute.pressed(true, true, 30_000))
    }

    @Test fun onlyTheCar() {
        assertTrue(CarMute.fromCar(true, "Android Auto"))
        assertFalse(CarMute.fromCar(false, "Android Auto"))
        for (own in listOf("the app", "the notification", "Bluetooth", "unknown")) assertFalse(own, CarMute.fromCar(true, own))
        val pause = read("PlaybackService.kt").substringAfter("override fun onPause() {").substringBefore("send(Msg.PAUSE)")
        assertTrue(read("PlaybackService.kt").contains("if (it == \"Key pause\") carMute.key("))
        assertTrue(pause.contains("if (soundOnAgain(asked(\"Pause\"))) return"))
    }

    @Test fun theAppStaysReachableForTheSecondPress() {
        val mute = CarMute()
        assertFalse(mute.waits(10_000))
        mute.pressed(false, true, 10_000)
        assertTrue(mute.waits(600_000))
        assertFalse("not for ever", mute.waits(10_000 + CarMute.WAIT_MS))
        val service = read("PlaybackService.kt")
        assertTrue(service.contains("if (mutedInCar()) return@Runnable again(60_000L)"))
        assertTrue(service.contains("if (mutedInCar()) stopLater() else stopSelf()"))
    }
}
