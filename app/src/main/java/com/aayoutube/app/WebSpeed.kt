package com.aayoutube.app

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import java.util.concurrent.Executors

/**
 * Loading and scrolling speed-ups from the WebView library. Every feature is checked on the
 * phone's WebView first; an older WebView simply keeps today's behaviour.
 */
internal object WebSpeedPolicy {
    /** Origins every YouTube page needs: page, API/player, thumbnails, avatars. */
    val PRECONNECT_ORIGINS = listOf(
        "https://m.youtube.com",
        "https://www.youtube.com",
        "https://i.ytimg.com",
        "https://yt3.ggpht.com",
    )

    /** The browse page keeps tiles drawn beyond the screen only when the phone has room for it. */
    fun offscreenPreRaster(level: PerfLevel, lowRam: Boolean, memoryClassMb: Int): Boolean =
        level == PerfLevel.NORMAL && !lowRam && memoryClassMb >= 256

    /** Back-forward cache only on the browse page: the player page holds a video and media session. */
    fun backForwardCache(browse: Boolean): Boolean = browse

    /** The hidden browse page lets the visible player keep the renderer's priority. */
    fun waivePriorityWhenHidden(browse: Boolean): Boolean = browse
}

internal object WebSpeed {
    @Volatile var startUpMs = -1L
        private set
    private val preconnected = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Starts Chromium on a background thread at app launch (the UI thread stays free). */
    fun startUp(context: Context) {
        val begin = SystemClock.elapsedRealtime()
        runCatching {
            val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "webview-startup") }
            val config = WebViewStartUpConfig.Builder(executor).build()
            WebViewCompat.startUpWebView(context.applicationContext, config,
                object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                    override fun onResult(result: WebViewStartUpResult) {
                        startUpMs = SystemClock.elapsedRealtime() - begin
                        AppLog.add("WEB", "WebView started in background in ${startUpMs}ms")
                        executor.shutdown()
                    }

                    override fun onError(error: WebViewStartupException) {
                        AppLog.add("WEB", "Background WebView start-up failed: ${error.javaClass.simpleName}")
                        executor.shutdown()
                    }
                })
        }.onFailure { AppLog.add("WEB", "Background WebView start-up unavailable: ${it.javaClass.simpleName}") }
    }

    /** Opens connections to YouTube's origins once per process (shared by every WebView). */
    @androidx.annotation.OptIn(markerClass = [androidx.webkit.Profile.ExperimentalPreconnect::class])
    fun preconnect(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.PRECONNECT)) return
        if (!preconnected.compareAndSet(false, true)) return
        runCatching {
            val profile = WebViewCompat.getProfile(w)
            WebSpeedPolicy.PRECONNECT_ORIGINS.forEach { profile.preconnect(it) }
            AppLog.add("WEB", "Preconnected ${WebSpeedPolicy.PRECONNECT_ORIGINS.size} YouTube origins")
        }.onFailure { preconnected.set(false) }
    }

    /** Applies the page-level speed-ups to a newly configured WebView. */
    fun configure(w: WebView, browse: Boolean) {
        preconnect(w)
        val s = w.settings
        if (WebSpeedPolicy.backForwardCache(browse) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE)) {
            runCatching { WebSettingsCompat.setBackForwardCacheEnabled(s, true) }
        }
        if (browse && WebViewFeature.isFeatureSupported(WebViewFeature.OFF_SCREEN_PRERASTER)) {
            val am = w.context.getSystemService(ActivityManager::class.java)
            val on = WebSpeedPolicy.offscreenPreRaster(
                PerformanceMonitor.level.value, am?.isLowRamDevice ?: true, am?.memoryClass ?: 0)
            runCatching { WebSettingsCompat.setOffscreenPreRaster(s, on) }
        }
        if (WebSpeedPolicy.waivePriorityWhenHidden(browse)) {
            runCatching { w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true) }
        }
    }
}
