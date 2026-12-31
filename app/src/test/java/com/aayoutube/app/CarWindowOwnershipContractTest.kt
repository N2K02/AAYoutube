package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/**
 * Regression for the 31_10-14-37-54 hardware log: Android Auto replaced the
 * projected car window (new Surface, restored CarActivity) on the same display;
 * the single WebView was moved into it, kept decoding/playing audio, but the
 * car screen stayed black. The old instance's teardown also cleared the shared
 * "legacy-projection" owner (background 144p quality, car layout off).
 */
class CarWindowOwnershipContractTest {
    private fun source(path: String): String =
        listOf(File(path), File("../$path")).firstOrNull { it.isFile }?.readText()
            ?: error("Missing $path")

    private val car get() = source("app/src/main/java/com/aayoutube/app/LegacyProjectionActivity.kt")
    private val web get() = source("app/src/main/java/com/aayoutube/app/WebHost.kt")

    @Test fun onlyTheActiveCarActivityBindsThePlayer() {
        val activity = car
        val bind = activity.substringAfter("private fun bindVideoToCarFrame(frame: FrameLayout) {")
            .substringBefore("private val relink")
        val gate = bind.indexOf("if (!WebHost.isActiveCarHost(carToken)) {")
        val attach = bind.indexOf("WebHost.attachToCarWindow(")
        assertTrue("inactive car host check must precede binding", gate in 0 until attach)
        assertFalse("car path must not use the phone attach", bind.contains("WebHost.attach("))
        assertTrue(activity.contains("WebHost.claimCarHost(carToken, onBecameActive)"))
        // Only onCreate claims new ownership; a late onStart must never
        // promote a replaced activity over the new one.
        assertEquals(1, activity.split("WebHost.claimCarHost(carToken, onBecameActive)").size - 1)
        assertEquals(1, activity.split("WebHost.resumeCarHost(carToken, onBecameActive)").size - 1)
        // Released by both onStop and onDestroy, never by a shared literal key.
        assertEquals(2, Regex("WebHost\\.releaseCarHost\\(carToken\\)").findAll(activity).count())
        val stop = activity.substringAfter("override fun onStop() {").substringBefore("override fun onDestroy()")
        assertTrue(stop.indexOf("WebHost.releaseCarHost(carToken)") < stop.indexOf("WebHost.showOnCar(false, carToken)"))
        assertTrue(stop.indexOf("WebHost.showOnCar(false, carToken)") < stop.indexOf("WebHost.requestReattachment()"))
        assertFalse(activity.contains("\"legacy-projection\")"))
    }

    @Test fun becomingActiveAgainRebindsAfterHostSettles() {
        val activity = car
        assertTrue(activity.contains("handler.postDelayed(rebindWhenActive, 1_200L)"))
        assertTrue(activity.contains("if (!carStarted || !WebHost.isActiveCarHost(carToken)) return@Runnable"))
        assertTrue(activity.contains("if (WebHost.fullscreenView.value == null) bindVideoToCarFrame(frame)"))
        assertTrue(activity.contains("WebHost.requestLink = relink\n        connectMedia()"))
        // onStop/onDestroy cancel it via removeCallbacksAndMessages before releasing.
        val destroy = activity.substringAfter("override fun onDestroy() {")
        assertTrue(destroy.indexOf("handler.removeCallbacksAndMessages(null)") <
            destroy.indexOf("WebHost.releaseCarHost(carToken)"))
    }

    @Test fun inactiveCarWindowNeverTakesTheFullscreenView() {
        val activity = car
        assertTrue(activity.contains("val activeHost by WebHost.activeCarHost.collectAsState()"))
        assertTrue(activity.contains("if (fullscreenView != null && activeHost == carToken) {"))
        val screens = source("app/src/main/java/com/aayoutube/app/Screens.kt")
        assertTrue(screens.contains("val fullscreen = fullscreenView.takeIf { !projectedToCar || onCar }"))
        assertTrue("phone must not reparent the car's fullscreen view",
            screens.substringAfter("val full = fullscreen").contains("(full.parent as? ViewGroup)?.removeView(full)"))
    }

