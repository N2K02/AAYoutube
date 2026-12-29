package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CarPlayerLayoutContractTest {
    private fun source(path: String): String =
        listOf(File(path), File("../$path")).firstOrNull { it.isFile }?.readText()
            ?: error("Missing $path")

    @Test fun projectedCarSwipeAndMiniPlayerTouchAreasDoNotBlockYoutube() {
        val frame = source("app/src/main/java/com/aayoutube/app/CarFrameLayout.kt")
        val projection = source("app/src/main/java/com/aayoutube/app/LegacyProjectionActivity.kt")
        val web = source("app/src/main/java/com/aayoutube/app/WebHost.kt")
        val js = source("app/src/main/assets/aay.js")
        assertTrue(frame.contains("override fun dispatchTouchEvent(event: MotionEvent)"))
        assertTrue(frame.contains("post { onSwipeDown?.invoke() }"))
        assertTrue(frame.contains("post { onVideoTap?.invoke() }"))
        assertTrue(frame.contains("return super.dispatchTouchEvent(event)"))
        assertTrue(projection.contains("frame.onVideoTap = {"))
        assertTrue(projection.contains("frame.onVideoTap = null"))
        assertTrue(projection.contains("WebHost.showCarControls()"))
        assertTrue(web.contains("fun showCarControls()"))
        assertTrue(web.contains("mode.value != PlayerMode.FULL"))
        assertTrue(web.contains("window.__aay.showCarControls&&window.__aay.showCarControls()"))
        assertTrue(js.contains("A.showCarControls = function ()"))
        assertTrue(js.contains("html.aay-car.aay-car-controls .ytp-chrome-top"))
        assertTrue(js.contains("html.aay-car.aay-car-controls .ytp-chrome-bottom"))
        assertTrue(js.contains("html.aay-car.aay-car-controls .ytp-progress-bar-container"))
        assertTrue(projection.contains("frame.onSwipeDown = {"))
        assertTrue(projection.contains("WebHost.isActiveCarHost(carToken)"))
        assertTrue(projection.contains("val minY = 0f"))
        assertTrue(projection.contains("val maxY = with(density) { (maxHeight - miniHeight).toPx() }"))
        assertTrue(projection.contains("val minX = 0f"))
        assertTrue(projection.contains("val maxX = with(density) { (maxWidth - miniWidth).toPx() }"))
        assertTrue(js.contains("pointer-events:none!important"))
        assertTrue(js.contains("pointer-events:auto!important"))
        assertTrue(web.contains("val mini = mode.value == PlayerMode.MINI"))
        // The watchdog now covers visible car/mini/PiP as well as background;
        // recovery must stop only for an intentional user pause.
        assertTrue(js.contains("if (bgWatch.explicitPause || !bgWatch.wanted) return"))
        assertTrue(js.contains("var manual = !allowPause && Date.now() <= userPauseEligibleUntil"))
        assertTrue(js.contains("if (!allowPause && !manual && holding() && !this.ended)"))
    }

    @Test fun carReattachmentPreservesMiniAndForegroundVideoQuality() {
        val js = source("app/src/main/assets/aay.js")
        val host = source("app/src/main/java/com/aayoutube/app/WebHost.kt")
        assertTrue(js.contains("if (!A.isCar || BROWSE || A.isMini) return;"))
        // Explicit battery saver is limited to fully hidden background audio.
        // Car keeps the saved user quality; PiP and the mini player are capped at
        // 720p because above 1080p they turned black (user report, Nov 2026).
        assertTrue(js.contains("!A.isBg || A.isCar || A.inPip"))
        assertTrue(js.contains("(A.isMini && !A.backgroundAudioMode) || !CFG.lowQuality"))
        assertTrue(js.contains("if (bgSaverActive()) return BG_SAVER_QUALITY;"))
        assertTrue(js.contains("A.setBg = function (on, screenOff, decoderStops)"))
        assertTrue(js.contains("applyPreferredQuality();"))
        assertTrue(js.contains("qualityApply.player === p && qualityApply.key === key"))
        assertTrue(host.contains("if (mode.value == PlayerMode.MINI) {"))
        assertTrue(host.contains("window.__aay.car(true),window.__aay.mini(true)"))
        assertTrue(host.contains("window.__aay.car(true),window.__aay.refitCar"))
        assertTrue(host.contains("carRequested:!!(window.__aay&&window.__aay.isCar)"))
        assertTrue(host.contains("getPlaybackQuality()"))
    }

    @Test fun youtubeMobilePlayerFillsCarViewportWithoutCroppingVideo() {
        val js = source("app/src/main/assets/aay.js")
        assertTrue(js.contains("html.aay-car ytm-watch-player"))
        assertTrue(js.contains("html.aay-car ytm-player"))
        assertTrue(js.contains("html.aay-car ytm-player-component"))
        assertTrue(js.contains("html.aay-car .player-placeholder"))
        assertTrue(js.contains("aspect-ratio:auto!important"))
        assertTrue(js.contains("object-fit:contain!important"))
        assertTrue(js.contains("html.aay-car ytm-watch-metadata"))
        assertTrue(js.contains("html.aay-car ytm-playlist-panel-renderer"))
        assertFalse(js.contains("html.aay-car video.html5-main-video{object-fit:cover"))
    }

}
