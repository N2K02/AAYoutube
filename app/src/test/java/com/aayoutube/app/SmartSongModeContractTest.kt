package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** The old persisted setting now selects simple single-stream quality switching. */
class SmartSongModeContractTest {
    private fun src(path: String) = listOf(File("src/main/$path"), File("app/src/main/$path")).first { it.isFile }.readText()

    @Test fun backgroundQualityUsesExistingPreferenceAndRequiresBackgroundPlay() {
        assertTrue(FeatureFlags().smartSongMode)
        val row = src("java/com/aayoutube/app/Screens.kt").substringAfter("Toggle(\"Low background video quality\"").substringBefore("\n")
        assertTrue(row.contains("enabled = f.backgroundPlay") && row.contains("copy(smartSongMode = v)"))
        assertTrue(src("assets/aay.js").contains("CFG.smartSongMode !== false && CFG.backgroundPlay !== false"))
    }

    @Test fun singleStreamNeverInjectsOrStartsAudioCopy() {
        val host = src("java/com/aayoutube/app/WebHost.kt")
        val js = src("assets/aay.js")
        assertFalse(host.contains("asset(\"cover.js\")"))
        assertFalse(host.contains("SmartSongController("))
        assertFalse(js.contains("__aayCover"))
        assertFalse(js.contains("changeCovered("))
        assertFalse(js.contains("cover.standby("))
        assertTrue(host.contains("backgroundQualityActive()"))
    }

    @Test fun visibilityAllowsMeasuredDecoderFallbackAndPreservesQuality() {
        val host = src("java/com/aayoutube/app/WebHost.kt")
        val js = src("assets/aay.js")
        assertFalse(host.contains("!Features.current.smartSongMode && UnseenVideoPolicy.mayHide"))
        assertTrue(host.contains("UnseenVideoPolicy.mayHide(shown, inPip.value, carDisplay || carProjectionActive(), Features.current.backgroundPlay)"))
        assertTrue(js.contains("if (decodeSession || decodeCheck) return 'independent track pending or active'"))
        assertFalse(js.contains("if (songModeOn()) return 'single stream'"))
        assertTrue(host.contains("__aay.setBg("))
        val bg = js.substringAfter("A.setBg = function").substringBefore("\n  };")
        assertTrue(bg.contains("applyPreferredQuality();"))
        assertTrue(js.contains("if (songWanted()) return song.dry === qualityVideoId() ? 'tiny' : capForDevice(unseenTier());"))
    }
}
