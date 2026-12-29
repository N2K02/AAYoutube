package com.aayoutube.app

import android.support.v4.media.session.PlaybackStateCompat
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaStatePolicyTest {
    private val video = Snap(id = "abc")
    private fun shows(state: Int, s: Snap) = assertEquals(state, MediaStatePolicy.stateOf(s))

    @Test fun anotherAppsSoundShowsPlayAndNotALoadingSign() {
        // The app goes on by itself later, so the state is "recovering" as well.
        shows(PlaybackStateCompat.STATE_PAUSED, video.copy(held = true, recovering = true))
        shows(PlaybackStateCompat.STATE_PAUSED, video.copy(held = true, buffering = true))
        shows(PlaybackStateCompat.STATE_PLAYING, video.copy(playing = true))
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
