package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSpeedPolicyTest {
    private fun src(name: String): String {
        val dir = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        return File(dir, name).readText()
    }

    @Test fun preconnectsOnlyHttpsYouTubeOrigins() {
        val origins = WebSpeedPolicy.PRECONNECT_ORIGINS
        assertEquals(4, origins.size)
        assertTrue(origins.all { it.startsWith("https://") })
        assertTrue("https://m.youtube.com" in origins)
        assertTrue("https://i.ytimg.com" in origins)
        assertEquals(origins.size, origins.toSet().size)
    }

    @Test fun offscreenPreRasterOnlyWhenTheDeviceHasRoom() {
        assertTrue(WebSpeedPolicy.offscreenPreRaster(PerfLevel.NORMAL, lowRam = false, memoryClassMb = 512))
        assertTrue(WebSpeedPolicy.offscreenPreRaster(PerfLevel.NORMAL, lowRam = false, memoryClassMb = 256))
        assertFalse(WebSpeedPolicy.offscreenPreRaster(PerfLevel.NORMAL, lowRam = false, memoryClassMb = 192))
        assertFalse(WebSpeedPolicy.offscreenPreRaster(PerfLevel.NORMAL, lowRam = true, memoryClassMb = 512))
        for (level in listOf(PerfLevel.ELEVATED, PerfLevel.HIGH, PerfLevel.SEVERE))
            assertFalse(level.name, WebSpeedPolicy.offscreenPreRaster(level, lowRam = false, memoryClassMb = 512))
    }

    @Test fun backForwardCacheAndPriorityWaiverAreBrowseOnly() {
        assertTrue(WebSpeedPolicy.backForwardCache(browse = true))
        assertFalse("player page holds the video", WebSpeedPolicy.backForwardCache(browse = false))
        assertTrue(WebSpeedPolicy.waivePriorityWhenHidden(browse = true))
        assertFalse("background audio keeps the player renderer important",
            WebSpeedPolicy.waivePriorityWhenHidden(browse = false))
    }

    @Test fun everyWebViewFeatureIsCheckedBeforeUse() {
        val speed = src("java/com/aayoutube/app/WebSpeed.kt")
        assertTrue(speed.contains("WebViewFeature.isFeatureSupported(WebViewFeature.PRECONNECT)"))
        assertTrue(speed.contains("WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)"))
        assertTrue(speed.contains("WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE)"))
        assertTrue(speed.contains("WebViewFeature.isFeatureSupported(WebViewFeature.OFF_SCREEN_PRERASTER)"))
        assertTrue(speed.contains("preconnected.compareAndSet(false, true)"))
    }

    @Test fun wiredIntoAppStartAndBothWebViews() {
        assertTrue(src("java/com/aayoutube/app/AAYoutubeApp.kt").contains("WebSpeed.startUp(this)"))
        assertTrue(src("java/com/aayoutube/app/BrowseHost.kt").contains("WebSpeed.configure(w, browse = true)"))
        assertTrue(src("java/com/aayoutube/app/WebHost.kt").contains("WebSpeed.configure(w, browse = false)"))
        val gradle = File(listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.isFile && it.readText().contains("webkit") }.path).readText()
        assertTrue(gradle.contains("\"webkit\" to \"1.18.0\""))
    }
}
