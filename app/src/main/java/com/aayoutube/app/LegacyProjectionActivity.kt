package com.aayoutube.app

import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Window
import android.view.View
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView
import com.google.android.gms.car.input.CarEditable
import com.google.android.gms.car.input.CarEditableListener
import com.google.android.gms.car.input.InputManager
import android.view.ViewGroup
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import dev.n2k02.updater.hasPendingUpdate
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.google.android.apps.auto.sdk.CarActivity

/**
 * AABrowser-style CarActivity with Compose view-tree owners, adapted to AAYouTube's
 * single WebView, media session and shared lifecycle. The host supplies the car window.
 * No extra Spotify, local player, weather or multi-tab browser is instantiated.
 */
class LegacyProjectionActivity : CarActivity(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedController.savedStateRegistry

    private var mediaController: CompatMediaConnection? = null
    private var playerContainer: CarFrameLayout? = null
    private val handler = Handler(Looper.getMainLooper())
    private var carStarted = false
    /** Snapshotted at activity creation; never change renderer behavior mid-playback. */
    private var experimentalVideoEnabled = false
    private var experimentalChecks = 0
    private var experimentalRepairs = 0
    /** One retry budget per CarActivity instance, never reset by onResume/rebind. */
    private var experimentalRecoveryStarted = false
    private var carInput: LegacyCarInput? = null
    /** Settings opened from the car rail (same menu and pages as the phone). */
    private val carSettings = SettingsPanelState()
    private var lastWidth = 0
    private var lastHeight = 0
    private val refit = Runnable { WebHost.refitCarViewport() }

    // Android Auto recreates this CarActivity (new Surface, restored state)
    // while the previous instance is still alive. Each instance has its own
    // owner token so the old one's onStop/onDestroy cannot clear the new
    // one's projection, switch the page to background quality or steal the
    // player back into a window that is no longer on the car screen.
    private val carToken = "legacy-projection@" + Integer.toHexString(System.identityHashCode(this))
    private var inactiveLogged = false
    private var carQuitInProgress = false
    // Legacy CarActivity is not an Android Activity; WebHost IPC arrives
    // on the :web main thread; the SDK exposes no regular Activity dispatcher.
    private val carQuitCallback: () -> Unit = { shutdownCarOnlySession() }
    private val rebindWhenActive = Runnable {
        if (!carStarted || !WebHost.isActiveCarHost(carToken)) return@Runnable
        // A fallback instance can have been started while a newer car window
        // owned the player. Restore every active-host responsibility, not only
        // the view: otherwise music/media callbacks remain attached to a
        // stopped instance until another lifecycle event happens.
        WebHost.showOnCar(true, carToken)
        ExperimentalCarVideoMonitor.begin(carToken, experimentalVideoEnabled)
        if (experimentalVideoEnabled) {
            CarWindowPixelProbe.register(carToken) {
                CarWindowPixelProbe.capture(carToken, carWindow(), playerContainer)
            }
            CarVideoPatternProbe.register(carToken)
            CarDirectSurfaceProbe.register(carToken)
        }
        WebHost.onCarQuit = carQuitCallback
        if (WebHost.mode.value != WebHost.PlayerMode.MINI) WebHost.prepareForCarProjection()
        else BrowseHost.resume()
        WebHost.setHold(false)
        WebHost.requestLink = relink
        connectMedia()
        val frame = playerContainer ?: return@Runnable
        if (WebHost.fullscreenView.value == null) bindVideoToCarFrame(frame)
    }
    private val onBecameActive: () -> Unit = {
        handler.removeCallbacks(rebindWhenActive)
        // A host shutting down several instances stops this one shortly after.
        handler.postDelayed(rebindWhenActive, 1_200L)
    }
    private val renderProbe = Runnable {
        if (carStarted && WebHost.isActiveCarHost(carToken)) WebHost.logCarRenderProbe()
    }

    /**
     * AnyAuto-inspired surface resilience, not an AnyAuto/Shizuku renderer.
     * A bounded watchdog checks only the native View hierarchy and display ID.
     * The existing WebHost attachment remains the sole video/decoder owner.
     */
    private val experimentalRecovery = object : Runnable {
        override fun run() {
            if (!experimentalVideoEnabled || !carStarted ||
                !WebHost.isActiveCarHost(carToken) || WebHost.fullscreenView.value != null) return
            val frame = playerContainer
            val player = frame?.getChildAt(0) as? WebView
            val repair = frame != null && ExperimentalCarVideoPolicy.needsRebind(
                enabled = experimentalVideoEnabled,
                activeCarHost = WebHost.isActiveCarHost(carToken),
                frameAttached = frame.isAttachedToWindow,
                frameWidth = frame.width,
                frameHeight = frame.height,
                frameDisplayId = frame.display?.displayId ?: -1,
                playerAttached = player?.isAttachedToWindow == true,
                playerWidth = player?.width ?: 0,
                playerHeight = player?.height ?: 0,
                playerDisplayId = player?.display?.displayId ?: -1,
            )
            experimentalChecks++
            var status = when {
                frame == null || !frame.isAttachedToWindow -> "Waiting for car surface"
                frame.width <= 0 || frame.height <= 0 -> "Waiting for usable viewport"
                !repair -> "Healthy WebView geometry"
                else -> "WebView rebind requested"
            }
            if (repair && frame != null) {
                if (experimentalRepairs >= ExperimentalCarVideoPolicy.MAX_REBINDS) {
                    status = "Fallback: rebind budget exhausted"
                    experimentalVideoEnabled = false
                    CarWindowPixelProbe.unregister(carToken)
                    CarVideoPatternProbe.unregister(carToken)
                    CarDirectSurfaceProbe.unregister(carToken)
                    ExperimentalCarVideoMonitor.fallback(carToken, "rebind budget exhausted")
                } else {
                    experimentalRepairs++
                    runCatching {
                        // Reuses the existing WebHost/window, never makes a second player.
                        bindVideoToCarFrame(frame)
                        WebHost.refitCarViewport()
                    }.onFailure {
                        status = "Fallback: rebind failed"
                        experimentalVideoEnabled = false
                        CarWindowPixelProbe.unregister(carToken)
                        CarVideoPatternProbe.unregister(carToken)
                        CarDirectSurfaceProbe.unregister(carToken)
                        ExperimentalCarVideoMonitor.fallback(carToken,
                            "rebind failed (" + it.javaClass.simpleName + ")")
                    }
                }
            }
            val visible = android.graphics.Rect()
            // Host insets may clip the projected View. Local coordinates let
            // the 16:9 diagnostic fit use the same origin as frame.width/height.
            if (frame != null && !frame.getLocalVisibleRect(visible)) visible.setEmpty()
            ExperimentalCarVideoMonitor.check(
                owner = carToken,
                state = status,
                checks = experimentalChecks,
                repairs = experimentalRepairs,
                displayId = frame?.display?.displayId ?: -1,
                frameWidth = frame?.width ?: 0,
                frameHeight = frame?.height ?: 0,
                playerWidth = player?.width ?: 0,
                playerHeight = player?.height ?: 0,
                visibleArea = CarVideoBounds(
                    visible.left, visible.top, visible.width(), visible.height()
                ),
            )
            if (experimentalVideoEnabled &&
                experimentalChecks < ExperimentalCarVideoPolicy.MAX_CHECKS) {
                handler.postDelayed(this, ExperimentalCarVideoPolicy.CHECK_DELAY_MS)
            } else {
                AppLog.add("CAR", "Experimental video: checks finished; legacy projection intact")
            }
        }
    }

    private fun scheduleExperimentalRecovery() {
        if (!experimentalVideoEnabled || !carStarted ||
            !WebHost.isActiveCarHost(carToken) || experimentalRecoveryStarted) return
        val frame = playerContainer
        if (frame?.isAttachedToWindow != true || frame.display == null) return
        // Only a newly created car activity can start a fresh retry budget.
        // Repeated onResume, WebView rebinding and surface callbacks cannot.
        experimentalRecoveryStarted = true
        handler.removeCallbacks(experimentalRecovery)
        handler.postDelayed(experimentalRecovery, ExperimentalCarVideoPolicy.CHECK_DELAY_MS)
    }

    /** Frames decoded vs. painted, over the first seconds of a car bind. */
    private fun scheduleRenderProbes() {
        handler.removeCallbacks(renderProbe)
        longArrayOf(2_000L, 6_000L, 12_000L).forEach { handler.postDelayed(renderProbe, it) }
    }

    // CarActivity uses a virtual display; Activity/application context can
    // still resolve default display 0 even when its ViewRoot uses display 323.
    private fun projectionContext(fallback: android.content.Context, frame: View? = null):
        android.content.Context {
        val display = frame?.display ?: carWindow()?.decorView?.display ?: return fallback
        return runCatching {
            android.view.ContextThemeWrapper(
                fallback.createDisplayContext(display), R.style.Theme_AAYoutube
            )
        }.getOrElse {
            AppLog.add("CAR", "Projection display context failed: " + it.javaClass.simpleName)
            fallback
        }
    }

    private fun bindVideoToCarFrame(frame: CarFrameLayout) {
        // AndroidView.factory runs before the ViewRoot is attached. Do not
        // create Chromium on phone display 0 and then immediately transfer its
        // GPU surface to Android Auto display 420.
        if (!frame.isAttachedToWindow || frame.display == null) return
        if (!WebHost.isActiveCarHost(carToken)) {
            if (!inactiveLogged) AppLog.add("CAR", "Inactive car host " + carToken +
                " keeps its hands off the player owned by " + (WebHost.activeCarHost.value ?: "none"))
            inactiveLogged = true
            return
        }
        inactiveLogged = false
        // Never move a live renderer into a replacement car window: it decodes
        // and plays audio but paints black. A different window gets a new one.
        frame.onSwipeDown = {
            if (WebHost.isActiveCarHost(carToken) &&
                WebHost.mode.value == WebHost.PlayerMode.FULL && WebHost.isOnWatchPage()) {
                AppLog.add("CAR", "Swipe down on video: mini player")
                carVideoToMini("Swipe")
            }
        }
        frame.onVideoTap = {
            if (WebHost.isActiveCarHost(carToken) &&
                WebHost.mode.value == WebHost.PlayerMode.FULL && WebHost.isOnWatchPage()) {
                WebHost.showCarControls()
            }
        }
        frame.onObservedGesture = if (experimentalVideoEnabled)
            ({ gesture: CarVideoGesture ->
                AppLog.add("CAR", "Experimental passive car gesture=" + gesture.name)
            }) else null
        val player = WebHost.attachToCarWindow(projectionContext(frame.context, frame), frame) {
            if (carStarted && WebHost.isActiveCarHost(carToken)) bindVideoToCarFrame(frame)
        }
        if (frame.childCount != 1 || frame.getChildAt(0) !== player) {
            frame.removeAllViews()
            frame.addView(player, FrameLayout.LayoutParams(-1, -1))
            // Never grant focus to Chromium as a side effect of opening
            // the video. WebView focus was opening Android Auto's keyboard
            // immediately, followed by the host stopping the projection.
            frame.isFocusableInTouchMode = true
            frame.requestFocus()
            scheduleRenderProbes()
        }
        val display = frame.display?.displayId ?: -1
        val childDisplay = player.display?.displayId ?: -1
        AppLog.add("CAR", "Projection root display=" + display +
            " player display=" + childDisplay +
            " size=" + frame.width + "x" + frame.height)
        CarPhonePreview.bind(carToken, carWindow(), frame)
        carInput?.bind(player)
    }
    private val relink: () -> Unit = { handler.post { if (carStarted) connectMedia() } }

    override fun onCreate(bundle: Bundle?) {
        // Upstream AABrowser applies the window theme before CarActivity
        // initialization. Log BEFORE super to diagnose failing car launches.
        AppLog.add("CAR", "Video CarActivity launching")
        setTheme(R.style.Theme_AAYoutube)
        super.onCreate(bundle)
        // Retry optional updater initialization if process startup could not create it.
        LiveUpdater.init(this)
        // The new car connection wins: stop any phone-only test display before
        // Android Auto claims the live video host.
        CarVirtualDisplayProbe.cancel()
        experimentalVideoEnabled = Features.current.experimentalVideo
        AppLog.add("CAR", "Experimental video at connection=" + experimentalVideoEnabled)
        CarMode.resetToCarScreen(this)
        savedController.performRestore(bundle)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        AppLog.add("CAR", "Legacy AABrowser projection activity created")
        // As AABrowser: keep a foreground service for as long as the car screen exists.
        PlaybackService.carAttached(this, true)
        // Projection must own the page before Compose creates/loads its WebView.
        // Otherwise ensureWeb() can briefly initialize in phone/background mode.
        // The newest car activity instance is the one Android Auto shows.
        val wasAlreadyProjected = WebHost.carShown
        WebHost.claimCarHost(carToken, onBecameActive)
        ExperimentalCarVideoMonitor.begin(carToken, experimentalVideoEnabled)
        WebHost.onCarQuit = carQuitCallback
        WebHost.showOnCar(true, carToken)
        // Preserve a car mini-player across host window replacement.
        if (!wasAlreadyProjected || WebHost.mode.value != WebHost.PlayerMode.MINI)
            WebHost.prepareForCarProjection()
        // Immediately transfer the web-process callback; an old activity
        // can stop before this new instance reaches onStart.
        WebHost.requestLink = relink

        val compose = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@LegacyProjectionActivity)
            setViewTreeViewModelStoreOwner(this@LegacyProjectionActivity)
            setViewTreeSavedStateRegistryOwner(this@LegacyProjectionActivity)
            setContent { AAYoutubeCarTheme { LegacyProjectionScreen() } }
        }
        setContentView(compose)
        // Legacy CarActivity owns a separate window; configure its actual decor tree.
        carWindow()?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        updateCarWindow()
        // As in upstream MainCarActivity, avoid destroying the projected WebView
        // for transient automotive display configuration changes.
        runCatching {
            javaClass.getMethod("setIgnoreConfigChanges", Int::class.javaPrimitiveType)
                .invoke(this, 0xFFFF)
        }
        configureLegacyCarInput()
    }

    /**
     * AABrowser's legacy SDK exposes its car input manager under different method
     * names in different archived builds. Resolve it without binding to an
     * unstable obfuscated API; native WebView touch remains the fallback.
     */
    private fun findCarInputManager(): Any? {
        var type: Class<*>? = javaClass
        while (type != null && type != Any::class.java) {
            val found = type.declaredMethods.firstOrNull { method ->
                method.parameterCount == 0 &&
                    method.returnType.name.endsWith(".input.InputManager")
            }
            if (found != null) {
                val value = runCatching {
                    found.isAccessible = true
                    found.invoke(this)
                }.getOrNull()
                if (value != null) return value
            }
            type = type.superclass
        }
        // Some SDK revisions expose a named public getter rather than a typed
        // no-argument method in the superclass.
        val named = runCatching {
            javaClass.getMethod("getInputManager").invoke(this) as? InputManager
        }.getOrNull()
        if (named != null) return named
        return CarActivity::class.java.declaredMethods.firstNotNullOfOrNull { method ->
            if (method.parameterCount != 0 || !method.name.contains("Input", ignoreCase = true)) null
            else runCatching {
                method.isAccessible = true
                method.invoke(this)
            }.getOrNull()?.takeIf { it.javaClass.name.contains("InputManager") }
        }
    }

    private fun configureLegacyCarInput() {
        val input = findCarInputManager() as? InputManager
        carInput?.stop()
        carInput = input?.let { LegacyCarInput(it) }
        AppLog.add("CAR", if (input == null) {
            "Legacy input manager unavailable; retaining WebView touch input"
        } else {
            "Legacy car input manager detected: " + input.javaClass.simpleName
        })
    }

    /** Match AABrowser's legacy CarActivity window handling, not the phone window. */
    private fun carWindow(): Window? = runCatching {
        javaClass.getMethod("c").invoke(this) as? Window
    }.getOrNull()

    private fun updateCarWindow() {
        runCatching {
            val window = carWindow() ?: return
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }.onFailure { AppLog.add("CAR", "Car window insets unavailable: " + it.javaClass.simpleName) }
    }

    /** One shared player, matching AABrowser's projected Compose screen technique. */
    @Composable
    private fun LegacyProjectionScreen() {
        val version by WebHost.webVersion.collectAsState()
        val mode by WebHost.mode.collectAsState()
        val browsing by BrowseHost.created.collectAsState()
        val browseRevision by BrowseHost.revision.collectAsState()
        val mini = mode == WebHost.PlayerMode.MINI
        val carWatchPage by WebHost.carPage.collectAsState()
        val full by WebHost.fullscreenView.collectAsState()
        val activeHost by WebHost.activeCarHost.collectAsState()
        val carTestPattern by CarVideoPatternProbe.state.collectAsState()
        val directSurface by CarDirectSurfaceProbe.state.collectAsState()
        val playing by WebHost.snapshot.collectAsState()
        val selectedWatchVideoId by WebHost.selectedWatchVideoId.collectAsState()
        val flags by Features.state.collectAsState()
        LaunchedEffect(carTestPattern.visible, playing.playing, activeHost) {
            if (carTestPattern.visible && playing.playing && activeHost == carToken) {
                CarVideoPatternProbe.stopForPlayback(carToken)
            }
        }
        LaunchedEffect(directSurface.visible, playing.playing, activeHost) {
            if (directSurface.visible && playing.playing && activeHost == carToken) {
                CarDirectSurfaceProbe.stopForPlayback(carToken)
            }
        }
        // The static bars must be drawn before PixelCopy reads the same window.
        // This samples ONLY the synthetic test, and never runs while playing.
        LaunchedEffect(carTestPattern.visible, carTestPattern.testId, activeHost) {
            if (carTestPattern.visible && activeHost == carToken &&
                experimentalVideoEnabled) {
                delay(450L)
                if (CarVideoPatternProbe.state.value.visible &&
                    CarVideoPatternProbe.state.value.testId == carTestPattern.testId &&
                    WebHost.isActiveCarHost(carToken) && !WebHost.snapshot.value.playing) {
                    CarVideoPatternReadback.capture(
                        carToken, carTestPattern.testId, carWindow())
                }
            }
        }
        var controlsVisible by remember { mutableStateOf(true) }
        var controlsVersion by remember { mutableIntStateOf(0) }
        LaunchedEffect(controlsVisible, controlsVersion, flags.topMenuTimeoutSeconds) {
            val timeout = TopMenuPolicy.timeoutMillis(flags.topMenuTimeoutSeconds)
            if (controlsVisible && timeout != null) {
                delay(timeout)
                controlsVisible = false
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black)
                .revealControlsOnTouch { controlsVisible = true; controlsVersion++ }
        ) {
            // Allow the mini player behind either side rail. The rail is always on
            // top (z-index 20), regardless of car controls side or playback mode.
            val density = LocalDensity.current
            val miniPrefs = remember { getSharedPreferences("car_mini", android.content.Context.MODE_PRIVATE) }
            var miniX by remember { mutableStateOf(miniPrefs.getFloat("x", 1f).coerceIn(0f, 1f)) }
            var miniY by remember { mutableStateOf(miniPrefs.getFloat("y", 1f).coerceIn(0f, 1f)) }
            // Landscape car screens (the usual Android Auto shape) get the top-centre pill.
            val carLandscape = ControlsSidePolicy.isLandscape(maxWidth.value, maxHeight.value)
            val (railAlign, railDrag) = rememberEdgeDrag(
                left = flags.controlsOnLeft, landscape = carLandscape,
                containerPx = with(LocalDensity.current) { (if (carLandscape) maxWidth else maxHeight).toPx() },
                onActivity = { controlsVisible = true; controlsVersion++ },
            )
            val miniWidth = minOf(240.dp, (maxWidth - 24.dp) * 0.8f)
            val miniHeight = miniWidth * (9f / 16f)
            // Only the actual controls rail intercepts touches. The video can be
            // dragged to every screen edge, including behind either rail.
            val minX = 0f
            val minY = 0f
            val maxX = with(density) { (maxWidth - miniWidth).toPx() }.coerceAtLeast(minX)
            val maxY = with(density) { (maxHeight - miniHeight).toPx() }.coerceAtLeast(minY)
            val playerX = minX + (maxX - minX) * miniX
            val playerY = minY + (maxY - minY) * miniY
            val miniVideoModifier = Modifier.offset {
                IntOffset(playerX.roundToInt(), playerY.roundToInt())
            }.size(miniWidth, miniHeight).pointerInput(maxX, maxY) {
                detectDragGestures(onDragEnd = {
                    miniPrefs.edit().putFloat("x", miniX).putFloat("y", miniY).apply()
                }) { change, drag ->
                    change.consume()
                    miniX = (miniX + drag.x / (maxX - minX).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    miniY = (miniY + drag.y / (maxY - minY).coerceAtLeast(1f)).coerceIn(0f, 1f)
                }
            }
            // Show YouTube Home in a second, muted WebView while keeping the active player.
            if (mini && browsing) key(browseRevision) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FrameLayout(ctx).also { frame ->
                            val browse = BrowseHost.attach(projectionContext(ctx, frame))
                            frame.addView(browse, FrameLayout.LayoutParams(-1, -1))
                            carInput?.bind(browse)
                        }
                    },
                    onRelease = { BrowseHost.detach(it) },
                )
            }
            key(version) {
                AndroidView(
                    modifier = if (mini) miniVideoModifier else Modifier.fillMaxSize(),
                    factory = { context ->
                        CarFrameLayout(context).also { frame ->
                            playerContainer = frame
                            frame.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                                override fun onViewAttachedToWindow(v: View) {
                                    AppLog.add("CAR", "Car frame attached display=" +
                                        (frame.display?.displayId ?: -1))
                                    if (playerContainer === frame) {
                                        bindVideoToCarFrame(frame)
                                        scheduleExperimentalRecovery()
                                    }
                                }
                                override fun onViewDetachedFromWindow(v: View) {
                                    AppLog.add("CAR", "Car frame detached")
                                }
                            })
                            frame.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                                val width = right - left
                                val height = bottom - top
                                if (width > 0 && height > 0 && (width != lastWidth || height != lastHeight)) {
                                    lastWidth = width
                                    lastHeight = height
                                    AppLog.add("CAR", "Projection viewport=" + width + "x" + height)
                                    handler.post {
                                        if (playerContainer === frame) bindVideoToCarFrame(frame)
                                    }
                                    handler.removeCallbacks(refit)
                                    handler.postDelayed(refit, 180L)
                                    scheduleRenderProbes()
                                }
                            }
                            // First WebView creation belongs in onViewAttachedToWindow,
                            // when Android Auto's virtual display is known.
                        }
                    },
                    update = { frame ->
                        if (WebHost.fullscreenView.value == null) bindVideoToCarFrame(frame)
                    },
                    onRelease = { frame ->
                        frame.onSwipeDown = null
                        frame.onVideoTap = null
                        frame.onObservedGesture = null
                        WebHost.detach(frame)
                        if (playerContainer === frame) playerContainer = null
                    },
                )
            }
            // Same mini player as the phone: play/pause top left, close top right,
            // red progress line at the bottom; tap to expand, drag to move.
            if (mini) {
                val fraction = if (playing.durMs > 0)
                    (playing.posMs.toFloat() / playing.durMs).coerceIn(0f, 1f) else 0f
                Box(
                    miniVideoModifier.pointerInput(Unit) {
                        detectTapGestures(onTap = { WebHost.expandPlayer(); BrowseHost.pause() })
                    },
                ) {
                    androidx.compose.material3.FilledTonalIconButton(
                        onClick = { WebHost.cmd(if (playing.playing) "pause" else "play") },
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(40.dp),
                    ) {
                        androidx.compose.material3.Icon(
                            if (playing.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing.playing) "Pause" else "Play",
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    androidx.compose.material3.FilledTonalIconButton(
                        onClick = { WebHost.closePlayer() },
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(40.dp),
                    ) {
                        androidx.compose.material3.Icon(Icons.Filled.Close, contentDescription = "Close",
                            modifier = Modifier.size(22.dp))
                    }
                    Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(3.dp)
                            .background(Color(0xFFFF0033)),
                    )
                }
            }
            val fullscreenView = full
            // An inactive (being replaced) car window must not take the
            // fullscreen video view away from the window on the car screen.
            if (fullscreenView != null && activeHost == carToken) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        CarFrameLayout(context).also { frame ->
                            (fullscreenView.parent as? ViewGroup)?.removeView(fullscreenView)
                            frame.addView(fullscreenView, FrameLayout.LayoutParams(-1, -1))
                        }
                    },
                    onRelease = { it.removeAllViews() },
                )
            }
            // Same small floating rail as the phone, on the configured side.
            // Android Auto is landscape: a side rail never covers YouTube's
            // own top or bottom menus. Any touch shows it again.
            // A paused-only, explicit diagnostic: the temporary bars are
            // drawn by the same Compose car window. Chromium is never moved.
            if (carTestPattern.visible && carTestPattern.owner == carToken &&
                activeHost == carToken && experimentalVideoEnabled) {
                Box(Modifier.fillMaxSize().zIndex(40f)) {
                    CarVideoPatternView()
                }
            }
            // A distinct, short-lived SurfaceView draws synthetic motion, not
            // duplicated Chromium video. onRelease reliably retires its thread.
            if (directSurface.visible && directSurface.owner == carToken &&
                activeHost == carToken && experimentalVideoEnabled &&
                !playing.playing) {
                key(directSurface.runId) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize().zIndex(45f),
                        factory = { ctx ->
                            CarDirectSurfaceView(
                                projectionContext(ctx, playerContainer),
                                carToken,
                                directSurface.runId,
                            )
                        },
                        onRelease = { it.stopRendering() },
                    )
                }
            }
            CarMapCard(carToken, Modifier.zIndex(15f))
            if (carSettings.open) CarSettingsPanel(carSettings, Modifier.zIndex(30f))
            AnimatedVisibility(
                visible = controlsVisible && !carSettings.open,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(railAlign)
                    .padding(
                        horizontal = if (carLandscape) 0.dp else 12.dp,
                        vertical = if (carLandscape) 12.dp else 0.dp,
                    ).then(railDrag).zIndex(20f),
            ) {
                val fitShown = VideoFitPolicy.buttonShown(filled = !mini && !carWatchPage, playing = playing.playing)
                val mapButton = rememberMapButton()
                val updateStatus = LiveUpdater.controllerOrNull?.status?.collectAsState()?.value
                FloatingVideoBar(
                    playing = playing.playing,
                    playbackId = playing.id,
                    transportReady = OverlayTransportPolicy.ready(
                        playing.id, selectedWatchVideoId, playing.buffering, playing.ended
                    ) && mode == WebHost.PlayerMode.FULL,
                    car = true,
                    vertical = ControlsSidePolicy.vertical(carLandscape),
                    onBack = { carBackToMini(); controlsVersion++ },
                    onHome = { carHomeToMini(); controlsVersion++ },
                    onPlayPause = {
                        WebHost.cmd(if (playing.playing) "pause" else "play")
                        controlsVersion++
                    },
                    onPrevious = { WebHost.cmd("prev"); controlsVersion++ },
                    onNext = { WebHost.cmd("next"); controlsVersion++ },
                    // Landscape pill: size the icons so every button, Settings included, fits.
                    availableWidth = if (carLandscape) maxWidth else null,
                    extraCount = (if (fitShown) 3 else 2) + (if (mapButton) 1 else 0),
                ) { size ->
                    if (mapButton) MapButton(size) { controlsVersion++ }
                    if (fitShown)
                        BarIcon(Icons.Filled.AspectRatio, VideoFitPolicy.label(flags.videoFit), size,
                            onClick = {
                                Features.update { it.copy(videoFit = VideoFitPolicy.next(it.videoFit)) }
                                controlsVersion++
                            })
                    Box(Modifier.size(size.button), contentAlignment = Alignment.Center) {
                        BarIcon(Icons.Filled.Settings, "Settings", size,
                            onClick = { carSettings.openMenu(); controlsVersion++ })
                        if (updateStatus?.hasPendingUpdate() == true)
                            androidx.compose.material3.Badge(Modifier.align(Alignment.TopEnd).padding(2.dp))
                    }
                    BarIcon(
                        Icons.Rounded.PowerSettingsNew,
                        "Quit AAYoutube", size,
                        onClick = { quitFromCar() },
                    )
                }
            }
        }
    }

    /** Car-only navigation: preserve the playing WebView while showing YouTube Home. */
    private fun carVideoToMini(action: String): Boolean {
        if (!WebHost.isActiveCarHost(carToken)) {
            AppLog.add("CAR", "$action ignored: inactive projection host")
            return false
        }
        if (WebHost.mode.value == WebHost.PlayerMode.MINI) {
            BrowseHost.navigate(WebHost.home())
            AppLog.add("CAR", "$action: browse Home with mini player")
            return true
        }
        if (WebHost.fullscreenView.value != null) {
            AppLog.add("CAR", "$action: exit native fullscreen before mini transition")
            WebHost.exitFullscreen()
            // Chromium's custom-view callback must finish before shrinking the renderer.
            handler.post {
                if (WebHost.isActiveCarHost(carToken)) finishCarMiniTransition(action)
            }
            return true
        }
        return finishCarMiniTransition(action)
    }

    private fun finishCarMiniTransition(action: String): Boolean {
        if (!WebHost.isActiveCarHost(carToken)) return false
        if (WebHost.mode.value == WebHost.PlayerMode.MINI) {
            BrowseHost.navigate(WebHost.home())
            return true
        }
        if (!WebHost.isOnWatchPage()) {
            AppLog.add("CAR", "$action: no watch page; navigate Home")
            WebHost.openUrl(WebHost.home())
            return true
        }
        WebHost.enterMini()
        val succeeded = WebHost.mode.value == WebHost.PlayerMode.MINI
        AppLog.add("CAR", "$action: mini transition success=$succeeded")
        if (succeeded) {
            BrowseHost.resume()
            BrowseHost.navigate(WebHost.home())
        }
        return succeeded
    }

    private fun carBackToMini(): Boolean {
        // Settings open on the car: Back walks its pages first.
        if (carSettings.back()) return true
        if (!WebHost.isActiveCarHost(carToken)) return false
        if (WebHost.mode.value == WebHost.PlayerMode.MINI) {
            if (!BrowseHost.goBack()) AppLog.add("CAR", "Back: already on browse Home")
            return true
        }
        return carVideoToMini("Back")
    }

    private fun carHomeToMini() {
        carVideoToMini("Home")
    }

    @Deprecated("Use car host Back dispatcher when available")
    override fun onBackPressed() {
        if (!carBackToMini()) super.onBackPressed()
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && carBackToMini()) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        AppLog.add("CAR", "Video projection onStart")
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        carStarted = true
        configureLegacyCarInput()
        val registered = WebHost.resumeCarHost(carToken, onBecameActive)
        if (!registered || !WebHost.isActiveCarHost(carToken)) return
        ExperimentalCarVideoMonitor.begin(carToken, experimentalVideoEnabled)
        if (experimentalVideoEnabled) {
            CarWindowPixelProbe.register(carToken) {
                CarWindowPixelProbe.capture(carToken, carWindow(), playerContainer)
            }
            CarVideoPatternProbe.register(carToken)
            CarDirectSurfaceProbe.register(carToken)
        }
        WebHost.showOnCar(true, carToken)
        if (WebHost.mode.value != WebHost.PlayerMode.MINI) WebHost.prepareForCarProjection()
        else BrowseHost.resume()
        WebHost.setHold(false)
        WebHost.requestLink = relink
        connectMedia()
        attachIfNeeded()
        scheduleExperimentalRecovery()
    }

    override fun onResume() {
        super.onResume()
        AppLog.add("CAR", "Video projection onResume")
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        if (WebHost.isActiveCarHost(carToken)) WebHost.setHold(false)
        updateCarWindow()
        attachIfNeeded()
        handler.removeCallbacks(refit)
        handler.postDelayed(refit, 180L)
        scheduleRenderProbes()
        scheduleExperimentalRecovery()
    }

    private fun attachIfNeeded() {
        playerContainer?.let { frame ->
            if (WebHost.fullscreenView.value == null) bindVideoToCarFrame(frame)
        }
    }

    /**
     * Same Quit as the phone: the media process stops playback, its session and
     * notification, then tells the :web process to pause and release the
     * WebViews. The intent is a fallback while MediaBrowser is reconnecting.
     */
    private fun quitFromCar() {
        AppLog.add("CAR", "Quit from car controls")
        mediaController?.command(Commands.EXIT)
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                this, android.content.Intent(this, PlaybackService::class.java)
                    .setAction(PlaybackService.ACTION_QUIT)
            )
        }.onFailure { AppLog.add("CAR", "Quit intent failed: " + it.javaClass.simpleName) }
        // As on the phone, Quit must still succeed if the media process
        // cannot connect, e.g. car-only launch without an existing session.
        handler.postDelayed({
            if (carStarted && WebHost.isActiveCarHost(carToken) &&
                !carQuitInProgress) shutdownCarOnlySession()
        }, 1_800L)
    }

    private fun shutdownCarOnlySession() {
        if (carQuitInProgress) return
        carQuitInProgress = true
        if (WebHost.onCarQuit === carQuitCallback) WebHost.onCarQuit = null
        if (WebHost.requestLink === relink) WebHost.requestLink = null
        mediaController?.disconnect()
        mediaController = null
        WebHost.cmd("pause")
        BrowseHost.release()
        WebHost.release()
        // CarActivity has no finish(). The :web process owns the projection
        // window, so its explicit shutdown ends the car-only session.
        // onStop cancels the car handler, so use a separate shutdown handler.
        Handler(Looper.getMainLooper()).postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 500L)
    }

    /** The native media process remains the sole owner of Android Auto media commands. */
    private fun connectMedia() {
        if (!carStarted || mediaController != null) return
        mediaController = CompatMediaConnection(this) {
            it.transportControls.sendCustomAction(Commands.HELLO, Bundle.EMPTY)
        }.also { it.connect() }
    }
    override fun onPause() {
        AppLog.add("CAR", "Video projection onPause")
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        // Do not pause YouTube: a temporary car window focus loss must preserve audio.
        super.onPause()
    }

    override fun onStop() {
        CarPhonePreview.unbind(carToken)
        AppLog.add("CAR", "Video projection onStop; frameAttached=" +
            (playerContainer?.isAttachedToWindow ?: false))
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        carStarted = false
        handler.removeCallbacksAndMessages(null)
        CarWindowPixelProbe.unregister(carToken)
        CarVideoPatternProbe.unregister(carToken)
        CarDirectSurfaceProbe.unregister(carToken)
        ExperimentalCarVideoMonitor.end(carToken)
        lastWidth = 0
        lastHeight = 0
        carInput?.stop()
        carInput = null
        // Only this instance's ownership ends here. A newer car window keeps
        // the player, its car layout and its foreground video quality.
        WebHost.releaseCarHost(carToken)
        if (WebHost.onCarQuit === carQuitCallback) WebHost.onCarQuit = null
        playerContainer?.let { WebHost.detach(it) }
        WebHost.showOnCar(false, carToken)
        if (WebHost.requestLink === relink) {
            WebHost.requestLink = null
            MainActivity.restorePhoneLink()
        }
        mediaController?.disconnect()
        mediaController = null
        // A still-running phone Compose window can reclaim the existing WebView
        // (no-op while another car window is still projecting it).
        WebHost.requestReattachment()
        super.onStop()
    }

    override fun onDestroy() {
        CarPhonePreview.unbind(carToken)
        AppLog.add("CAR", "Video projection onDestroy")
        // Only when no newer car window has taken over.
        if (!WebHost.carShown || WebHost.isActiveCarHost(carToken)) PlaybackService.carAttached(this, false)
        CarWindowPixelProbe.unregister(carToken)
        CarVideoPatternProbe.unregister(carToken)
        CarDirectSurfaceProbe.unregister(carToken)
        ExperimentalCarVideoMonitor.end(carToken)
        carStarted = false
        if (WebHost.requestLink === relink) {
            WebHost.requestLink = null
            MainActivity.restorePhoneLink()
        }
        handler.removeCallbacksAndMessages(null)
        WebHost.releaseCarHost(carToken)
        if (WebHost.onCarQuit === carQuitCallback) WebHost.onCarQuit = null
        WebHost.showOnCar(false, carToken)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        carInput?.stop()
        carInput = null
        playerContainer?.let { WebHost.detach(it) }
        playerContainer = null
        mediaController?.disconnect()
        mediaController = null
        WebHost.requestReattachment()
        super.onDestroy()
    }
}

