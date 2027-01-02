package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Regression guards for installation guidance; never alter video/music services. */
class AndroidAutoInstallHelpContractTest {
    private fun src(path: String): String =
        listOf(File(path), File("../$path")).first { it.isFile }.readText()

    private val help = src("app/src/main/java/com/aayoutube/app/AndroidAutoInstallHelp.kt")
    private val screens = src("app/src/main/java/com/aayoutube/app/Screens.kt")
    private val manifest = src("app/src/main/AndroidManifest.xml")

    @Test fun trustedProjectLinksAndExplanations() {
        assertTrue(help.contains("https://github.com/fcaronte/KingInstaller/releases"))
        assertTrue(help.contains("https://github.com/malebuffy/AAEnabler"))
        assertTrue(help.contains("https://github.com/N2K02/LocalAdb"))
        assertTrue(help.contains("https://github.com/GitMag/UnknownAuto/releases/latest"))
        assertEquals(4, AndroidAutoInstallHelp.installers.size)
        assertEquals(setOf("com.example.kinginstaller", "com.aaenabler.app",
            "dev.n2k02.localadb", "com.mag.unknownauto"),
            AndroidAutoInstallHelp.installers.map { it.packageName }.toSet())
        listOf("com.example.kinginstaller", "com.aaenabler.app",
            "dev.n2k02.localadb", "com.mag.unknownauto").forEach { packageId ->
            assertTrue(manifest.contains(packageId))
        }
        assertTrue(help.contains("normal ADB installation alone may not fix"))
        assertTrue(help.contains("installers.none { it.url == url }"))
    }

    @Test fun firstLaunchPromptAndSettingsAlwaysReachable() {
        assertTrue(help.contains("seen_version"))
        assertTrue(help.contains("dont_show_again"))
        assertTrue(help.contains("reported_missing_video"))
        assertTrue(help.contains("shouldPromptForVersion("))
        assertTrue(AndroidAutoInstallHelp.shouldPromptForVersion(-1, 100, false, false))
        assertFalse(AndroidAutoInstallHelp.shouldPromptForVersion(-1, 100, true, true))
        assertFalse(AndroidAutoInstallHelp.shouldPromptForVersion(100, 100, false, true))
        assertTrue(AndroidAutoInstallHelp.shouldPromptForVersion(100, 101, false, false))
        assertTrue(AndroidAutoInstallHelp.shouldPromptForVersion(100, 101, false, true))
        assertFalse(AndroidAutoInstallHelp.shouldPromptForVersion(100, 101, true, true))
        assertTrue(screens.contains("phoneDisplay && AndroidAutoInstallHelp.shouldPrompt"))
        assertTrue(screens.contains("onOpenGuide = { hide ->"))
        assertTrue(screens.contains("Tab.InstallationHelp -> AndroidAutoInstallationPage()"))
        assertTrue(screens.contains("\"Tools\" to listOf(Tab.InstallationHelp, Tab.Lyrics)"))
        assertTrue(screens.contains("onClick = { onSelect(destination) }"))
    }

    @Test fun visibleStatusIsNotMisrepresentedAndServiceRemainsUnchanged() {
        assertTrue(help.contains("cannot confirm that Android Auto will show or accept"))
        assertTrue(help.contains("videoServiceDeclaredAndEnabled"))
        assertTrue(help.contains("CATEGORY_PROJECTION"))
        assertTrue(manifest.contains("android:name=\".LegacyProjectionService\""))
        assertTrue(manifest.contains("android:name=\".PlaybackService\""))
    }

    @Test fun recordedInstallerIsSeparateFromProjectionVisibility() {
        val playStore = AndroidAutoInstallSource.fromInstaller("com.android.vending")
        val otherInstaller = AndroidAutoInstallSource.fromInstaller("com.android.packageinstaller")
        val noRecord = AndroidAutoInstallSource.fromInstaller(null)
        assertEquals(AndroidAutoInstallSource.PLAY_STORE_RECORDED, playStore)
        assertEquals(AndroidAutoInstallSource.OTHER_INSTALLER, otherInstaller)
        assertEquals(AndroidAutoInstallSource.NO_INSTALLER_RECORDED, noRecord)
        assertFalse(playStore.mayAffectDiscovery)
        assertTrue(otherInstaller.mayAffectDiscovery)
        assertTrue(noRecord.mayAffectDiscovery)
        assertFalse(AndroidAutoInstallSource.UNAVAILABLE.mayAffectDiscovery)
    }

    @Test fun updatesRetainExistingUpdaterAndOfferInstallerGuidance() {
        assertFalse(help.contains("Updating AAYouTube"))
        assertFalse(help.contains("Download the signed APK from the existing updater/release"))
        assertTrue(help.contains("N2K02DashboardPanel(Modifier.fillMaxWidth())"))
        assertTrue(help.contains("if (declared) N2K02DashboardTone.GOOD else N2K02DashboardTone.WARN"))
        assertTrue(help.contains("AndroidAutoInstallHelp.openLink(context, installer.url)"))
        assertTrue(help.contains("installer.description"))
        assertTrue(help.contains("if (installed)"))
        assertTrue(help.contains("AndroidAutoInstallHelp.isInstalled(context, installer)"))
        assertTrue(help.contains("Installed"))
        assertTrue(src("app/src/main/java/com/aayoutube/app/MainActivity.kt")
            .contains("AndroidAutoInstallHelp.refreshInstalledApps()"))
        assertFalse(help.contains("Text(\"Video visibility\""))
        assertFalse(help.contains("\"Mark Video as showing\""))
        assertFalse(help.contains("\"Video still missing\""))
        assertTrue(screens.contains("Tab.InstallationHelp -> \"Video not showing? Installation methods and updates\""))
        assertTrue(screens.contains("dev.n2k02.updater.N2K02UpdatePage("))
    }
}
