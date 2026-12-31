package com.aayoutube.app

import android.support.v4.media.session.PlaybackStateCompat
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStatePolicyTest {
    private val video = Snap(id = "abc")
    private fun shows(state: Int, s: Snap) = assertEquals(state, MediaStatePolicy.stateOf(s))

    @Test fun anotherAppsSoundShowsPlayAndNotALoadingSign() {
        // The app goes on by itself later, so the state is "recovering" as well.
        shows(PlaybackStateCompat.STATE_PAUSED, video.copy(held = true, recovering = true))
        shows(PlaybackStateCompat.STATE_PAUSED, video.copy(held = true, buffering = true))
        // Another app is heard, but the app has not decided to wait for it yet.
        shows(PlaybackStateCompat.STATE_PAUSED, video.copy(yielding = true, recovering = true))
        shows(PlaybackStateCompat.STATE_PLAYING, video.copy(playing = true))
    }

    @Test fun anotherAppIsShownBeforeTheWaitForItIsDecided() {
        val web = listOf("app/", "").map { File(it + "src/main/java/com/aayoutube/app/WebHost.kt") }.first { it.isFile }.readText()
        assertTrue(OtherMediaHoldPolicy.SELF_SILENCE_MS < OtherMediaHoldPolicy.SETTLE_MS)
        assertTrue(web.contains("main.postDelayed(showOthers, OtherMediaHoldPolicy.SELF_SILENCE_MS)"))
        val look = web.substringAfter("private val showOthers: Runnable = Runnable {").substringBefore("\n    }")
        // It only changes what is shown: no wait, no resume and no wake lock depend on it.
        assertFalse(look.contains("startOtherMediaHold") || look.contains("autoPlay"))
        assertTrue(ForegroundDemotePolicy.wantsWakeLock(video.copy(yielding = true, recovering = true), true))
    }

    @Test fun aStreamThatStandsStillShowsALoadingSign() {
        val silent = video.copy(playing = true, buffering = true)
        shows(PlaybackStateCompat.STATE_PLAYING, silent) // a moment only
        shows(PlaybackStateCompat.STATE_BUFFERING, silent.copy(stuck = true))
        shows(PlaybackStateCompat.STATE_PAUSED, video) // the last try has failed: Play
        val service = listOf("app/", "").map { File(it + "src/main/java/com/aayoutube/app/PlaybackService.kt") }.first { it.isFile }.readText()
        assertTrue("no running clock", service.contains("!s.playing || s.stuck -> 0f"))
    }

    @Test fun theOtherStatesStayAsTheyWere() {
        shows(PlaybackStateCompat.STATE_BUFFERING, video.copy(buffering = true))
        shows(PlaybackStateCompat.STATE_BUFFERING, video.copy(recovering = true))
        shows(PlaybackStateCompat.STATE_BUFFERING, video.copy(ended = true, advancing = true))
        shows(PlaybackStateCompat.STATE_STOPPED, video.copy(ended = true))
        shows(PlaybackStateCompat.STATE_PAUSED, video.copy(userPaused = true))
        shows(PlaybackStateCompat.STATE_NONE, Snap())
    }
}
