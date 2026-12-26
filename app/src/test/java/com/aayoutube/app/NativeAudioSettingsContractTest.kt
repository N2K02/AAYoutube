package com.aayoutube.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeAudioSettingsContractTest {
    private fun source(name: String): String {
        val path = "app/src/main/java/com/aayoutube/app/$name.kt"
        return listOf(File(path), File("../$path")).first { it.isFile }.readText()
    }

    @Test fun nativeAudioPageRetainsOnlyTheOnDeviceSourceControls() {
        val page = source("Screens").substringAfter("private fun NativeAudioPage()")
            .substringBefore("// ---------------------------------------------------------------------------- update")
        assertEquals(3, Regex("""\bCard\s*\{""").findAll(page).count())
        assertTrue(page.contains("checked = flags.nativeAudio"))
        assertTrue(page.contains("checked = flags.localSabr"))
        assertFalse(page.contains("OutlinedTextField"))
        assertFalse(page.contains("nativeAudioProviderUrl"))
    }

    @Test fun upgradeClearsLegacyResolverAndDoesNotReloadOrSaveIt() {
        val features = source("Features")
        val key = "nativeAudioProviderUrl"
        assertEquals(2, Regex(key).findAll(features).count())
        assertTrue(features.contains("prefs.edit().remove(\"$key\").apply()"))
        assertTrue(features.contains("localSabr = prefs.getBoolean(\"localSabr\", false)"))
    }

    @Test fun providerSyncSelectsLocalSabrOrResetsToWebFallback() {
        val native = source("NativePlayback")
        val sync = native.substringAfter("private fun syncProvider()").substringBefore("private fun audioOnlyAllowed()")
        assertTrue(sync.contains("val localSabr = Features.current.localSabr"))
        assertTrue(sync.contains("if (localSabr) StreamProviders.register(LocalSabrProvider()) else StreamProviders.reset()"))
        assertFalse(native.contains("AuthorizedAudioProvider"))
        assertFalse(native.contains("nativeAudioProviderUrl"))
    }
}
