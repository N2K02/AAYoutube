package com.aayoutube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before
import org.junit.Assume.assumeTrue

class MediaHostDiagnosticsTest {
    @Before fun nativeLibrary() {
        if (System.getProperty("aay.requireNativeTimedText") == "true") {
            assertTrue("Required JNI library is missing", NativeTimedText.available())
        } else {
            assumeTrue(NativeTimedText.available())
        }
    }

    @Test fun recordsOnlyOncePerServiceInstance() {
        val diagnostics = MediaHostDiagnostics()
        val lines = mutableListOf<String>()
        var hostReads = 0
        var webReads = 0
        repeat(4) {
            diagnostics.recordOnce(37, "10.5-exp", { hostReads++; "16.1.123" },
                { webReads++; "145.0.1.2" }, { lines.add(it) })
        }
        assertEquals(1, hostReads)
        assertEquals(1, webReads)
        assertEquals(listOf("Native media environment: androidApi=37 app=10.5-exp " +
            "androidAuto=16.1.123 webView=145.0.1.2"), lines)
    }

    @Test fun inaccessibleHostDoesNotHideWebView() {
        val lines = mutableListOf<String>()
        MediaHostDiagnostics().recordOnce(26, "10.5", { throw SecurityException("private") },
            { "145.0.1.2" }, { lines.add(it) })
        assertTrue(lines.single().contains("androidAuto=unavailable webView=145.0.1.2"))
        assertFalse(lines.single().contains("private"))
    }

    @Test fun absentWebViewDoesNotHideHost() {
        val lines = mutableListOf<String>()
        MediaHostDiagnostics().recordOnce(37, null, { "16.1" }, { null }, { lines.add(it) })
        assertEquals("Native media environment: androidApi=37 app=unavailable androidAuto=16.1 webView=unavailable",
            lines.single())
    }

    @Test fun malformedVersionsCannotInjectLogFields() {
        listOf(null, "", " ", "16.1\nsecret=x", "https://example.com", "x".repeat(81)).forEach {
            assertEquals("unavailable", MediaHostDiagnostics.version(it))
        }
        assertEquals("16.1 (release)", MediaHostDiagnostics.version(" 16.1 (release) "))
    }

    @Test fun failingLoggerDoesNotBreakConnectionOrRetryRepeatedly() {
        val diagnostics = MediaHostDiagnostics()
        var attempts = 0
        repeat(2) {
            diagnostics.recordOnce(37, "10.5", { "16.1" }, { "145.0" }) {
                attempts++
                throw IllegalStateException("unavailable")
            }
        }
        assertEquals(1, attempts)
    }

    @Test fun newServiceInstanceCanRecordFreshVersions() {
        val lines = mutableListOf<String>()
        listOf("16.1", "16.2").forEach { host ->
            MediaHostDiagnostics().recordOnce(37, "10.5", { host }, { "145.0" }, { lines.add(it) })
        }
        assertEquals(2, lines.size)
        assertTrue(lines[1].contains("androidAuto=16.2"))
    }
}
