package com.aayoutube.app

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** Background playback defaults to a single stream with a lower picture tier. */
class BackgroundAudioDefaultTest {
    private var root = File(System.getProperty("user.dir")!!)
        .let { if (File(it, "app/src/main").isDirectory) it else it.parentFile }
    private fun src(path: String) = File(root, "app/src/main/$path").readText()

    /** Just enough of SharedPreferences: a map that remembers how often it was written. */
    private class Store(vararg start: Pair<String, Any>) {
        val values = mutableMapOf(*start)
        var writes = 0
        private val removed = mutableListOf<String>()
        private val editor: SharedPreferences.Editor = proxy { self, name, args ->
            when (name) {
                "remove" -> { removed += args[0] as String; self }
                "apply" -> { writes++; removed.forEach(values::remove); Unit }
                else -> error(name)
            }
        }
        val prefs: SharedPreferences = proxy { _, name, args ->
            when (name) {
                "contains" -> args[0] in values
                "edit" -> editor
                else -> error(name)
            }
        }
        private inline fun <reified T> proxy(crossinline call: (Any, String, Array<Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
                call(self, method.name, args ?: emptyArray()).takeIf { method.returnType != Void.TYPE }
            } as T
    }

    @Test fun oldSwitchesAreForgottenWhateverTheySaid() {
        val old = Store("lowQuality" to false, "qualityPolicyV2" to true, "qualityPolicyV3" to true, "nativeAudio" to true,
            "localSabr" to true, "nativeAudioProviderUrl" to "x", "videoCodec" to "vp9",
            "backgroundPlay" to false, "preferredQuality" to "hd1080", "autoPip" to false)
        RetiredSettings.clean(old.prefs)
        assertEquals(mapOf("backgroundPlay" to false, "preferredQuality" to "hd1080", "autoPip" to false), old.values)
        RetiredSettings.clean(old.prefs)
        assertEquals("nothing is written once they are gone", 1, old.writes)
    }

    @Test fun aNewInstallPlaysOnInTheBackgroundWithLowQuality() {
        assertTrue(FeatureFlags().backgroundPlay)
        assertTrue(FeatureFlags().smartSongMode)
        assertTrue(FeatureFlags().suspendBackgroundVideo)
        assertTrue(FeatureFlags().toJson().getBoolean("suspendBackgroundVideo"))
        assertFalse(FeatureFlags(suspendBackgroundVideo = false).toJson().getBoolean("suspendBackgroundVideo"))
        assertTrue(UnseenVideoPolicy.mayHide(shown = false, inPip = false, car = false, FeatureFlags().backgroundPlay))
        val json = FeatureFlags().toJson()
        for (gone in listOf("lowQuality", "nativeAudio", "localSabr")) assertFalse(gone, json.has(gone))
    }

    @Test fun backgroundQualityKeepsOnePlayerAndRetiresOldAudioOptions() {
        val screens = src("java/com/aayoutube/app/Screens.kt")
        for (gone in listOf("Native audio", "SABR", "Save battery in background", "Media3")) assertFalse(gone, screens.contains(gone))
        assertTrue(screens.contains("Low background video quality"))
        assertFalse(screens.contains("The unseen video is not decoded"))
        val host = src("java/com/aayoutube/app/WebHost.kt")
        assertTrue(host.contains("UnseenVideoPolicy.mayHide(shown, inPip.value, carDisplay || carProjectionActive(), Features.current.backgroundPlay)"))
        assertFalse(host.contains("asset(\"cover.js\")"))
        assertTrue(src("java/com/aayoutube/app/Features.kt").contains("RetiredSettings.clean(prefs)"))
        assertFalse(src("assets/aay.js").contains("CFG.lowQuality"))
    }

    @Test fun thePageMeterIsOnlyInExperimentalBuilds() {
        assertTrue(src("java/com/aayoutube/app/WebHost.kt")
            .contains("(if (BuildConfig.DEBUG) asset(\"page-meter.js\") else \"\") + asset(\"aay.js\")"))
    }
}
