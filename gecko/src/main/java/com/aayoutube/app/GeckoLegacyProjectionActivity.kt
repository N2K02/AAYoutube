package com.aayoutube.app

import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
import kotlinx.coroutines.delay
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoSession

/**
 * Legacy AABrowser CarActivity for Gecko variant.
 * Android Auto owns instantiation; this is NOT a manifest Activity.
 *
 * Uses a SurfaceView to render GeckoDisplay output directly in the
 * CarActivity's own window, with a Compose overlay for transport controls.
 * The same single GeckoSession is reused — its display is acquired here
 * and released on stop.
 *
 * Same-to-same port of the WebView module's [LegacyProjectionActivity].
 */
class GeckoLegacyProjectionActivity : CarActivity(),
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val hostViewModelStore = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = hostViewModelStore

    private val handler = Handler(Looper.getMainLooper())
    private var surfaceView: SurfaceView? = null
    private var geckoDisplay: GeckoDisplay? = null
    private var displayOwner: GeckoSession? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var isActivityDestroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedStateController.performAttach()
        savedStateController.performRestore(savedInstanceState)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED

        Log.i(TAG, "Legacy projection activity created (Gecko)")
        GeckoHost.ensure(this)

        // Prevent restarts on orientation/screen changes
        setIgnoreConfigChanges(0x0400 or 0x0080 or 0x0040 or 0x0020 or 0x0200 or 0x1000)

        val root = FrameLayout(this).apply {
            setViewTreeLifecycleOwner(this@GeckoLegacyProjectionActivity)
            setViewTreeSavedStateRegistryOwner(this@GeckoLegacyProjectionActivity)
            setViewTreeViewModelStoreOwner(this@GeckoLegacyProjectionActivity)
        }

        // SurfaceView for GeckoDisplay rendering
        val sv = SurfaceView(this).also { surfaceView = it }
        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                acquireGeckoDisplay(holder)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                surfaceWidth = width
                surfaceHeight = height
                val gd = geckoDisplay ?: return
                gd.surfaceChanged(
                    GeckoDisplay.SurfaceInfo.Builder(holder.surface)
                        .size(width, height)
                        .build()
                )
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                releaseGeckoDisplay()
            }
        })
        root.addView(sv, FrameLayout.LayoutParams(-1, -1))

        // Compose overlay — transport controls
        val overlay = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@GeckoLegacyProjectionActivity)
            setViewTreeSavedStateRegistryOwner(this@GeckoLegacyProjectionActivity)
            setViewTreeViewModelStoreOwner(this@GeckoLegacyProjectionActivity)
            setContent { AAYoutubeCarTheme { GeckoCarOverlay() } }
        }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        GeckoHost.setCarShown(true)

        Log.i(TAG, "Legacy projection activity started")
    }

    override fun onStop() {
        Log.i(TAG, "Legacy projection activity stopped")
        GeckoHost.setCarShown(false)

        if (!isActivityDestroyed) lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onStop()
    }

    override fun onDestroy() {
        Log.i(TAG, "Legacy projection activity destroyed")
        isActivityDestroyed = true
        releaseGeckoDisplay()
        surfaceView = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        hostViewModelStore.clear()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        savedStateController.performSave(outState)
    }

    // ---- GeckoDisplay management ----------------------------------------

    private fun acquireGeckoDisplay(holder: SurfaceHolder) {
        val session = GeckoHost.session ?: return
        releaseGeckoDisplay()
        val gd = try { session.acquireDisplay() } catch (_: IllegalStateException) {
            Log.w(TAG, "Gecko display already in use; keeping existing playback")
            return
        }
        displayOwner = session
        geckoDisplay = gd
        val surface = holder.surface
        if (surface.isValid) {
            val rect = holder.surfaceFrame
            surfaceWidth = rect.width()
            surfaceHeight = rect.height()
            gd.surfaceChanged(
                GeckoDisplay.SurfaceInfo.Builder(surface)
                    .size(surfaceWidth, surfaceHeight)
                    .build()
            )
            Log.i(TAG, "GeckoDisplay acquired ${surfaceWidth}x${surfaceHeight}")
        }
    }

    private fun releaseGeckoDisplay() {
        val gd = geckoDisplay ?: return
        geckoDisplay = null
        val owner = displayOwner
        displayOwner = null
        try { gd.surfaceDestroyed() } finally { owner?.releaseDisplay(gd) }
        Log.i(TAG, "GeckoDisplay released")
    }

    // ---- Back press -------------------------------------------------------

    override fun onBackPressed() {
        GeckoHost.session?.goBack()
    }

    // ---- Quit -----------------------------------------------------------

    private fun quitFromCar() {
        Log.i(TAG, "Quit from car controls")
        GeckoHost.stopPlayback()
        handler.postDelayed({
            releaseGeckoDisplay()
            GeckoHost.quit()
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 500L)
    }

    // ---- Compose overlay ------------------------------------------------

    @Composable
    private fun GeckoCarOverlay() {
        var controlsVisible by remember { mutableStateOf(true) }
        var controlsVersion by remember { mutableIntStateOf(0) }

        LaunchedEffect(controlsVisible, controlsVersion) {
            if (controlsVisible) {
                delay(5000L)
                controlsVisible = false
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .pointerInput(Unit) {
                    detectTapGestures {
                        controlsVisible = !controlsVisible
                        if (controlsVisible) controlsVersion++
                    }
                }
        ) {
            // Title bar
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .zIndex(20f),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0x80000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = GeckoHost.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                    )
                }
            }

            // Bottom transport controls
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .zIndex(20f),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0x80000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = { GeckoHost.previous(); controlsVersion++ },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(24.dp))
                        }
                        FilledTonalIconButton(
                            onClick = {
                                if (GeckoHost.playing) GeckoHost.pause() else GeckoHost.play()
                                controlsVersion++
                            },
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                if (GeckoHost.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                if (GeckoHost.playing) "Pause" else "Play",
                                Modifier.size(28.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { GeckoHost.next(); controlsVersion++ },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Filled.SkipNext, "Next", Modifier.size(24.dp))
                        }
                        FilledTonalIconButton(
                            onClick = { quitFromCar() },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Rounded.PowerSettingsNew, "Quit", Modifier.size(24.dp))
                        }
                    }
                }
            }

            // Progress bar
            if (GeckoHost.durationMs > 0 && GeckoHost.positionMs >= 0) {
                val fraction = GeckoHost.positionMs.toFloat() /
                    GeckoHost.durationMs.toFloat().coerceAtLeast(1f)
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(fraction)
                        .height(3.dp)
                        .background(Color(0xFFFF0033))
                        .zIndex(25f),
                )
            }
        }
    }

    private companion object {
        const val TAG = "GeckoCar"
    }
}
