package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** What the page scripts do with it is tested in miniplayer.test.cjs and cover.test.cjs. */
class SongModeTest {
    private fun src(path: String) = listOf(File("src/main/$path"), File("app/src/main/$path")).first { it.isFile }.readText()

    @Test fun itIsOnUnlessSwitchedOffAndNeedsBackgroundPlay() {
        assertTrue(FeatureFlags().songMode)
        val row = src("java/com/aayoutube/app/Screens.kt").substringAfter("Toggle(\"Song mode\"").substringBefore("\n")
        assertTrue(row.contains("enabled = f.backgroundPlay") && row.contains("copy(songMode = v)"))
        assertTrue(src("assets/aay.js").contains("CFG.songMode !== false && CFG.backgroundPlay !== false"))
    }

    @Test fun theSoundIsCopiedFromTheFirstPieceOn() {
        // Before aay.js and YouTube: a header that was missed cannot be had again, and its listeners must be the first.
        val script = src("java/com/aayoutube/app/WebHost.kt").substringAfter("internal fun script(): String {").substringBefore("\n    }")
        assertTrue(script.contains("asset(\"cover.js\") + "))
        assertTrue(script.indexOf("asset(\"cover.js\")") < script.indexOf("asset(\"aay.js\")"))
    }

    @Test fun aPageKnowsFromItsStartThatNobodyLooks() {
        val host = src("java/com/aayoutube/app/WebHost.kt")
        assertTrue(host.contains("\";window.__AAY_UNSEEN=\" + backgroundWebAudio()"))
        assertTrue("and is told again when that changes",
            host.contains("private fun scriptPlace() = Triple(carDisplay || carShown, carAudioRetained.value, backgroundWebAudio())"))
    }

    @Test fun nothingOfTheSoundLeavesThePage() {
        val cover = src("assets/cover.js")
        for (way in listOf("fetch(", "XMLHttpRequest", "localStorage", "indexedDB", "AAYNative", "sendBeacon", "caches"))
            assertFalse(way, cover.contains(way))
    }
}
