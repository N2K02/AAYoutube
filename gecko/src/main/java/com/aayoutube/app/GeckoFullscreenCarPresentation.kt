package com.aayoutube.app

import android.app.Presentation
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import kotlinx.coroutines.delay

/**
 * A [Presentation] that runs inside a [android.hardware.display.VirtualDisplay] created by
 * [GeckoFullscreenCarService]. It renders the Gecko engine's output (via [GeckoDisplay])
 * onto the Android Auto head-unit's display surface.
 *
 * Also hosts a Compose overlay UI with transport controls matching the WebView module's
 * FullscreenCarPresentation overlay.
 *
 * Same-to-same port of the WebView module's [FullscreenCarPresentation].
 */
internal class GeckoFullscreenCarPresentation(
    private val context: Context,
    display: Display,
    private val carToken: String,
    private val onQuit: () -> Unit = {},
) : Presentation(context, display),
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val hostViewModelStore = ViewModelStore()
    private var contentRoot: View? = null
    private var surfaceView: SurfaceView? = null
    private var isDestroyed = false

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = hostViewModelStore

    /** Return the Surface used by GeckoDisplay for rendering. */
    fun contentSurface(): Surface? = surfaceView?.holder?.surface
    var onSurfaceReady: ((Surface) -> Unit)? = null
    var onSurfaceGone: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        savedStateController.performAttach()
        savedStateController.performRestore(savedInstanceState)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onCreate(savedInstanceState)

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        window?.decorView?.apply {
            setViewTreeLifecycleOwner(this@GeckoFullscreenCarPresentation)
            setViewTreeSavedStateRegistryOwner(this@GeckoFullscreenCarPresentation)
            setViewTreeViewModelStoreOwner(this@GeckoFullscreenCarPresentation)
        }

        val root = FrameLayout(context).apply {
            setViewTreeLifecycleOwner(this@GeckoFullscreenCarPresentation)
            setViewTreeSavedStateRegistryOwner(this@GeckoFullscreenCarPresentation)
            setViewTreeViewModelStoreOwner(this@GeckoFullscreenCarPresentation)
        }

        // SurfaceView for GeckoDisplay rendering — replaces the WebView frame
        val sv = SurfaceView(context).also { surfaceView = it }
        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                onSurfaceReady?.invoke(holder.surface)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                // GeckoDisplay will be re-notified on size change by the car service
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                onSurfaceGone?.invoke()
            }
        })
        root.addView(sv, FrameLayout.LayoutParams(-1, -1))

        // Compose overlay — transport controls
        val overlay = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@GeckoFullscreenCarPresentation)
            setViewTreeSavedStateRegistryOwner(this@GeckoFullscreenCarPresentation)
            setViewTreeViewModelStoreOwner(this@GeckoFullscreenCarPresentation)
            setContent { AAYoutubeCarTheme { GeckoCarOverlay() } }
        }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        setContentView(root)
        contentRoot = root
    }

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
                    androidx.compose.foundation.layout.Row(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Previous
                        FilledTonalIconButton(
                            onClick = { GeckoHost.previous(); controlsVersion++ },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(24.dp))
                        }
                        // Play/Pause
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
                        // Next
                        FilledTonalIconButton(
                            onClick = { GeckoHost.next(); controlsVersion++ },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Filled.SkipNext, "Next", Modifier.size(24.dp))
                        }
                        // Quit
                        FilledTonalIconButton(
                            onClick = { onQuit() },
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

    fun updateVisibleArea(surfaceWidth: Int, surfaceHeight: Int, visibleArea: Rect?) {
        val root = contentRoot ?: return
        if (surfaceWidth <= 0 || surfaceHeight <= 0 || visibleArea == null) {
            root.setPadding(0, 0, 0, 0)
            return
        }
        val hThreshold = (surfaceWidth * MIN_OCCLUSION_RATIO).toInt()
        val vThreshold = (surfaceHeight * MIN_OCCLUSION_RATIO).toInt()
        val left = visibleArea.left.coerceIn(0, surfaceWidth)
        val top = visibleArea.top.coerceIn(0, surfaceHeight)
        val right = (surfaceWidth - visibleArea.right).coerceIn(0, surfaceWidth)
        val bottom = (surfaceHeight - visibleArea.bottom).coerceIn(0, surfaceHeight)
        root.setPadding(
            left.takeIf { it > hThreshold } ?: 0,
            top.takeIf { it > vThreshold } ?: 0,
            right.takeIf { it > hThreshold } ?: 0,
            bottom.takeIf { it > vThreshold } ?: 0
        )
    }

    override fun onStart() {
        super.onStart()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onStop() {
        if (!isDestroyed) lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onStop()
    }

    override fun onSaveInstanceState(): Bundle {
        val out = super.onSaveInstanceState()
        savedStateController.performSave(out)
        return out
    }

    override fun dismiss() {
        if (isDestroyed) return
        isDestroyed = true
        surfaceView = null
        contentRoot = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        hostViewModelStore.clear()
        super.dismiss()
    }

    private companion object {
        const val MIN_OCCLUSION_RATIO = 0.05f
    }
}
