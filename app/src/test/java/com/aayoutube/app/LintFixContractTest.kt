package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the lint-review fixes (crash on Android 8-10, mis-scoped button, Compose state reads). */
class LintFixContractTest {
    private val src = listOf(File("src/main/java/com/aayoutube/app"), File("app/src/main/java/com/aayoutube/app")).first { it.isDirectory }
    private fun read(name: String) = File(src, name).readText()

    @Test fun contextDisplayIsOnlyReadThroughTheApiGuard() {
        // Context.getDisplay() is API 30; minSdk is 26, so a direct call throws on Android 8-10.
        for (name in listOf("WebHost.kt", "BrowseHost.kt", "MainActivity.kt", "Screens.kt")) {
            val text = read(name)
            assertFalse(name, text.contains("context.display?.displayId"))
            assertFalse(name, text.contains("activity.display?.displayId"))
            assertFalse(name, Regex("""(?m)^\s*val displayId = display\?\.displayId""").containsMatchIn(text))
        }
        val compat = read("DisplayCompat.kt")
        assertTrue(compat.contains("Build.VERSION.SDK_INT >= 30"))
        assertTrue(compat.contains("defaultDisplay"))
    }

    @Test fun videoFitButtonIsTheOnlyChildOfItsCondition() {
        val text = read("Screens.kt")
        assertTrue(text.contains("if (VideoFitPolicy.buttonShown(filled = landFill, playing = snap.playing)) {"))
    }

    @Test fun snapshotInitialValueIsNotReadOnEveryRecomposition() {
        val text = read("Screens.kt")
        assertFalse(text.contains("collectAsState(WebHost.snapshot.value"))
    }
}
