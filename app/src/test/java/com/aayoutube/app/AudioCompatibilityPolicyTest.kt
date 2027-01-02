package com.aayoutube.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AudioCompatibilityPolicyTest {
    @Test fun selectionIsClosedAndAutoIsTheDefault() {
        assertEquals("auto", FeatureFlags().audioCompatibility)
        assertEquals(listOf("auto", "aac-lc", "opus"), AudioCompatibilityPolicy.choices)
        for (choice in AudioCompatibilityPolicy.choices) assertEquals(choice, AudioCompatibilityPolicy.normalize(choice))
        for (invalid in listOf(null, "", "AAC", "AAC-LC", "opus ", "opus; codecs=x"))
            assertEquals("auto", AudioCompatibilityPolicy.normalize(invalid))
        assertEquals("Auto (default)", AudioCompatibilityPolicy.label("invalid"))
    }

    @Test fun jsonRoundTripKeepsOnlyValidatedPreferences() {
        for (choice in AudioCompatibilityPolicy.choices)
            assertEquals(choice, FeatureFlags(audioCompatibility = choice).toJson().getString("audioCompatibility"))
        assertEquals("auto", FeatureFlags(audioCompatibility = "unknown").toJson().getString("audioCompatibility"))
    }

    @Test fun preferenceIsValidatedAtReadWriteAndPageSerialization() {
        fun source(path: String) = listOf(File(path), File("../$path")).first { it.isFile }.readText()
        val flags = source("app/src/main/java/com/aayoutube/app/Features.kt")
        assertTrue(flags.contains("AudioCompatibilityPolicy.normalize(runCatching { prefs.getString(\"audioCompatibility\""))
        assertTrue(flags.contains("audioCompatibility = AudioCompatibilityPolicy.normalize(it.audioCompatibility)"))
        assertTrue(flags.contains(".putString(\"audioCompatibility\", n.audioCompatibility)"))
        assertTrue(flags.contains(".put(\"audioCompatibility\", AudioCompatibilityPolicy.normalize(audioCompatibility))"))
        val screen = source("app/src/main/java/com/aayoutube/app/Screens.kt")
        assertTrue(screen.contains("Choice(\"Audio compatibility\""))
        assertTrue(screen.contains("Quit and reopen the app to apply"))
        assertTrue(screen.contains("Features.update { it.copy(audioCompatibility = v) }"))
    }
}
