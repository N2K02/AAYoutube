package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ProjectedPhoneNavigationTest {
    private fun read(name: String): String {
        val path = "app/src/main/java/com/aayoutube/app/$name"
        return listOf(File(path), File("../$path")).first { it.isFile }.readText()
    }

    @Test fun phoneAndCarHaveIndependentBrowsingAndOnePlaybackDestination() {
        val browser = read("BrowseHost.kt")
        assertTrue(browser.contains("object BrowseHost : BrowseSession()"))
        assertTrue(browser.contains("val phone = BrowseSession"))
        assertTrue(browser.contains("WebHost.openUrl(url)"))
        assertTrue(browser.contains("if (web === w && browseToken == token)"))
        assertTrue(browser.contains("phone.release()"))
        assertTrue(browser.contains("phone.onSessionCleared()"))
        val pane = read("Screens.kt").substringAfter("private fun ProjectedPhonePane(")
            .substringBefore("private fun rememberLivePosition(")
        assertTrue(pane.contains("BrowseHost.phone.attach(ctx)"))
        assertTrue(pane.contains("BrowseHost.phone.detach(it)"))
        assertTrue(pane.contains("BrowseHost.phoneMode.value = WebHost.PlayerMode.HIDDEN"))
        assertFalse(pane.contains("WebHost.enterMini()"))
        assertFalse(pane.contains("WebHost.closePlayer()"))
        // The phone shows the original YouTube player, decoding only while shown, released after projection.
        assertTrue(pane.contains("PhoneMirror.attach(ctx)"))
        assertTrue(pane.contains("PhoneMirror.setVisible(hasVideo && !mirrorCrashed && mirrorSupported"))
        assertTrue(pane.contains("PhoneMirror.release()"))
        assertFalse("no PixelCopy preview loop on the phone", pane.contains("CarPhonePreview"))
        assertTrue(pane.contains("mirrorSupported"))
    }

    @Test fun theSmallWindowsShowTheVideoOrItsCoverAndNothingElse() {
        val pane = read("Screens.kt").substringAfter("private fun ProjectedPhonePane(")
            .substringBefore("private fun rememberLivePosition(")
        // No card with buttons in the floating window: it was cut off there.
        assertTrue(pane.contains("val showFallback = mirrorBlocked && hasVideo && !pip &&"))
        assertTrue(pane.contains("&& mirrorBlocked && hasVideo) VideoCover(cover, snap.title, shown = true, Modifier.fillMaxSize()"))
        assertTrue(pane.contains("if (small || pip) VideoCover("))
        val cover = pane.substringAfter("private fun VideoCover(").substringBefore("/** The mirror WebView")
        assertTrue("edge to edge at every size", cover.contains("Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop"))
        assertFalse(cover.contains("Button"))
        // The car gives the page back while the window is open.
        assertTrue(read("Screens.kt").contains("VideoCover(cover, snap.title, shown = handingOver, Modifier.fillMaxSize())"))
    }

    @Test fun phonePipDoesNotChangeProjectedPlayer() {
        val activity = read("MainActivity.kt")
        val callback = activity.substringAfter("override fun onPictureInPictureModeChanged(")
        assertTrue(callback.contains("if (WebHost.phonePreviewOnly || previewPip)"))
        assertTrue(callback.indexOf("return") < callback.indexOf("WebHost.pip(isInPictureInPictureMode)"))
        assertTrue(activity.contains("if (!WebHost.phonePreviewOnly) WebHost.leavingToPip()"))
        // The car can connect while the window is open. Android calls nothing then, and the window stayed black.
        val screens = read("Screens.kt")
        assertTrue(screens.contains("LaunchedEffect(projectedToCar, audioRetained) { activity.carCameOrWent() }"))
        assertTrue(screens.contains("val pip = activity?.floating?.value == true"))
        assertTrue(callback.indexOf("floating.value = isInPictureInPictureMode") in 0 until callback.indexOf("previewPip)"))
        val web = read("WebHost.kt")
        assertTrue(web.contains("val phonePreviewOnly: Boolean get() = carShown || carAudioRetained.value"))
    }
}
