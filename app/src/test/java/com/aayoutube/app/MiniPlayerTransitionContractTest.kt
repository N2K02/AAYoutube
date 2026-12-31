package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Protect the real decoder viewport used on Android and its PiP handoff. */
class MiniPlayerTransitionContractTest {
    private fun read(path: String): String =
        listOf(File(path), File("../$path")).firstOrNull { it.isFile }?.readText()
            ?: error("Missing $path")

    @Test fun miniUsesRealWebViewSizeAndNoGraphicsLayerVideoScaling() {
        val pane = read("app/src/main/java/com/aayoutube/app/Screens.kt")
            .substringAfter("fun WebPane(").substringBefore("// ---------------------------------------------------------------------------- settings")
        assertTrue(pane.contains("layoutSmall -> Modifier.offset {"))
        // Smooth transition: the WebView is resized once; a captured frame animates.
        assertTrue(pane.contains("layoutSmall = small // the single WebView resize happens under the ghost"))
        assertTrue(pane.contains("captureWindowRegion(it, android.graphics.Rect("))
        assertTrue(pane.contains("PlayerTransitionPolicy.animates(inPip, onCar, projectedToCar, hidden)"))
        assertTrue(pane.contains("}.size(miniW, miniH) // Do not clip a decoder-backed SurfaceView"))
        assertFalse(pane.contains("}.size(miniW, miniH).clip(RoundedCornerShape(12.dp))"))
        assertTrue(pane.contains("inPip -> Modifier.fillMaxSize()"))
        assertTrue(pane.contains("key(version)"))
        assertFalse(pane.contains("scaleX = 1f + (miniScaleX"))
        assertFalse(pane.contains("scaleY = 1f + (miniScaleY"))
        assertFalse(pane.contains("animateFloatAsState("))
        assertTrue(pane.contains("if (browseOn && !inPip && (!projectedToCar || onCar))"))
        assertTrue(pane.contains("if (projectedToCar && !onCar) return@LaunchedEffect"))
        assertTrue("a late projection never steals the car player",
            pane.contains("Box(Modifier.fillMaxSize().background(Color.Black))"))
        assertTrue(pane.contains("if (!projectedToCar || onCar) key(version)"))
        assertTrue(pane.contains("if (mode == WebHost.PlayerMode.FULL || inPip) BrowseHost.pause()"))
        // A mini video can move beneath either controls rail; no reserved side strip.
        assertTrue(pane.contains("val minX = edge"))
        assertTrue(pane.contains("val maxX = (constraints.maxWidth.toFloat() - wPx - edge)"))
        assertFalse(pane.contains("MiniPlayerBounds.RAIL_RESERVE_DP"))
        assertTrue(pane.contains("detectDragGestures("))
    }

    @Test fun pipUsesNativeVideoSourceAndDisablesWebViewUnsafeSeamlessResize() {
        val activity = read("app/src/main/java/com/aayoutube/app/MainActivity.kt")
        assertTrue(activity.contains("builder.setSeamlessResizeEnabled(false)"))
        assertTrue(activity.contains("builder.setSourceRectHint(bounds)"))
        assertTrue(activity.contains("setAspectRatio(Rational(16, 9))"))
        assertTrue(activity.contains("watchTabVisible"))
        // The page must not change before Android has cut the video out of it.
        assertFalse(activity.substringBefore("fun carCameOrWent()").contains("WebHost.pip(true)"))
        assertTrue(activity.contains("WebHost.pip(false) // Clear an interrupted PiP entry"))
        val web = read("app/src/main/java/com/aayoutube/app/WebHost.kt")
        assertTrue(web.contains("out.set(hint.left, hint.top, hint.left + hint.width, hint.top + hint.height)"))
        assertTrue(activity.contains("WebHost.waitForFirstPicture(window, isInPictureInPictureMode, lastHint)"))
        assertTrue(web.contains("!shown && !inPip.value"))
    }

    @Test fun pageDisplaysVideoOnlyWithoutHidingItsAcceleratedAncestors() {
        val js = read("app/src/main/assets/aay.js")
        assertTrue(js.contains("html.aay-video-only video.html5-main-video"))
        assertTrue(js.contains("object-fit:contain!important"))
        assertTrue(js.contains("html.aay-video-only ytm-player"))
        assertFalse(js.contains("html.aay-pip body *{visibility:hidden!important}"))
        assertTrue(js.contains("A.inPip || (A.isMini && !A.backgroundAudioMode)"))
        assertTrue(js.contains("A.applyQuality = function () { applyPreferredQuality(); };"))
        assertTrue(js.contains("CSS_UNMUTE"))
        assertFalse(js.contains("v.style.setProperty('opacity'"))
        assertTrue(js.contains("if (now - refitAt < 6000) return;"))
        val unmute = js.substringAfter("/* ---------- 1d.").substringBefore("/* ---------- 1f.")
        assertTrue(unmute.contains("CSS. Never click it"))
        assertFalse(unmute.contains("b.click()"))
        // SponsorBlock/ad skip buttons are unrelated and remain functional.
        assertTrue(js.contains("if (b) { try { b.click(); } catch (e) {} }"))
    }
}
