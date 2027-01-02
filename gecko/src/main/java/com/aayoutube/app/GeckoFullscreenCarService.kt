package com.aayoutube.app

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoSession

/**
 * Modern AndroidX Car App Library entry for fullscreen YouTube projection via GeckoView.
 *
 * Uses NavigationTemplate (the only Car App template that exposes a raw surface)
 * with SurfaceCallback to receive the head-unit's display surface. A VirtualDisplay
 * is created on that surface, and a [GeckoFullscreenCarPresentation] renders the
 * GeckoView inside it.
 *
 * This runs alongside the legacy [GeckoLegacyProjectionService] (CATEGORY_PROJECTION);
 * Android Auto picks whichever entry it supports on the connected head unit.
 *
 * Same-to-same port of the WebView module's [FullscreenCarService].
 */
class GeckoFullscreenCarService : CarAppService() {

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen {
            GeckoHost.expectCarVideo()
            return GeckoSurfaceScreen(carContext)
        }
    }

    override fun createHostValidator(): HostValidator =
        HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    // -------------------------------------------------------------------------

    private class GeckoSurfaceScreen(
        carContext: CarContext
    ) : Screen(carContext), SurfaceCallback {

        private val handler = Handler(Looper.getMainLooper())
        private var virtualDisplay: VirtualDisplay? = null
        private var presentation: GeckoFullscreenCarPresentation? = null
        private var geckoDisplay: GeckoDisplay? = null
        private var displayOwner: GeckoSession? = null
        private var hostSurface: Surface? = null
        private var surfaceWidth = 0
        private var surfaceHeight = 0
        private var surfaceDpi = 0
        private var visibleArea: Rect? = null
        private var screenStarted = false

        // Generation counter for ownership tracking
        private var generation = 0

        // Scroll state
        private var pointerX = 0f
        private var pointerY = 0f
        private var scrollDownTime = 0L
        private var lastScrollTime = 0L
        private var scrollInProgress = false

        private val carToken =
            "gecko-car@" + Integer.toHexString(System.identityHashCode(this))

        private val finishScroll = object : Runnable {
            override fun run() {
                if (!scrollInProgress) return
                val now = SystemClock.uptimeMillis()
                val remaining = lastScrollTime + SCROLL_END_DELAY_MS - now
                if (remaining > 0) {
                    handler.postDelayed(this, remaining)
                    return
                }
                dispatchMotion(scrollDownTime, now, MotionEvent.ACTION_UP, pointerX, pointerY)
                scrollInProgress = false
            }
        }

        // ---- Init -----------------------------------------------------------

        init {
            getCarContext().getCarService(AppManager::class.java).setSurfaceCallback(this)

            lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onCreate(owner: LifecycleOwner) {
                    Log.i(TAG, "screen onCreate token=$carToken")
                    GeckoHost.ensure(getCarContext())
                }

                override fun onStart(owner: LifecycleOwner) {
                    Log.i(TAG, "screen onStart token=$carToken")
                    screenStarted = true
                    GeckoHost.setCarShown(true)

                }

                override fun onResume(owner: LifecycleOwner) {
                    Log.i(TAG, "screen onResume token=$carToken")
                }

                override fun onStop(owner: LifecycleOwner) {
                    Log.i(TAG, "screen onStop token=$carToken")
                    screenStarted = false
                    GeckoHost.setCarShown(false)

                    releaseGeckoDisplay()
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    Log.i(TAG, "screen onDestroy token=$carToken")
                    handler.removeCallbacksAndMessages(null)
                    releaseDisplay()
                    GeckoHost.setCarShown(false)
                }
            })
        }

        override fun onGetTemplate(): Template =
            NavigationTemplate.Builder()
                .setActionStrip(emptyActionStrip())
                .setMapActionStrip(
                    ActionStrip.Builder()
                        .addAction(Action.PAN)
                        .build()
                )
                .build()

        // ---- SurfaceCallback ------------------------------------------------

        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            Log.i(TAG,
                "onSurfaceAvailable ${surfaceContainer.width}x${surfaceContainer.height}" +
                    "@${surfaceContainer.dpi}"
            )
            val surface = surfaceContainer.surface?.takeIf { it.isValid } ?: return
            val dpi = surfaceContainer.dpi.coerceAtLeast(160)

            // Returning from background: re-attach existing display to new host surface.
            val parked = virtualDisplay
            if (parked != null && presentation != null &&
                surfaceContainer.width == surfaceWidth &&
                surfaceContainer.height == surfaceHeight &&
                dpi == surfaceDpi
            ) {
                hostSurface?.release()
                hostSurface = surface
                parked.setSurface(surface)
                presentation?.updateVisibleArea(surfaceWidth, surfaceHeight, visibleArea)
                resetPointer()
                return
            }

            releaseDisplay()
            surfaceWidth = surfaceContainer.width
            surfaceHeight = surfaceContainer.height
            surfaceDpi = dpi
            if (surfaceWidth <= 0 || surfaceHeight <= 0) return
            hostSurface = surface

            val dm = getCarContext().getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                ?: return
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            virtualDisplay = dm.createVirtualDisplay(
                "AAYoutube-Gecko-Car",
                surfaceWidth, surfaceHeight, surfaceDpi,
                surface, flags
            )
            val display = virtualDisplay?.display ?: run { releaseDisplay(); return }

            val nextPresentation = GeckoFullscreenCarPresentation(
                context = getCarContext(),
                display = display,
                carToken = carToken,
                onQuit = { quitFromCar() },
            )
            presentation = nextPresentation
            nextPresentation.onSurfaceReady = { if(presentation===nextPresentation && geckoDisplay==null) acquireGeckoDisplay() }
            nextPresentation.onSurfaceGone = { if(presentation===nextPresentation) releaseGeckoDisplay() }
            nextPresentation.show()
            nextPresentation.updateVisibleArea(surfaceWidth, surfaceHeight, visibleArea)
            resetPointer()
            // Surface creation may be asynchronous; the callback retries when it is ready.
            if(geckoDisplay==null && nextPresentation.contentSurface()?.isValid==true) acquireGeckoDisplay()
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
            Log.i(TAG, "onVisibleAreaChanged $visibleArea")
            this.visibleArea = visibleArea.takeUnless(Rect::isEmpty)?.let(::Rect)
            presentation?.updateVisibleArea(surfaceWidth, surfaceHeight, this.visibleArea)
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            Log.i(TAG, "onSurfaceDestroyed playing=${GeckoHost.playing}")
            if (virtualDisplay == null || !GeckoHost.playing) {
                releaseDisplay()
                return
            }
            // Park: keep GeckoDisplay alive for audio while surface is gone
            detachHostSurface()
        }

        // ---- GeckoDisplay management ----------------------------------------

        private fun acquireGeckoDisplay() {
            val session = GeckoHost.session ?: return
            val displaySurface = presentation?.contentSurface()?.takeIf { it.isValid } ?: return
            if(surfaceWidth<=0||surfaceHeight<=0)return
            releaseGeckoDisplay()
            val gd = try { session.acquireDisplay() } catch (_: IllegalStateException) {
                Log.w(TAG, "Gecko display already in use; keeping existing playback")
                return
            }
            displayOwner = session
            geckoDisplay = gd
            val gen = ++generation
            Log.i(TAG, "GeckoDisplay acquired gen=$gen")

            gd.surfaceChanged(
                GeckoDisplay.SurfaceInfo.Builder(displaySurface).size(surfaceWidth,surfaceHeight).build()
            )
            Log.i(TAG, "GeckoDisplay surfaceChanged ${surfaceWidth}x${surfaceHeight}")
        }

        private fun releaseGeckoDisplay() {
            val gd = geckoDisplay ?: return
            geckoDisplay = null
            val owner = displayOwner
            displayOwner = null
            try { gd.surfaceDestroyed() } finally { owner?.releaseDisplay(gd) }
            Log.i(TAG, "GeckoDisplay released")
        }

        // ---- Touch forwarding -----------------------------------------------

        override fun onClick(x: Float, y: Float) {
            val now = SystemClock.uptimeMillis()
            dispatchMotion(now, now, MotionEvent.ACTION_DOWN, x, y)
            dispatchMotion(now, now + CLICK_DURATION_MS, MotionEvent.ACTION_UP, x, y)
        }

        override fun onScroll(distanceX: Float, distanceY: Float) {
            val now = SystemClock.uptimeMillis()
            lastScrollTime = now
            if (!scrollInProgress) {
                scrollInProgress = true
                scrollDownTime = now
                resetPointer()
                dispatchMotion(now, now, MotionEvent.ACTION_DOWN, pointerX, pointerY)
            }
            pointerX = (pointerX - distanceX)
                .coerceIn(0f, (surfaceWidth - 1).coerceAtLeast(0).toFloat())
            pointerY = (pointerY - distanceY)
                .coerceIn(0f, (surfaceHeight - 1).coerceAtLeast(0).toFloat())
            dispatchMotion(scrollDownTime, now, MotionEvent.ACTION_MOVE, pointerX, pointerY)
            handler.removeCallbacks(finishScroll)
            handler.postDelayed(finishScroll, SCROLL_END_DELAY_MS)
        }

        // ---- Quit -----------------------------------------------------------

        private fun quitFromCar() {
            Log.i(TAG, "Quit from car controls")
            GeckoHost.stopPlayback()
            handler.postDelayed({
                if (screenStarted) {
                    releaseDisplay()
                    GeckoHost.quit()
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
            }, 500L)
        }

        // ---- Helpers --------------------------------------------------------

        private fun dispatchMotion(
            downTime: Long, eventTime: Long, action: Int, x: Float, y: Float
        ) {
            val p = presentation ?: return
            MotionEvent.obtain(downTime, eventTime, action, x, y, 0).also { ev ->
                try { p.dispatchTouchEvent(ev) } finally { ev.recycle() }
            }
        }

        private fun resetPointer() {
            pointerX = surfaceWidth / 2f
            pointerY = surfaceHeight / 2f
        }

        private fun detachHostSurface() {
            handler.removeCallbacks(finishScroll)
            scrollInProgress = false
            virtualDisplay?.setSurface(null)
            hostSurface?.release()
            hostSurface = null
        }

        private fun releaseDisplay() {
            releaseGeckoDisplay()
            detachHostSurface()
            val oldPresentation = presentation
            presentation = null
            oldPresentation?.onSurfaceReady = null
            oldPresentation?.onSurfaceGone = null
            oldPresentation?.dismiss()
            virtualDisplay?.release()
            virtualDisplay = null
            surfaceWidth = 0
            surfaceHeight = 0
            surfaceDpi = 0
        }

        private companion object {
            const val TAG = "GeckoCarFS"
            const val CLICK_DURATION_MS = 10L
            const val SCROLL_END_DELAY_MS = 120L

            /** NavigationTemplate requires at least one action in the ActionStrip. */
            fun emptyActionStrip(): ActionStrip {
                val ctor = ActionStrip::class.java.getDeclaredConstructor()
                ctor.isAccessible = true
                return ctor.newInstance()
            }
        }
    }
}
