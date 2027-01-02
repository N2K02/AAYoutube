package com.aayoutube.app
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
class SettingsConsistencyContractTest {
    private fun src(p: String) = listOf(File(p), File("../$p")).first { it.isFile }.readText()
    @Test fun settingsHaveLyricsAndUpdatesWithoutInAppLogs() {
        val ui = src("app/src/main/java/com/aayoutube/app/Screens.kt")
        assertTrue(ui.contains("\"Playback\" to listOf(Tab.Features, Tab.SleepTimer)"))
        assertTrue(ui.contains("\"Tools\" to listOf(Tab.InstallationHelp, Tab.Lyrics)"))
        assertTrue(ui.contains("\"App\" to listOf(Tab.Info, Tab.Update)"))
        assertTrue(ui.contains("N2K02SettingsDivider()"))
        assertTrue(ui.contains("if (index > 0) N2K02SettingsDivider()"))
        assertFalse(ui.contains("Tab.Logs"))
    }
    @Test fun logcatRemainsAvailableAcrossProcesses() {
        val app = src("app/src/main/java/com/aayoutube/app/AAYoutubeApp.kt")
        val log = src("app/src/main/java/com/aayoutube/app/AppLog.kt")
        assertTrue(app.contains("AppLog.init(this)"))
        assertTrue(log.contains("Log.i(\"AAYouTube-CAR\""))
        assertFalse(log.contains("appendText("))
        assertFalse(src("app/src/main/AndroidManifest.xml").contains("CrashJournalProvider"))
    }
}
