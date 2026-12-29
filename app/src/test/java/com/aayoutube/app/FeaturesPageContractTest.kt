package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FeaturesPageContractTest {
    private fun source(path: String): String = listOf(File(path), File("../$path"))
        .firstOrNull { it.isFile }?.readText() ?: error("Missing $path")

    @Test fun playbackDisplaySwitchesAreStoredAndReachThePage() {
        val features = source("app/src/main/java/com/aayoutube/app/Features.kt")
        val screen = source("app/src/main/java/com/aayoutube/app/Screens.kt")
        val web = source("app/src/main/java/com/aayoutube/app/WebHost.kt")
        val js = source("app/src/main/assets/aay.js")
        // Persisted feature names and script-facing keys intentionally differ
        // for sponsorExtra; test the actual mapping.
        for ((stored, script) in listOf(
            "blockAds" to "blockAds",
            "hideShorts" to "hideShorts",
            "hidePromos" to "hidePromos",
            "backgroundPlay" to "backgroundPlay",
            "autoContinue" to "autoContinue",
            "sponsorBlock" to "sponsorBlock",
            "sponsorExtra" to "sbExtra",
            "returnDislike" to "returnDislike",
        )) {
            assertTrue("Missing persisted flag $stored", features.contains("putBoolean(\"$stored\""))
            assertTrue("Missing script option $script", features.contains(".put(\"$script\""))
        }
        assertTrue(features.contains("putBoolean(\"autoPip\""))
        assertTrue(features.contains("putInt(\"topMenuTimeoutSeconds\""))
        assertTrue(screen.contains("Video controls auto-hide"))
        assertTrue(screen.contains("TopMenuPolicy.options"))
        assertTrue(screen.contains("LaunchedEffect(snap.playing, flags.autoPip, playerMode, tab, inPip)"))
        assertTrue(web.contains("w.settings.textZoom = if (webDisplayId != Display.DEFAULT_DISPLAY) 100 else f.pageZoom"))
        val browse = source("app/src/main/java/com/aayoutube/app/BrowseHost.kt")
        assertTrue(browse.contains("w.settings.textZoom = if (browseDisplayId != android.view.Display.DEFAULT_DISPLAY) 100 else f.pageZoom"))
        assertTrue(web.contains("if (desktopChanged)"))
        assertTrue(screen.contains("Features.update { it.copy(pageZoom = z) }"))
        assertTrue(js.contains("A.config = function (c)"))
        assertTrue(js.contains("if (CFG.hidePromos) css += CSS_PROMO"))
        assertTrue(js.contains("if (CFG.hideShorts) css += CSS_SHORTS"))
        assertTrue(js.contains("if (CFG.blockAds) css += CSS_ADS"))
        // "Keep watching" off: the question is neither answered nor prevented.
        for (function in listOf("function keepWatching() {", "function stillHere(v) {"))
            assertTrue(js.substringAfter(function).trimStart().startsWith("if (BROWSE || CFG.autoContinue === false || PAUSED"))
    }

    @Test fun signOutOnlyAppearsWhenYouTubeConfirmedLogin() {
        val ui = source("app/src/main/java/com/aayoutube/app/Screens.kt")
        val features = ui.substringAfter("fun FeaturesPage()").substringBefore("// ---------------------------------------------------------------------------- update")
        assertTrue(features.contains("if (account == YouTubeAccountState.SIGNED_IN)"))
        assertTrue(features.contains("WebHost.clearSession()"))
        assertTrue(features.contains("enabled = f.sponsorBlock"))
        val host = source("app/src/main/java/com/aayoutube/app/WebHost.kt")
        assertTrue(host.contains("youtubeAccount.value = YouTubeAccountState.CHECKING"))
        assertTrue(host.contains("removeAllCookies {"))
        assertTrue(host.contains("BrowseHost.onSessionCleared()"))
        val script = source("app/src/main/assets/aay.js")
        assertTrue(script.contains("cfg.get('LOGGED_IN')"))
        assertTrue(script.contains("if (typeof signedIn !== 'boolean') return"))
        assertTrue(script.contains("if (CFG.hidePromos) css += CSS_OPEN_APP"))
        assertTrue(script.contains("oldSponsor !== CFG.sponsorBlock || oldExtra !== CFG.sbExtra"))
        assertTrue(script.contains("request !== sb.request"))
        assertTrue(script.contains("document.querySelectorAll('.aay-ryd')"))
        // A one-time 144p background cap is replaced with the persisted 720p
        // policy. An explicitly enabled saver is still honored off-screen.
        assertTrue(script.contains("if (bgSaverActive()) return BG_SAVER_QUALITY;"))
        assertTrue(script.contains("var BG_SAVER_DELAY = 60000, BG_SAVER_SCREEN_OFF_DELAY = 20000, BG_SAVER_QUALITY = 'tiny';"))
        assertTrue(script.contains("bgSaver.broken = true;"))
        assertTrue(script.contains("A.setBg = function (on, screenOff)"))
        assertTrue(script.contains("applyPreferredQuality();"))
        assertTrue(script.contains("writeYouTubeQuality(CFG.preferredQuality || 'hd720')"))
    }
}
