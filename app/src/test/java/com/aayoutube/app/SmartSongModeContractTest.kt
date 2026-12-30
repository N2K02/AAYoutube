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

    @Test fun bitrateUsesHeldBytesNotTotalFed() {
        val cover = src("assets/cover.js")
        val soundRate = cover.substringAfter("function soundRate(v)").substringBefore("\n  }")
        assertTrue("uses heldBytes, not tape.fed", soundRate.contains("heldBytes()"))
        assertFalse("does not use tape.fed for bitrate", soundRate.contains("tape.fed"))
    }

    @Test fun staleAudioIsClearedOnVideoChange() {
        val cover = src("assets/cover.js")
        assertTrue("clearFor exposed on public API", cover.contains("clearFor: function"))
        assertTrue("emptied event clears tape", cover.contains("window.addEventListener('emptied'"))
        val aay = src("assets/aay.js")
        assertTrue("aay.js calls clearFor on source change", aay.contains("__aayCover.clearFor(v)"))
    }

    @Test fun memoryIsBounded() {
        val cover = src("assets/cover.js")
        assertTrue("MAX_BYTES bounds completed segments", cover.contains("MAX_BYTES"))
        assertTrue("MAX_PENDING bounds in-progress segments", cover.contains("MAX_PENDING"))
        assertTrue("pendingBytes is checked in push", cover.contains("pendingBytes() > MAX_PENDING"))
    }

    @Test fun pictureRestoredOnNextVideoWhenCoverNotReady() {
        val aay = src("assets/aay.js")
        assertTrue("quality waits and next video gets preferred quality",
            aay.contains("cover not ready, next video starts at preferred quality"))
    }

    @Test fun lifecycleCleanupOnRendererRelease() {
        val host = src("java/com/aayoutube/app/WebHost.kt")
        assertTrue("smartSong.destroy() on renderer release",
            host.contains("smartSong.destroy()"))
    }

    @Test fun diagnosticsLoggedWithoutPersonalDetails() {
        val aay = src("assets/aay.js")
        val diag = aay.substringAfter("song transition:").substringBefore("console.log")
        // Logged fields should include resolution, outcome, duration — but no title, channel or URL.
        assertTrue("logs resolution", aay.contains("diag.resolution"))
        assertTrue("logs decoded frames", aay.contains("diag.decodedFrames"))
        assertTrue("logs audio kbps", aay.contains("diag.audioKbps"))
        // No personal media details.
        assertFalse("no title in diagnostics", diag.contains("title"))
        assertFalse("no channel in diagnostics", diag.contains("channel"))
        assertFalse("no url in diagnostics", diag.contains("url"))
    }

    @Test fun coverStatsExposed() {
        val cover = src("assets/cover.js")
        assertTrue("stats method on public API", cover.contains("stats: function"))
    }
}