    @Test fun replacementCarWindowGetsFreshRendererAtSamePosition() {
        val host = web
        val bind = host.substringAfter("fun attachToCarWindow(")
            .substringBefore("fun claimCarHost(")
        assertTrue(bind.contains("frame.windowToken?.let { System.identityHashCode(it) }"))
        assertTrue(bind.contains("CarRendererReusePolicy.reason("))
        assertTrue(bind.contains("webDisplayId, targetDisplay, carWindowId, targetWindow, detachedReuse, forced, trial)"))
        assertTrue(bind.indexOf("recreateRenderer(context, targetDisplay ?: -1, reason)") < bind.indexOf("carWindowId = targetWindow"))
        // A new renderer, a phone attach and Quit all forget the car window.
        assertTrue(host.substringAfter("private fun ensureWeb(").substringBefore("val w = BackgroundWebView(context)")
            .contains("carWindowId = null"))
        assertTrue(host.substringAfter("fun attach(context: Context, destination: ViewGroup? = null): WebView {")
            .substringBefore("fun attachToCarWindow(").contains("carWindowId = null"))
        assertTrue(host.substringAfter("fun release(preserveCarOwners: Boolean = false) {")
            .contains("carWindowId = null"))
        // Position and play intent survive the renderer swap.
        val recreate = host.substringAfter("private fun recreateRenderer(").substringBefore("fun logCarRenderProbe()")
        assertTrue(recreate.contains("appendQueryParameter(\"t\", \"\${HandoverPolicy.startMs(state, overlap) / 1000}s\")"))
        assertTrue(recreate.contains("appendQueryParameter(\"aay\", if (play) \"1\" else \"paused\")"))
        assertTrue(recreate.contains("CarWindowPlaybackIntent.shouldAutoplay(state, playbackWanted,"))
        assertTrue(recreate.contains("playingWhenCarLeft && now - carLeftAt < 8_000"))
        assertTrue(recreate.contains("now - userPausedAt > 8_000"))
        assertTrue(recreate.contains("previous.destroy()"))
        // Another screen: the old player is heard until the new one plays, and never outlives a command.
        assertTrue(recreate.contains("if (overlap && !goesOn) handover.begin(previous, state)"))
        // Two changes in a row: the player that is heard goes on, and the page nobody heard is dropped.
        assertTrue(recreate.contains("val goesOn = play && isWatch && handover.goOnFor(state.id)"))
        assertTrue(recreate.contains("if (!goesOn) handover.end("))
        val seek = host.substringAfter("fun seekTo(positionMs: Long) {").substringBefore("\n    }")
        assertTrue("a skip is not taken back by the change-over", seek.indexOf("handover.end(\"seek\")") in 0 until seek.indexOf("cmd(\"seek\""))
        // Pause during a change-over: where it was heard, and also if the new page is not there yet.
        val pause = host.substringAfter("    fun cmd(name: String) {").substringBefore("\n    }")
        assertTrue(pause.indexOf("val heardMs = handover.heardMs()") in 0 until pause.indexOf("handover.end(name)"))
        assertTrue(pause.contains("pauseLate(webGeneration, now)"))
        assertTrue("the notification and the car skip from what is heard", host.contains(
            "handover.heardMs()?.takeIf { report.id == handover.leftId }?.let { report.copy(posMs = it) } ?: report"))
        assertTrue(host.contains("if (lateGeneration == generation && s.id.isNotBlank() && !playbackWanted &&"))
        assertTrue(host.contains("if (handover.active) web?.let { handover.meet(it) }"))
        assertTrue(host.contains("if (name != \"play\") handover.end(name)"))
        assertTrue(host.substringAfter("fun release(preserveCarOwners").contains("handover.end(\"released\")"))
        assertTrue("its own sound is no other app's", host.contains("fun otherMediaActive(ownStop: Boolean = modeHandoffStartedAt != 0L): Boolean = !handover.active &&"))
    }

    @Test fun quitClearsCarHostOwnership() {
        val release = web.substringAfter("fun release(preserveCarOwners: Boolean = false) {")
            .substringBefore("fun onLinkUnbound()")
        val owners = release.substringAfterLast("if (!preserveCarOwners) {").substringBefore("}")
        assertTrue(owners.contains("carHosts.clear()"))
        assertTrue(owners.contains("activeCarHost.value = null"))
    }

    @Test fun oldCarInputDoesNotRemoveNewerTouchListener() {
        val input = car.substringAfter("private class LegacyCarInput(")
        assertTrue(input.contains("private val owners = java.util.WeakHashMap<WebView, LegacyCarInput>()"))
        assertTrue(input.contains("owners[web] = this"))
        val stop = input.substringAfter("fun stop() {").substringBefore("companion object")
        assertTrue(stop.contains("if (owners[web] === this) {"))
        assertTrue(stop.indexOf("if (owners[web] === this) {") < stop.indexOf("web.setOnTouchListener(null)"))
    }

