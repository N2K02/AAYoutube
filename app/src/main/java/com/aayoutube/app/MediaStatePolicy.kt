package com.aayoutube.app

import android.support.v4.media.session.PlaybackStateCompat

/** What the notification, the lock screen and the car show: Pause, Play or a loading sign. */
internal object MediaStatePolicy {
    fun stateOf(s: Snap): Int {
        val state = NativeMediaPolicy.call(6, NativeMediaPolicy.flags(s.playing, s.stuck,
            s.held, s.yielding, s.buffering, s.recovering, s.betweenVideos, s.ended, s.id.isNotEmpty()))
        return when (state) {
            0L -> PlaybackStateCompat.STATE_NONE
            1L -> PlaybackStateCompat.STATE_STOPPED
            2L -> PlaybackStateCompat.STATE_PAUSED
            3L -> PlaybackStateCompat.STATE_PLAYING
            4L -> PlaybackStateCompat.STATE_BUFFERING
            else -> stateKotlin(s)
        }
    }

    internal fun stateKotlin(s: Snap): Int = when {
        s.playing && s.stuck -> PlaybackStateCompat.STATE_BUFFERING // silent for seconds: no running clock, no Play sign
        s.playing -> PlaybackStateCompat.STATE_PLAYING
        // Another app plays: nothing loads here. Play is what a tap does, and it takes the sound back.
        s.held || s.yielding -> PlaybackStateCompat.STATE_PAUSED
        s.buffering || s.recovering || s.betweenVideos -> PlaybackStateCompat.STATE_BUFFERING
        s.ended -> PlaybackStateCompat.STATE_STOPPED
        s.id.isNotEmpty() -> PlaybackStateCompat.STATE_PAUSED
        else -> PlaybackStateCompat.STATE_NONE
    }
}
