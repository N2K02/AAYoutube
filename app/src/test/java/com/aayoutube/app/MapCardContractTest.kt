package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class MapCardContractTest {
    private fun source(path: String): String = listOf(File(path), File("../$path"))
        .firstOrNull { it.isFile }?.readText() ?: error("Missing $path")
    private fun kotlin(name: String) = source("app/src/main/java/com/aayoutube/app/$name.kt")

    @Test fun offUntilItIsSwitchedOn() {
        assertFalse(FeatureFlags().mapCard)
        val features = kotlin("Features")
        assertTrue(features.contains("putBoolean(\"mapCard\", n.mapCard)"))
        assertTrue(features.contains("prefs.getBoolean(\"mapCard\", d.mapCard)"))
        // Off: the card's code ends before anything is made, and Android's question isn't asked.
        val card = kotlin("CarMapCard").substringAfter("fun CarMapCard(").substringAfter("{\n")
        assertTrue(card.trimStart().startsWith("val flags by Features.state.collectAsState()\n    if (!flags.mapCard) return"))
        assertTrue(kotlin("MapShare").contains("mayOpenQuestion(Features.current.mapCard, "))
        assertTrue(kotlin("WebHost").contains("if (!on) MapShare.off(app)"))
    }

    @Test fun nothingOpensAMapWithoutAVideoInTheCar() {
        // Android's question is the only way to a map app, and it is behind the check.
        val share = kotlin("MapShare")
        assertEquals(1, Regex("answer\\.launch\\(").findAll(share).count())
        val opens = share.substringAfter("override fun onCreate(")
        assertTrue(opens.indexOf("mayOpenQuestion(") in 0 until opens.indexOf("answer.launch("))
        for (file in listOf("MapShare", "RunningMap", "CarMapCard", "Screens", "WebHost"))
            for (word in listOf("com.waze", "com.google.android.apps.maps", "getLaunchIntentForPackage", "google.navigation:"))
                assertFalse("$file: $word", kotlin(file).contains(word))
        // The note goes with the video, and with the car's screen.
        val card = kotlin("CarMapCard")
        assertTrue(card.contains("if (asks) MapShare.ask(it) else MapShare.askNoMore(it)"))
        assertTrue(card.substringAfter("onDispose {").substringBefore("\n    }\n").contains("MapShare.askNoMore("))
    }

    @Test fun bothWaysOntoTheCarsScreenHaveIt() {
        for (screen in listOf("LegacyProjectionActivity", "FullscreenCarPresentation"))
            assertTrue(screen, kotlin(screen).contains("CarMapCard(carToken, Modifier.zIndex(15f))"))
    }

    @Test fun asksForNothingMoreThanAndroidsOwnQuestion() {
        val manifest = source("app/src/main/AndroidManifest.xml")
        for (word in listOf("LOCATION", "NotificationListener", "SYSTEM_ALERT_WINDOW", "CAPTURE_VIDEO_OUTPUT"))
            assertFalse(word, manifest.contains(word))
        val service = manifest.substringAfter("android:name=\".MapShareService\"").substringBefore("/>")
        assertTrue(service.contains("android:exported=\"false\""))
        assertTrue(service.contains("android:foregroundServiceType=\"mediaProjection\""))
        assertTrue(manifest.substringAfter("android:name=\".MapShareActivity\"").substringBefore("/>").contains("android:exported=\"false\""))
    }

    @Test fun thePictureStaysInTheCard() {
        for (name in listOf("RunningMap", "MapShare", "CarMapCard")) {
            val code = kotlin(name)
            for (word in listOf("MediaRecorder", "MediaCodec", "PixelCopy", "getBitmap", "compress("))
                assertFalse("$name: $word", code.contains(word))
            // The one place that gets pictures without a card gives them back unread.
            for (use in Regex("acquire\\w+Image\\(\\)\\S*").findAll(code)) assertEquals("acquireLatestImage()?.close()", use.value)
        }
    }

    @Test fun aMapThatWasAwayComesBack() {
        val code = kotlin("RunningMap")
        // Android only tells whether the shared app is seen while the display has a surface to draw into.
        assertFalse(code.contains("surface = null }"))
        assertTrue(code.substringAfter("fun hide(").substringBefore("\n    }\n").contains("draw(idle.surface"))
    }
}
