package com.aayoutube.app

import android.app.Application

class AAYoutubeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Chromium's start-up runs on a background thread while the rest of the app initialises.
        WebSpeed.startUp(this)
        // One process, as in AABrowser: screens, WebView, car projection and media service.
        // The WebViews themselves are still created lazily, on first use.
        AppLog.init(this)
        // Android Auto can cold-start the process without ever creating MainActivity.
        LiveUpdater.init(this)
        SleepTimer.init(this)
        Features.init(this)
        LyricsPrefs.init(this)
        val migrations = getSharedPreferences("app_migrations", MODE_PRIVATE)
        RetiredSoundMigration.run(
            completed = migrations.getBoolean("retired_sound_v1", false),
            hasLegacySettings = { getSharedPreferences("aay_sound_fx", MODE_PRIVATE).all.isNotEmpty() },
            deleteLegacySettings = { deleteSharedPreferences("aay_sound_fx") },
            markCompleted = { migrations.edit().putBoolean("retired_sound_v1", true).apply() },
        )
        Library.init(this)
        WebHost.init(this)
        BrowseHost.init(this)
        PhoneMirror.init(this)
        PerformanceMonitor.init(this)
        NativePlayback.init(this)
    }

    /**
     * Under memory pressure, drop the second (browse) YouTube WebView unless it is on
     * screen (mini player, or browsing after closing it). It is rebuilt the next time the mini player opens. Keeping it
     * pushed the phone into swap, and swap stalls are audible as stutter.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        PhoneMirror.onTrimMemory(level)
        PerformanceMonitor.onTrimMemory()
        if (MemoryTrimPolicy.releaseBrowse(level, WebHost.mode.value != WebHost.PlayerMode.FULL))
            BrowseHost.release()
    }
}
