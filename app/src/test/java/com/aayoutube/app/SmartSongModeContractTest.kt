package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** What the page scripts do with it is tested in miniplayer.test.cjs and cover.test.cjs. */
class SmartSongModeContractTest {
    private fun src(path: String) = listOf(File("src/main/$path"), File("app/src/main/$path")).first { it.isFile }.readText()

    @Test fun itIsOnUnlessSwitchedOffAndNeedsBackgroundPlay() {
        assertTrue(FeatureFlags().smartSongMode)
        val row = src("java/com/aayoutube/app/Screens.kt").substringAfter("Toggle(\"Smart Song Mode\"").substringBefore("\n")
        assertTrue(row.contains("enabled = f.backgroundPlay") && row.contains("copy(smartSongMode = v)"))
        assertTrue(src("assets/aay.js").contains("CFG.smartSongMode !== false && CFG.backgroundPlay !== false"))
    }

    @Test fun theSoundIsCopiedFromTheFirstPieceOn() {
        // Before aay.js and YouTube: a header that was missed cannot be had again, and its listeners must be the first.
        val script = src("java/com/aayoutube/app/WebHost.kt").substringAfter("internal fun script(): String {").substringBefore("\n    }")
        assertTrue(script.contains("asset(\"cover.js\") + "))
        assertTrue(script.indexOf("asset(\"cover.js\")") < script.indexOf("asset(\"aay.js\")"))
    }

    @Test fun theNextPageStartsLikeThisOneGoesOn() {
        val host = src("java/com/aayoutube/app/WebHost.kt")
        assertTrue(host.contains("\";window.__AAY_SONG_MODE=\" + smartSong.active"))
        assertTrue(host.contains("private fun scriptPlace() = Triple(carDisplay || carShown, carAudioRetained.value, smartSong.active)"))
        val told = host.substringAfter("internal val smartSong: SmartSongController = SmartSongController(").substringBefore("fun openUrl(")
        assertTrue(told.contains("scriptPlace != scriptPlace()") && told.contains("installScript"))
    }

    @Test fun everyChangeOfScreenAndCarIsReported() {
        val sync = src("java/com/aayoutube/app/WebHost.kt").substringAfter("private fun syncWebAudioMode(").substringBefore("\n    }\n")
        assertTrue(sync.contains("smartSong.onSignalsChanged("))
        assertTrue(sync.contains("inCar = carDisplay || carShown") && sync.contains("carMusic = carAudioRetained.value"))
    }

    @Test fun nothingOfTheSoundLeavesThePage() {
        val cover = src("assets/cover.js")
        for (way in listOf("fetch(", "XMLHttpRequest", "localStorage", "indexedDB", "AAYNative", "sendBeacon", "caches"))
            assertFalse(way, cover.contains(way))
    }

    @Test fun lifecycleCleanupOnRendererRelease() {
        val host = src("java/com/aayoutube/app/WebHost.kt")
        val release = host.substringAfter("fun release(preserveCarOwners").substringBefore("PerformanceMonitor.reset()")
        assertTrue("a page that is replaced after a crash keeps the mode", release.contains("if (!preserveCarOwners) smartSong.destroy()"))
    }
}
