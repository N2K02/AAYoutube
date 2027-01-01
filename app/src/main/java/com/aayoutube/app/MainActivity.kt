package com.aayoutube.app

import android.Manifest
import android.app.PictureInPictureParams
import android.graphics.Rect
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import dev.n2k02.theme.N2K02PlatformPalette

/**
 * The screen. Runs in the ":web" process, next to the WebView. It also tells the media service
 * (other process) that it is there, so the service links up with this process.
 */
class MainActivity : ComponentActivity() {

    companion object {
        // The phone and the car display can each have their own screen (singleTop, like AABrowser),
        // sharing one page. Only the last of them to hide may pause or hide the page.
        private val started = mutableSetOf<MainActivity>()
        private val resumed = mutableSetOf<MainActivity>()
        /** Restore ownership when the projected car activity relinquishes the media link. */
        fun restorePhoneLink() {
            val phone = started.lastOrNull() ?: return
            WebHost.requestLink = { phone.runOnUiThread { phone.sayHello() } }
        }
    }

    private var compatConnection: CompatMediaConnection? = null
    private var watchTabVisible = true
    /** Where the video is, as Android was last told. */
    private var lastHint: Rect? = null
    /** On the way into the floating window: the app's own buttons are not part of the picture. */
    internal val shrinking = mutableStateOf(false)
    /** The app is the small floating window now. */
    internal val floating = mutableStateOf(false)
    /** That window belongs to the phone's own copy of the video, because the car has the page. */
    private var previewPip = false
    internal val sharedLinkOpened = mutableStateOf(false)
    private val relinkPhone: () -> Unit = { runOnUiThread { sayHello() } }
    private val quitPhone: () -> Unit = { runOnUiThread { closeEverything() } }

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiveUpdater.init(this)
        CarMode.resetToCarScreen(this)
        // Track real car-display launches without logging searches, URLs or personal data.
        logCarActivityEntry("create", intent)
        // On the car display a reopened video plays by itself; on the phone it waits for you.
        WebHost.setCarScreen(!onPhoneScreen())
        enableEdgeToEdge()
        updatePhoneSystemBarContrast(resources.configuration)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Opened from the icon (not a link, not after rotation): start on YouTube Home.
        if (savedInstanceState == null && intent?.action == Intent.ACTION_MAIN) WebHost.goHomeIfIdle()
        if (savedInstanceState == null || intent?.action != Intent.ACTION_SEND) handleIntent(intent)
        WebHost.onQuit = quitPhone
        setContent { AAYoutubeTheme { AppRoot(this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        logCarActivityEntry("newIntent", intent)
        // A reused activity can move to another car display.
        WebHost.setCarScreen(!onPhoneScreen())
        handleIntent(intent)
    }

    @Suppress("UNUSED_PARAMETER")
    private fun logCarActivityEntry(event: String, launch: Intent?) {
        val displayId = DisplayCompat.displayId(this)
        val carDisplay = displayId != android.view.Display.DEFAULT_DISPLAY
        // Never record URI or search text.
        AppLog.add("CAR", "Video activity $event: display=$displayId carDisplay=$carDisplay")
    }

    private fun handleIntent(intent: Intent?) {
        when (intent?.action) {
            CarMediaNotificationManager.ACTION_OPEN_PLAYBACK ->
                AppLog.add("VIEW", "Opened from playback notification (no transport command)")
            Intent.ACTION_VIEW -> intent.dataString?.let { WebHost.openUrl(it) }
            Intent.ACTION_SEND -> {
                val url = YouTubeSharedLink.find(intent.getCharSequenceExtra(Intent.EXTRA_TEXT))
                if (url == null) {
                    Toast.makeText(this, "Share a YouTube video or playlist link", Toast.LENGTH_SHORT).show()
                    return
                }
                WebHost.openUrl(url)
                sharedLinkOpened.value = true
            }
            "android.media.action.MEDIA_PLAY_FROM_SEARCH" -> {
                val query = intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty()
                AppLog.add("CAR", "Assistant media search received")
                if (query.isNotBlank()) WebHost.voiceSearch(query)
                else WebHost.cmd("play")
            }
        }
    }

    override fun onStart() {
        super.onStart()
        started += this
        WebHost.onQuit = quitPhone
        if (!WebHost.carShown) WebHost.requestLink = relinkPhone
        AppLog.add("VIEW", if (onPhoneScreen()) "Screen on the phone" else "Screen on the car display")
        WebHost.setCarScreen(!onPhoneScreen())
        sayHello()
        WebHost.onActivityVisible(true)
        if (WebHost.mode.value != WebHost.PlayerMode.FULL) BrowseHost.resume()
    }

    override fun onPause() {
        super.onPause()
        resumed -= this
        if (resumed.isEmpty() && !WebHost.carShown) WebHost.setHold(true)
    }

    override fun onResume() {
        super.onResume()
        resumed += this
        if (!isInPictureInPictureMode) {
            shrinking.value = false // the move was given up
            WebHost.setHold(false)
            if (!WebHost.phonePreviewOnly) WebHost.pip(false) // Clear an interrupted PiP entry without reloading.
        }
        LiveUpdater.onResume(this)
        AndroidAutoInstallHelp.refreshInstalledApps()
        updatePip()
    }

    override fun onDestroy() {
        PhoneMirror.exitFullscreen(this)
        super.onDestroy()
        started -= this
        resumed -= this
        if (WebHost.onQuit === quitPhone)
            WebHost.onQuit = started.lastOrNull()?.quitPhone
    }

    override fun onStop() {
        super.onStop()
        started -= this
        releaseController()
        val other = started.lastOrNull()
        if (other != null && WebHost.onQuit === quitPhone)
            WebHost.onQuit = other.quitPhone
        if (WebHost.requestLink === relinkPhone) {
            // Never remove a link now owned by the projection activity.
            WebHost.requestLink = null
            if (other != null) restorePhoneLink()
        }
        if (other != null) return
        WebHost.onActivityVisible(false)
        // The phone can stop while a car-only mini player is still browsing.
        // Pausing the shared browse WebView would blank that car screen.
        if (!WebHost.carShown) BrowseHost.pause()
        BrowseHost.phone.pause()
    }

    private fun sayHello() {
        if (compatConnection != null) return
        compatConnection = CompatMediaConnection(this) {
            it.transportControls.sendCustomAction(Commands.HELLO, Bundle.EMPTY)
        }.also { it.connect() }
    }

    /** Video on screen: ask for 60 Hz instead of the panel's 120 Hz. YouTube video is
     * 24-60 fps, so the extra refreshes only cost compositor/GPU work (surfaceflinger
     * measured ~50% CPU during 720p playback). 0f gives the choice back to Android. */
    fun setVideoRefreshCap(on: Boolean) {
        val rate = VideoRefreshPolicy.preferredRate(on)
        val lp = window.attributes
        if (lp.preferredRefreshRate == rate) return
        lp.preferredRefreshRate = rate
        window.attributes = lp
    }

    fun quit() {
        SleepTimer.cancel()
        AppLog.add("UI", "Quit")
        MemoryCheckpoint.record("quit", settleMs = 1_500L)
        compatConnection?.command(Commands.EXIT)
        // Deliver Quit even when MediaBrowser is disconnected or still reconnecting.
        // The service deduplicates this with the MediaSession custom action.
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                this, Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_QUIT)
            )
        }.onFailure {
            AppLog.add("UI", "Media shutdown intent failed: ${it.javaClass.simpleName}")
        }
        // Give the media process time to acknowledge the request before tearing down :web.
        // The local fallback still quits when the media service is unavailable.
        android.os.Handler(mainLooper).postDelayed({
            if (!isFinishing && !isDestroyed) closeEverything()
        }, 1_600L)
    }

    private fun closeEverything() {
        SleepTimer.cancel()
        WebHost.onQuit = null
        WebHost.requestLink = null
        releaseController()
        WebHost.cmd("pause")
        BrowseHost.release()
        finishAndRemoveTask()
        android.os.Handler(mainLooper).postDelayed({
            WebHost.release()
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 500)
    }

    private fun releaseController() {
        compatConnection?.disconnect()
        compatConnection = null
    }
    // ---------------------------------------------------------------- picture in picture

    /** False when Android Auto is showing this screen on the car display (no picture in picture there). */
    private fun onPhoneScreen(): Boolean {
        val id = if (Build.VERSION.SDK_INT >= 30) display?.displayId else @Suppress("DEPRECATION") windowManager.defaultDisplay.displayId
        return id == null || id == android.view.Display.DEFAULT_DISPLAY
    }

    /** Android chooses floating PiP dimensions. Use the real video source
     * rectangle and disable WebView-unsafe seamless surface resizing. */
    private fun pipParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        val bounds = Rect()
        // SourceRectHint controls the transition animation, not the desired
        // floating window size. Never feed it a rect measured *inside* PiP:
        // that can keep shrinking the hint across state updates.
        if (!isInPictureInPictureMode) {
            val known = if (WebHost.phonePreviewOnly) PhoneMirror.pipSourceRect(bounds) else WebHost.pipSourceRect(bounds)
            lastHint = if (known) Rect(bounds) else null
            // Android keeps the last place until it gets another, and on the way back to the full page that is the
            // right one. Without a copy on the screen (it is paused, or closed) there is no video to cut out.
            if (!known && WebHost.phonePreviewOnly && !PhoneMirror.onScreen) window.decorView.getLocalVisibleRect(bounds)
            if (!bounds.isEmpty) builder.setSourceRectHint(bounds)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setAutoEnterEnabled(
                opensSmallWindow() && !isInPictureInPictureMode
            )
            builder.setSeamlessResizeEnabled(false)
        }
        return builder.build()
    }

    private fun opensSmallWindow(): Boolean = StandardPipPolicy.opens(Features.current.autoPip, watchTabVisible,
        WebHost.snapshot.value.playing, WebHost.isOnWatchPage(), onPhoneScreen(), WebHost.phonePreviewOnly)

    fun updatePip(isWatchTab: Boolean = watchTabVisible) {
        if (Build.VERSION.SDK_INT < 26 || !onPhoneScreen()) return
        watchTabVisible = isWatchTab
        // Once inside PiP, keep the initial 16:9 size request unchanged.
        // Repeated updates from the now-small window can poison the hint.
        if (isInPictureInPictureMode) return
        runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ auto-enter is driven by PiP params; do NOT switch CSS
        // into PiP early if the launcher ultimately declines the transition.
        if (Build.VERSION.SDK_INT in 26..30 && opensSmallWindow()) {
            // The page keeps its layout: Android cuts the video out of it, from the place it is told here.
            // The small window's own layout comes with its size (SMALL_VIEW in aay.js).
            WebHost.leavingToPip()
            runCatching { enterPictureInPictureMode(pipParams()) }
        }
    }

    /** This activity handles uiMode changes rather than being recreated.
     * Update appearance only: never show/hide the bars or touch the player or car window. */
    private fun updatePhoneSystemBarContrast(config: Configuration) {
        if (!onPhoneScreen()) return
        val dark = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val palette = N2K02PlatformPalette.resolve(this, darkTheme = dark)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            // The native header uses surface; the native panel uses background.
            isAppearanceLightStatusBars = android.graphics.Color.luminance(palette.surface) > 0.5f
            isAppearanceLightNavigationBars = android.graphics.Color.luminance(palette.background) > 0.5f
        }
        // Bounded platform palette facts; no wallpaper, theme identity or media data.
        fun rgb(value: Int) = "%06X".format(java.util.Locale.ROOT, value and 0xffffff)
        AppLog.add("UI", "platform palette dark=$dark primary=${rgb(palette.primary)} selected=${rgb(palette.selectedContainer)} surface=${rgb(palette.surface)} background=${rgb(palette.background)}")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // The screen can move between the phone and the car display without being recreated.
        WebHost.setCarScreen(!onPhoneScreen())
        updatePhoneSystemBarContrast(newConfig)
    }

    /** Android 15 and newer say when the move begins. */
    override fun onPictureInPictureUiStateChanged(pipState: android.app.PictureInPictureUiState) {
        super.onPictureInPictureUiStateChanged(pipState)
        if (Build.VERSION.SDK_INT < 35 || !pipState.isTransitioningToPip) return
        // Android says that the move is over before the window has its new size: the buttons stay away until
        // onPictureInPictureModeChanged, or until it is clear that the move was given up.
        shrinking.value = true
        window.decorView.postDelayed({ shrinking.value = false }, 3_000L)
        if (!WebHost.phonePreviewOnly) WebHost.leavingToPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        shrinking.value = false
        floating.value = isInPictureInPictureMode
        floatingSince = android.os.SystemClock.elapsedRealtime()
        closeRepeated = false
        // Car projection or audio retention: the phone PiP shows only a preview/artwork.
        // It must never switch the detached shared page into PiP layout.
        if (WebHost.phonePreviewOnly || previewPip) {
            PhoneMirror.exitFullscreen(this)
            previewPip = isInPictureInPictureMode
            PhoneMirror.waitForFirstPicture(window, isInPictureInPictureMode, lastHint)
            AppLog.add("VIEW", "Phone-only projected preview PiP=$isInPictureInPictureMode")
            MemoryCheckpoint.record(if (isInPictureInPictureMode) "pip-enter" else "pip-exit")
            closeForCar()
            return
        }
        WebHost.noteVisibilityChange()
        WebHost.inPip.value = isInPictureInPictureMode
        AppLog.add("VIEW", "Picture in picture=$isInPictureInPictureMode")
        if (!isInPictureInPictureMode && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            WebHost.setHold(false)
        }
        WebHost.pip(isInPictureInPictureMode)
        WebHost.waitForFirstPicture(window, isInPictureInPictureMode, lastHint)
        WebHost.refreshBackgroundQuality()
    }

    /** The car plays: the small window goes. The app itself stays open behind, as after Home without that window. */
    private fun closeForCar(waitedMs: Long = 0L) {
        window.decorView.removeCallbacks(closeLook)
        if (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode || !WebHost.phonePreviewOnly) return
        closeWaitedMs = waitedMs
        val openMs = StandardPipPolicy.openMs(floating.value, floatingSince, android.os.SystemClock.elapsedRealtime())
        if (!StandardPipPolicy.closes(true, true, WebHost.pageLeftPhone, openMs, waitedMs)) {
            window.decorView.postDelayed(closeLook, StandardPipPolicy.CLOSE_LOOK_MS)
            return
        }
        AppLog.add("VIEW", "Floating window closed: the car plays")
        moveTaskToBack(true)
        // Once more, should Android leave the request out. Then it stays, with the phone's own copy.
        if (!closeRepeated) {
            closeRepeated = true
            window.decorView.postDelayed(closeLook, StandardPipPolicy.CLOSE_AGAIN_MS)
        }
    }
    private var closeWaitedMs = 0L
    private var closeRepeated = false
    private var floatingSince = 0L
    private val closeLook = Runnable { closeForCar(closeWaitedMs + StandardPipPolicy.CLOSE_LOOK_MS) }

    /**
     * The car can come and go while the floating window is open. Android does not call the function above then:
     * the window went on waiting for a page that the car had taken, and stayed black.
     */
    fun carCameOrWent() {
        updatePip()
        closeForCar()
        if (!floating.value || previewPip == WebHost.phonePreviewOnly) return
        previewPip = WebHost.phonePreviewOnly
        AppLog.add("VIEW", "Floating window shows the ${if (previewPip) "phone's copy" else "player"}")
        if (previewPip) return // WebHost.showOnCar took the page out of the window's layout
        WebHost.noteVisibilityChange()
        WebHost.inPip.value = true
        WebHost.pip(true)
        WebHost.refreshBackgroundQuality()
    }
}