/**
 * Android Auto input is NOT the same as WebView/window focus.
 *
 * On the head unit a playback-only WebView receives focus when opened.
 * Calling InputManager.startInput on that event opens the car keyboard and
 * causes some projection hosts to stop the video activity. AABrowser only
 * starts car input after an explicit user selection. Do the same here:
 * the user must TAP an actual HTML text field before starting car input.
 */
private class LegacyCarInput(private val manager: InputManager) : CarEditable {
    private var target: WebView? = null
    private var active = false

    private val bound = java.util.WeakHashMap<WebView, Boolean>()
    private var tapEpoch = 0

    fun bind(web: WebView) {
        if (owners[web] === this) return
        owners[web] = this
        bound[web] = true
        // A search button can create/focus its input asynchronously.
        web.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val epoch = ++tapEpoch
                for (delay in listOf(120L, 350L, 700L, 1200L)) {
                    web.postDelayed({
                        if (epoch == tapEpoch && owners[web] === this && web.isAttachedToWindow) {
                            web.evaluateJavascript(EDITABLE_FOCUS_SCRIPT) { result ->
                                if (epoch != tapEpoch || owners[web] !== this || !web.isAttachedToWindow)
                                    return@evaluateJavascript
                                if (result == "true") {
                                    if (target !== web) { stopInputOnly(); target = web }
                                    start()
                                } else if (delay == 1200L) stopInputOnly()
                            }
                        }
                    }, delay)
                }
            }
            false
        }
        AppLog.add("CAR", "Car input bound; keyboard idle until text field tapped")
    }

    private fun start() {
        if (active) return
        AppLog.add("CAR", "Explicit editable tap: requesting car keyboard")
        // The car root initially owns focus to avoid opening a keyboard on
        // video launch. Transfer focus only after a real HTML editable tap.
        target?.requestFocus()
        runCatching {
            manager.startInput(this)
            active = true
        }.onFailure { AppLog.add("CAR", "Car keyboard failed: " + it.javaClass.simpleName) }
    }

    private fun stopInputOnly() {
        if (!active) return
        active = false
        runCatching { manager.stopInput() }
    }

    fun stop() {
        stopInputOnly()
        // An old car instance stopping after a newer one bound the same
        // WebView must not remove the newer instance's touch listener.
        tapEpoch++
        bound.keys.toList().forEach { web ->
            if (owners[web] === this) {
                web.setOnTouchListener(null)
                owners.remove(web)
            }
        }
        bound.clear()
        target = null
    }

    companion object {
        private val owners = java.util.WeakHashMap<WebView, LegacyCarInput>()
        // Traverse YouTube's shadow roots; autofocus on a video is excluded.
        // This is evaluated only after ACTION_UP, never on window/view focus.
        private val EDITABLE_FOCUS_SCRIPT = """
            (function () {
              var e = document.activeElement;
              while (e && e.shadowRoot && e.shadowRoot.activeElement)
                e = e.shadowRoot.activeElement;
              if (!e) return false;
              var tag = (e.tagName || '').toLowerCase();
              if (tag === 'textarea' || e.isContentEditable) return true;
              if (tag !== 'input') return false;
              var type = (e.type || 'text').toLowerCase();
              return !/^(button|submit|reset|checkbox|radio|hidden|file|range|color|image)$/.test(type);
            })()
        """.trimIndent()
    }

    override fun onCreateInputConnection(editorInfo: EditorInfo?): InputConnection? {
        val web = target ?: return null
        // Chromium owns text editing. A generic BaseInputConnection consumes car
        // keyboard characters without forwarding them to the focused HTML field.
        if (!web.hasFocus()) web.requestFocus()
        web.onCheckIsTextEditor()
        val connection = web.onCreateInputConnection(editorInfo)
        editorInfo?.apply {
            if (inputType == EditorInfo.TYPE_NULL) inputType =
                EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_NORMAL
            imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
        }
        if (connection == null) {
            AppLog.add("CAR", "Search input: Chromium input connection unavailable")
        } else {
            AppLog.add("CAR", "Search input: Chromium input connection ready")
        }
        return connection
    }

    override fun setCarEditableListener(carEditableListener: CarEditableListener?) = Unit
    override fun setInputEnabled(enabled: Boolean) = Unit
}
