package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DashboardVisualContractTest {
    private fun source(name: String): String {
        val path="app/src/main/java/com/aayoutube/app/$name.kt"
        return listOf(File(path),File("../$path")).first{it.isFile}.readText()
    }
    @Test fun optInDashboardKeepsSharedThemeAndNativeMenu() {
        val theme=source("Theme")
        assertTrue(theme.contains("N2K02Theme { N2K02DashboardTheme(content = content) }"))
        assertTrue(theme.contains("N2K02TouchFeedback(enabled = false"))
        val screens=source("Screens")
        val menu=screens.substringAfter("private fun AAYoutubeSettingsMenu(").substringBefore("// ---------------------------------------------------------------------------- features")
        assertTrue(menu.contains("N2K02DashboardPanel("))
        assertTrue(menu.contains("N2K02DashboardSectionHeader("))
        assertTrue(menu.contains("heightIn(min = 48.dp)"))
        assertTrue(menu.contains(".clickable { onSelect(destination) }"))
        val features=screens.substringAfter("fun FeaturesPage()").substringBefore("private fun MapCardSetup(")
        assertTrue(features.contains("N2K02DashboardToggle("))
        assertTrue(features.contains("accessibilityLabel = title"))
        assertTrue(features.contains("Features.update { change(it, on) }"))
        val info=screens.substringAfter("fun InfoPage()").substringBefore("private fun ProjectedPhonePane")
        assertTrue(info.contains("N2K02DashboardStatusChip(r.value"))
        assertFalse(info.contains("Text(\"About\","))
    }
    @Test fun liveNightModeRefreshesPhoneSystemBarAppearanceOnly() {
        val main=source("MainActivity")
        val update=main.substringAfter("private fun updatePhoneSystemBarContrast(")
            .substringBefore("override fun onConfigurationChanged(")
        assertTrue(update.contains("if (!onPhoneScreen()) return"))
        assertTrue(update.contains("UI_MODE_NIGHT_MASK"))
        assertTrue(update.contains("isAppearanceLightStatusBars = !dark"))
        assertTrue(update.contains("isAppearanceLightNavigationBars = !dark"))
        assertFalse(update.contains(".hide(") || update.contains(".show("))
        val change=main.substringAfter("override fun onConfigurationChanged(").substringBefore("override fun onPictureInPicture")
        assertTrue(change.contains("updatePhoneSystemBarContrast(newConfig)"))
    }
}
