package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHistoryTest {
    @Test fun aGapCanStillBeReadMinutesLater() {
        val h = PlaybackHistory()
        h.add(1_000, "VIEW", "Hold playback=true")
        h.add(4_000, "POWER", "Unseen video: hidden, sound goes on")
        h.add(4_100, "PERF", "sec=30 frames=900")
        assertEquals(listOf("-120.0s VIEW Hold playback=true | -117.0s POWER Unseen video: hidden, sound goes on"), h.lines(121_000))
    }

    @Test fun noTitlesAndNoVideoIds() {
        val line = PlaybackHistory.shorten("PLAY", "id=_efRAcrja7Q \"A \"quoted\" title\" playing=false buffering=false ad=false")!!
        assertEquals("PLAY playing=false buffering=false ad=false", line)
        assertEquals("preferred video quality=hd720",
            PlaybackHistory.shorten("JS", "LOG [aay] preferred video quality=hd720 (video=_efRAcrja7Q) (script:3518)"))
    }

    @Test fun thePageOnlyAddsWhatConcernsPlayback() {
        assertNull(PlaybackHistory.shorten("JS", "LOG [aay] tap div (no link) (script:801)"))
        assertNull(PlaybackHistory.shorten("NAV", "Navigate host=youtube.com"))
        assertEquals("sound went on after 84 ms", PlaybackHistory.shorten("JS", "LOG [aay] sound went on after 84 ms (script:320)"))
        assertTrue(PlaybackHistory.shorten("JS", "LOG [aay] video paused event: realHidden=true (script:630)")!!.startsWith("video paused event"))
    }

    @Test fun whatSetOffAReloadIsRemembered() {
        for (line in listOf("quality asked while playing: hd720 was large", "video source emptied: preserving 21s",
            "new stream plays on", "another app is playing media: not resuming", "told YouTube that the video plays: it agrees"))
            assertEquals(line, PlaybackHistory.shorten("JS", "LOG [aay] $line (script:320)"))
    }

    @Test fun aChangeToTheCarsScreenCanBeReadFromThePressToThePicture() {
        for (line in listOf("Video called for: the picture is prepared", "Mode handoff start direction=Music->Video positionMs=1",
            "Recreate Chromium display 0 -> 78 playing=true position=104s", "Car WebView bind display=78 created=78"))
            assertEquals("CAR $line", PlaybackHistory.shorten("CAR", line))
        assertNull(PlaybackHistory.shorten("CAR", "WebView geometry=1280x720"))
        assertEquals("VIEW Car start: still picture up, loaded=true", PlaybackHistory.shorten("VIEW", "Car start: still picture up, loaded=true"))
        assertEquals("sound cover: the new picture shows 1.2 s after it was called for",
            PlaybackHistory.shorten("JS", "LOG [aay] sound cover: the new picture shows 1.2 s after it was called for (script:1)"))
    }

    @Test fun itStaysSmall() {
        val h = PlaybackHistory(size = 48)
        repeat(500) { h.add(it * 1000L, "PLAY", "playing=${it % 2 == 0} " + "x".repeat(300)) }
        val lines = h.lines(500_000)
        assertEquals(48, lines.sumOf { it.split(" | ").size })
        assertTrue(lines.all { it.length <= 1000 })
        assertFalse(lines.joinToString().contains("-60.0s"))
    }
}
