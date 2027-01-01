package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Performance guard: background audio must not require background visual DOM updates. */
class BackgroundDomPerformanceContractTest {
    private val script by lazy {
        listOf(File("app/src/main/assets/aay.js"), File("../app/src/main/assets/aay.js"))
            .first { it.isFile }.readText()
    }

    @Test fun backgroundSkipsVisualWorkButRetainsMediaBinding() {
        val tick = script.substringAfter("function tick() {").substringBefore("function schedTick()")
        assertTrue(tick.contains("if (v) bind(v);"))
        assertTrue(tick.contains("if (v && !BROWSE && (!A.audioOnly || A.backgroundAudioMode || songWanted()) && A.applyQuality) A.applyQuality();"))
        val guard = "if ((A.isBg || A.audioOnly) && !A.inPip && !A.isCar) return;"
        assertTrue(tick.contains(guard))
        assertTrue(tick.indexOf(guard) < tick.indexOf("skipAd();"))
        assertTrue(tick.indexOf(guard) < tick.indexOf("updateCenterTransport(v);"))
        assertTrue("media binding precedes the visual guard", tick.indexOf("if (v) bind(v);") < tick.indexOf(guard))
    }

    @Test fun backgroundSkipsRedundantUiPositionReports() {
        assertTrue(script.contains("if (BROWSE || pageHidden()) return;"))
        assertTrue(script.contains("if (v && !v.paused && !v.seeking && v.readyState >= 3) schedReport(0);"))
    }

    @Test fun throttledDomTraversalDoesNotDisableImmediatePlaybackRecovery() {
        assertTrue(script.contains("new MutationObserver(function (records) {"))
        assertTrue(script.contains("perf.mutations += records ? records.length : 1;"))
        assertTrue(script.contains("setInterval(backgroundWatchdog, 5000)"))
        assertTrue(script.contains("window.addEventListener('yt-navigate-finish'"))
    }

    @Test fun foregroundRechecksDomAndBackgroundRecoveryContinues() {
        assertTrue(script.contains("if (wasBg && !A.isBg) schedTick();"))
        assertTrue(script.contains("setInterval(backgroundWatchdog, 5000)"))
        assertTrue(script.contains("setInterval(sendLyricClock, 250)"))
        assertTrue(script.contains("setInterval(tick, 12000)"))
        assertTrue(script.contains("if (tickTimer || (pageHidden() && hiddenTickTimer)) return;"))
        assertTrue(script.contains("if (!dry.timer) dryCheck();"))
        assertTrue(script.contains("((A.isBg || A.audioOnly) && !A.inPip && !A.isCar) ? 12000 : 1800"))
        assertTrue(script.contains("Date.now() - lastNonCriticalDomAt >= 8000"))
    }
}
