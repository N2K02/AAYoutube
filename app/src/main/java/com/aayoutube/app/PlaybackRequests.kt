package com.aayoutube.app

import android.content.Intent
import android.media.AudioManager
import android.view.KeyEvent

/** Names for the log what asked for a pause or for playback. Afterwards nobody can tell a car's button from a person's. */
internal object PlaybackRequests {
    // Not all are public in the SDK, but Android has sent them to every app for years.
    private const val VOLUME = "android.media.VOLUME_CHANGED_ACTION"
    private const val MUTE = "android.media.STREAM_MUTE_CHANGED_ACTION"
    const val ANDROID_AUTO = "Android Auto"
    val VOLUME_ACTIONS = listOf(VOLUME, MUTE)

    fun caller(packageName: String?, own: String): String = when (packageName) {
        null, "" -> "unknown"
        own -> "the app"
        "com.google.android.projection.gearhead" -> ANDROID_AUTO
        "com.android.systemui" -> "the notification"
        "com.android.bluetooth", "com.google.android.bluetooth" -> "Bluetooth"
        else -> packageName.takeLast(40)
    }

    fun key(intent: Intent?): String? {
        @Suppress("DEPRECATION")
        val event = intent?.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return null
        return if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) keyName(event.keyCode) else null
    }

    fun keyName(code: Int): String = "Key " + when (code) {
        KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
        KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "play/pause"
        KeyEvent.KEYCODE_HEADSETHOOK -> "headset"
        KeyEvent.KEYCODE_MEDIA_STOP -> "stop"
        else -> code.toString()
    }

    fun volume(intent: Intent?): String? {
        if (intent?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != AudioManager.STREAM_MUSIC) return null
        return when (intent.action) {
            MUTE -> "Music muted=" + intent.getBooleanExtra("android.media.EXTRA_STREAM_VOLUME_MUTED", false)
            VOLUME -> volumeChange(intent.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1),
                intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1))
            else -> null
        }
    }

    fun volumeChange(before: Int, now: Int): String? = if (before == now) null else "Music volume $before -> $now"
}
