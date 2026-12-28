package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PlayerLifecycleContractTest {
    private fun source(name: String): String =
        sequenceOf(File("app/src/main/java/com/aayoutube/app/$name"), File("../app/src/main/java/com/aayoutube/app/$name"))
            .first { it.isFile }.readText()

    @Test fun stableCarLayoutSurvivesReloadAndProjectionRestart() {
        val web = source("WebHost.kt")
        assertTrue(web.contains("car(\${carDisplay || carShown})"))
        assertTrue(web.contains("release(preserveCarOwners = true)"))
        assertTrue(web.contains("it.onResume(); it.resumeTimers(); it.invalidate()"))
        assertTrue(web.contains("val destination = withCarPlaybackIntent(normalise(url))"))
        assertTrue(web.contains("load(autoplayUrl)"))
        assertTrue(web.contains("appendQueryParameter(\"aay\", \"1\")"))
        assertTrue(web.contains("Reusing current video instead of reloading"))
        assertTrue(web.contains("snapshot.value.id == id && isOnWatchPage()"))
        assertTrue(web.contains("if (!snapshot.value.playing) autoPlay()"))
        val primary = source("BackgroundWebView.kt")
        assertTrue(primary.contains("override fun onPause()"))
        assertTrue(primary.contains("super.onWindowVisibilityChanged(if (unseen) View.INVISIBLE else View.VISIBLE)"))
        assertTrue(primary.contains("fun pauseForIdle() = super.onPause()"))
        assertTrue(web.contains("PlayerDisplayPolicy.shouldRecreate(webDisplayId, targetDisplay)"))
        assertTrue(web.contains("Recreate Chromium \$reason \$oldDisplay -> \$target"))
        assertTrue(web.contains("recreateRenderer(context, targetDisplay!!, \"display\")"))
        assertTrue(web.contains("if (inCarDisplay) baseContext"))
        assertTrue(web.contains("directCarContext="))
        assertTrue(web.contains("fun logCarRenderProbe()"))
        assertTrue(web.contains("pendingUrl = restored"))
        assertTrue(web.contains("if (w.parent !== destination || destination == null)"))
        assertTrue(web.contains("carProjectionActive.value = carShown"))
        assertTrue(web.contains("webDisplayId = null"))
        assertTrue(web.contains("webGeneration++"))
        assertTrue(web.contains("generation == webGeneration"))
        assertTrue(web.contains("rendererCrashCount <= 2"))
        val car = source("LegacyProjectionActivity.kt")
        assertTrue(car.contains("WebHost.attachToCarWindow(projectionContext(frame.context, frame), frame)"))
        assertTrue(car.contains("bindVideoToCarFrame(frame)"))
        assertTrue(car.contains("if (!frame.isAttachedToWindow || frame.display == null) return"))
        assertTrue(car.contains("onViewAttachedToWindow(v: View)"))
        assertTrue(car.contains("WebHost.logCarRenderProbe()"))
        assertTrue(car.contains("fallback.createDisplayContext(display)"))
        assertTrue(car.contains("Projection root display="))
        assertTrue(car.contains("MainActivity.restorePhoneLink()"))
        val phone = source("MainActivity.kt")
        assertTrue(phone.contains("if (WebHost.requestLink === relinkPhone)"))
    }

    @Test fun releaseDoesNotLeaveSharedChromiumTimersFrozen() {
        val web = source("WebHost.kt")
        val release = web.substringAfter("fun release(preserveCarOwners: Boolean = false) {")
            .substringBefore("fun onLinkUnbound()")
        assertTrue(release.contains("w?.resumeTimers()"))
        assertFalse(release.contains("w?.pauseTimers()"))
        val creation = web.substringAfter("private fun ensureWeb(").substringBefore("// ---------------------------------------------------------------- resume last page")
        assertTrue(creation.contains("w.resumeTimers()"))
        assertTrue(creation.indexOf("w.resumeTimers()") < creation.indexOf("w.loadUrl(url)"))
        // Intentional background idle freeze is still supported.
        assertTrue(web.contains("w.pauseTimers()"))
        assertTrue(web.contains("w.resumeTimers()"))
    }

    @Test fun quitClosesBothWebViewsAndPreventsReconnection() {
        val phone = source("MainActivity.kt")
        assertTrue(phone.contains("BrowseHost.release()"))
        assertTrue(phone.contains("releaseController()"))
        assertTrue(phone.contains("WebHost.requestLink = null"))
        val browse = source("BrowseHost.kt")
        assertTrue(browse.contains("previous?.destroy()"))
        assertTrue(browse.contains("created.value = false"))
        val media = source("PlaybackService.kt")
        assertTrue(media.contains("recovery.cancel()"))
        assertTrue(media.contains("handler.removeCallbacks(registrationTimeout)"))
        assertTrue(media.contains("send(Msg.QUIT, replyTo = incoming)"))
    }

    @Test fun secondaryBrowserCanRecoverIndependentlyWithoutAudibleMedia() {
        val browse = source("BrowseHost.kt")
        assertTrue(browse.contains("override fun onRenderProcessGone("))
        assertTrue(browse.contains("revision.value++"))
        val screens = sequenceOf(File("app/src/main/java/com/aayoutube/app/Screens.kt"),
            File("../app/src/main/java/com/aayoutube/app/Screens.kt")).first { it.isFile }.readText()
        assertTrue(screens.contains("key(browseRevision)"))
    }
}
