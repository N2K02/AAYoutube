package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Header-only lyrics button: source contract; UI/audio playback still needs device checks. */
class LyricsHeaderContractTest {
    private fun read(path: String): String =
        listOf(File(path), File("../$path")).firstOrNull { it.isFile }?.readText()
            ?: error("Missing $path")

    @Test fun lyricsIconPrecedesSettingsInSingleHeader() {
        val ui = read("app/src/main/java/com/aayoutube/app/Screens.kt")
        val header = ui.substringAfter("private fun AAYoutubePageHeader(").substringBefore("fun AppRoot(")
        assertTrue(header.contains("Icons.Filled.MusicNote"))
        assertTrue(header.contains("enabled = lyricsAvailable"))
        assertTrue(header.contains("onClick = onLyrics"))
        // On the video rail, Lyrics comes before Settings and Quit.
        val rail = ui.substringAfter("// App-owned watch header overlays the WebView").substringBefore("if (lyricsOnScreen) {")
        assertTrue(rail.indexOf("Icons.Filled.MusicNote") in 0 until rail.indexOf("Icons.Filled.Settings"))
        assertTrue(rail.indexOf("Icons.Filled.Settings") < rail.indexOf("Icons.Rounded.PowerSettingsNew"))
        assertTrue(header.contains("contentDescription = if (lyricsAvailable)"))
        assertFalse(ui.contains("LyricsFloatingButton("))
    }

    @Test fun lookupRunsWithoutShowingOverlayAndOnlyEnablesAfterResult() {
        val ui = read("app/src/main/java/com/aayoutube/app/Screens.kt")
        val root = ui.substringAfter("fun AppRoot(").substringBefore("// ---------------------------------------------------------------------------- web")
        assertTrue(root.contains("LyricsProviders.fetch(context, requestSnap)"))
        assertTrue(root.contains("val lyricsAvailable = lyricsRequest != null"))
        assertTrue(root.contains("foundLyrics.foundFor(lyricsRequest.videoId)"))
        assertTrue(root.contains("remember(lyricsRequest) { mutableStateOf(LyricsContent()) }"))
        assertTrue(root.contains("selectedWatchVideoId by WebHost.selectedWatchVideoId.collectAsState()"))
        assertTrue(root.contains("lyricsOnScreen = lyricsAvailable && lyricsShown"))
        assertTrue(root.contains("playerMode == WebHost.PlayerMode.FULL"))
        assertTrue(root.contains("lyricsOpenedForVideo by remember(selectedWatchVideoId)"))
        assertTrue(root.contains("lyricsShown && lyricsOpenedForVideo"))
        assertTrue(root.contains("LyricsPrefs.set(context, \"show\", lyricsOpenedForVideo)"))
        val overlay = read("app/src/main/java/com/aayoutube/app/Lyrics.kt")
        assertFalse(overlay.substringAfter("internal fun LyricsOverlay(").contains("LyricsProviders.fetch(context, snap)"))
        assertFalse(overlay.contains("internal fun LyricsFloatingButton("))
        assertTrue(root.contains("val timed = lyricsOnScreen && foundLyrics.lines.isNotEmpty()"))
        // Also off while the app itself is not visible.
        assertTrue(root.contains("WebHost.setLyricsTracking(timed && source.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))"))
        assertTrue(Regex("lyricsLifecycle\\.removeObserver\\(observer\\)\\s+WebHost\\.setLyricsTracking\\(false\\)").containsMatchIn(root))
        assertTrue(overlay.contains("clock.positionFor(snap.id, tickAt, offsetMs)"))
        assertTrue(overlay.contains("LaunchedEffect(snap.id, offsetMs, lines, lifecycleOwner)"))
        assertTrue(overlay.contains("Crossfade(targetState = index"))
    }

    @Test fun browserDoesNotInjectAnotherSettingsOrMenuEntry() {
        val js = read("app/src/main/assets/aay.js")
        assertFalse(js.contains("installHtmlMenu"))
        assertFalse(js.contains("aay-html-menu"))
        assertFalse(js.contains("persistentNavigation"))
        assertFalse(js.contains("openMenu()"))
        val web = read("app/src/main/java/com/aayoutube/app/WebHost.kt")
        assertFalse(web.contains("htmlMenuTap"))
    }

    @Test fun onlyResolvedLyricsEnableTheIcon() {
        val key = "video|track|artist"
        assertFalse(LyricsContent(key).foundFor(key))
        assertFalse(LyricsContent("other", listOf(LyricLine(0, "lyric"))).foundFor(key))
        assertFalse(LyricsContent(key, plain = "  ").foundFor(key))
        assertTrue(LyricsContent(key, listOf(LyricLine(0, "lyric"))).foundFor(key))
        assertTrue(LyricsContent(key, plain = "plain lyric").foundFor(key))
    }
}
