package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Taps vibrate the phone through the shared theme, but not taps on the car's own screen. */
class CarTouchFeedbackContractTest {
    private fun source(name: String) = listOf(File("src/main/java/com/aayoutube/app"), File("app/src/main/java/com/aayoutube/app"))
        .first { it.isDirectory }.resolve(name).readText()

    @Test fun carScreensStayStillAndThePhoneVibrates() {
        for (name in listOf("LegacyProjectionActivity.kt", "FullscreenCarPresentation.kt")) {
            assertTrue(name, source(name).contains("setContent { AAYoutubeCarTheme {"))
        }
        assertTrue(source("Theme.kt").contains("N2K02TouchFeedback(enabled = false, content = content)"))
        assertTrue(source("MainActivity.kt").contains("setContent { AAYoutubeTheme {"))
    }
}