    @Test fun blackScreenDiagnosticsReachLogcat() {
        val log = source("app/src/main/java/com/aayoutube/app/AppLog.kt")
        val add = log.substringAfter("fun add(tag: String, message: String) {")
        assertTrue("Android Auto diagnostics must always reach Logcat",
            add.contains("if (tag == \"CAR\") Log.i(\"AAYouTube-CAR\", safe)"))
        assertTrue(add.contains("val safe = redact(message)"))
        assertFalse("There must be no private diagnostic file switch", add.contains("marker(it).isFile"))
        val probe = web.substringAfter("fun logCarRenderProbe()").substringBefore("fun detach(")
        assertTrue(probe.contains("document.elementFromPoint(innerWidth/2,innerHeight/2)"))
        assertTrue(probe.contains("Object.getOwnPropertyDescriptor(Document.prototype,'hidden')"))
        assertTrue(probe.contains("webkitDecodedFrameCount"))
        assertTrue(probe.contains("classList.contains('aay-car')"))
        assertTrue(car.contains("longArrayOf(2_000L, 6_000L, 12_000L).forEach { handler.postDelayed(renderProbe, it) }"))
    }

    /**
     * 31_10-19-25-05 log: the car home page draws, but opening a video gives
     * black while it decodes (28 frames, playing, visible, car layout on).
     * The car CSS made non-video wrappers full-screen black boxes over it.
     */
    @Test fun carVideoPageIsNotCoveredByWrapperBoxes() {
        val js = source("app/src/main/assets/aay.js")
        assertTrue(js.contains("var css = CSS_PIP + CSS_CAR + CSS_CAR_GUARD + CSS_UNMUTE + CSS_VFIT + CSS_EFFECTS"))
        assertTrue(js.contains("'html.aay-car .aay-car-off:not(#aay-x):not(#aay-y){position:static!important;z-index:auto!important;'"))
        assertTrue(js.contains("mark(w, 'aay-car-off', !hasVideo && !hasControls);"))
        assertTrue(js.contains("mark(w, 'aay-car-clear', !hasVideo && hasControls);"))
        val layout = js.substringAfter("function carLayout() {").substringBefore("A.car = function")
        // Skip a costly DOM-wide scan when the phone is not in car mode.
        // Once the car renderer is active, new YouTube wrappers must still
        // be re-guarded on every relevant DOM mutation before the early return.
        val skipIdle = layout.indexOf("if (!on && !carOn && !carBox && !carVideo) return;")
        val unchanged = layout.indexOf("if (on === carOn && box === carBox && v === carVideo)")
        val guard = layout.indexOf("guarded = carGuard(on ? v : null);", unchanged)
        val exitUnchanged = layout.indexOf("return;", unchanged)
        assertTrue("idle non-car layout must skip unnecessary work", skipIdle in 0 until unchanged)
        assertTrue("active car layout must recalculate the wrapper guard", unchanged >= 0 && guard > unchanged)
        assertTrue("active car DOM guard must run before returning", guard in (unchanged + 1) until exitUnchanged)
        assertTrue("new car layouts must still guard wrappers", layout.indexOf("guarded = carGuard(on ? v : null);", exitUnchanged) > exitUnchanged)
    }

    @Test fun paintProbeRunsWhenTheCarPageOpensAVideo() {
        val probe = web.substringAfter("fun logCarRenderProbe()").substringBefore("fun detach(")
        assertTrue(probe.contains("document.elementsFromPoint(innerWidth/2,innerHeight/2)"))
        assertTrue(probe.contains("Chromium paint probe="))
        assertTrue(probe.contains("document.querySelectorAll('.aay-car-off,.aay-car-clear').length"))
        val history = web.substringAfter("override fun doUpdateVisitedHistory(").substringBefore("override fun onReceivedError(")
        assertTrue(history.contains("if (carShown && onWatchPage.value && !wasWatch) {"))
        assertTrue(history.contains("main.postDelayed(carWatchProbe, 3_000L)"))
        assertTrue(history.contains("main.postDelayed(carWatchProbe, 9_000L)"))
    }
}
