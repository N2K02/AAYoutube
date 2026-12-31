package com.aayoutube.app

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaybackRequestsTest {
    @Test fun theLogNamesWhoAsked() {
        val own = "com.aayoutube.app"
        assertEquals("Android Auto", PlaybackRequests.caller("com.google.android.projection.gearhead", own))
        assertEquals("the app", PlaybackRequests.caller(own, own))
        assertEquals("unknown", PlaybackRequests.caller(null, own))
        assertEquals("Key pause", PlaybackRequests.keyName(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertEquals("Key play/pause", PlaybackRequests.keyName(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals("Music volume 9 -> 0", PlaybackRequests.volumeChange(9, 0))
        assertNull(PlaybackRequests.volumeChange(9, 9))
    }

    @Test fun itCanBeReadMinutesLater() {
        for (line in listOf("Pause asked by Android Auto", "Key pause asked by Android Auto", "Music muted=true"))
            assertEquals("PLAY $line", PlaybackHistory.shorten("PLAY", line))
        for (line in listOf("Play by tap had no effect: told the video itself", "user resume gesture accepted", "Play rejected: NotAllowedError"))
            assertEquals(line, PlaybackHistory.shorten("JS", "LOG [aay] $line (script:320)"))
    }

    @Test fun everyWayToPauseIsNamed() {
        val service = File("src/main/java/com/aayoutube/app/PlaybackService.kt").readText()
        for (what in listOf("Play", "Pause", "Stop")) assertTrue(what, service.contains("asked(\"$what\")"))
    }
}
