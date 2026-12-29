package com.aayoutube.app

import com.aayoutube.app.WebViewHealthPolicy.Input
import com.aayoutube.app.WebViewHealthPolicy.Status
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewHealthPolicyTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L
    private fun input(
        pkg: String? = WebViewHealthPolicy.STABLE_PACKAGE,
        version: String? = "150.0.7800.10",
        daysAgo: Long? = 3,
        docStart: Boolean = true,
    ) = Input(pkg, version, daysAgo?.let { now - it * day }, now, docStart)

    @Test fun majorIsParsedFromChromiumVersion() {
        assertEquals(150, WebViewHealthPolicy.major("150.0.7800.10"))
        assertEquals(144, WebViewHealthPolicy.major(" 144 "))
        assertNull(WebViewHealthPolicy.major(null))
        assertNull(WebViewHealthPolicy.major("beta"))
        assertNull(WebViewHealthPolicy.major("0.1"))
    }

    @Test fun daysSinceIgnoresMissingAndFutureTimes() {
        assertEquals(3L, WebViewHealthPolicy.daysSince(now - 3 * day, now))
        assertNull(WebViewHealthPolicy.daysSince(null, now))
        assertNull(WebViewHealthPolicy.daysSince(0, now))
        assertNull(WebViewHealthPolicy.daysSince(now + day, now))
    }

    @Test fun recentStableWebViewIsOk() {
        val r = WebViewHealthPolicy.evaluate(input())
        assertEquals(Status.OK, r.status)
        assertTrue(r.stable)
        assertFalse(r.needsAction)
    }

    @Test fun noUpdateForLongerThanStaleDaysAsksForUpdate() {
        assertEquals(Status.OK, WebViewHealthPolicy.evaluate(input(daysAgo = WebViewHealthPolicy.STALE_DAYS)).status)
        val r = WebViewHealthPolicy.evaluate(input(daysAgo = WebViewHealthPolicy.STALE_DAYS + 1))
        assertEquals(Status.STALE, r.status)
        assertTrue(r.needsAction)
        assertTrue(WebViewHealthPolicy.headline(r).contains("46 days"))
    }

    @Test fun oldMajorIsTooOldEvenIfRecentlyInstalled() {
        val r = WebViewHealthPolicy.evaluate(input(version = "119.0.6045.1", daysAgo = 1))
        assertEquals(Status.TOO_OLD, r.status)
        assertTrue(r.needsAction)
        assertEquals(Status.OK, WebViewHealthPolicy.evaluate(input(version = "120.0.1")).status)
    }

    @Test fun missingPageScriptFeatureNeedsAction() {
        assertEquals(Status.MISSING_FEATURE, WebViewHealthPolicy.evaluate(input(docStart = false)).status)
    }

    @Test fun unreadableVersionIsUnknownAndDoesNotNag() {
        val r = WebViewHealthPolicy.evaluate(input(pkg = null))
        assertEquals(Status.UNKNOWN, r.status)
        assertFalse(r.needsAction)
        assertEquals(Status.UNKNOWN, WebViewHealthPolicy.evaluate(input(version = null)).status)
    }

    @Test fun unknownUpdateTimeDoesNotCountAsStale() {
        assertEquals(Status.OK, WebViewHealthPolicy.evaluate(input(daysAgo = null)).status)
    }

    @Test fun nonStableProviderIsFlaggedInDetail() {
        val r = WebViewHealthPolicy.evaluate(input(pkg = "com.google.android.webview.beta"))
        assertEquals(Status.OK, r.status)
        assertFalse(r.stable)
        assertTrue(WebViewHealthPolicy.detail(r).contains("stable"))
    }

    @Test fun storeLinksAlwaysPointAtStableWebView() {
        val uris = WebViewHealthPolicy.storeUris()
        assertEquals("market://details?id=com.google.android.webview", uris[0])
        assertEquals("https://play.google.com/store/apps/details?id=com.google.android.webview", uris[1])
    }

    @Test fun webViewCardIsWiredIntoSettingsAndInfo() {
        val dir = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val screens = File(dir, "java/com/aayoutube/app/Screens.kt").readText()
        assertTrue(screens.contains("if (webView.needsAction) WebViewHealthCard(webView)"))
        assertTrue(screens.contains("WebViewHealthCard(remember { WebViewHealth.report(context) })"))
        assertTrue(screens.contains("WebViewHealth.act(context, report)"))
        val manifest = File(dir, "AndroidManifest.xml").readText()
        assertTrue(manifest.contains("<package android:name=\"com.google.android.webview\" />"))
    }

    @Test fun aHuaweiPhoneIsNotSentToGooglesWebView() {
        val huawei = input(pkg = "com.huawei.webview", version = "15.0.4.326", daysAgo = 900)
        val r = WebViewHealthPolicy.evaluate(huawei.copy(userAgent = "Mozilla/5.0 (Linux; Android 12) Chrome/114.0.5735.196 Mobile Safari/537.36"))
        assertEquals("the engine's version, not the maker's number", 114, r.major)
        assertEquals("nothing newer exists for it, so no warning", Status.OK, r.status)
        assertFalse(r.needsAction)
        assertTrue(WebViewHealthPolicy.headline(r).contains("114"))
        assertFalse(WebViewHealthPolicy.detail(r).contains("Play Store"))
        assertEquals("Choose WebView", WebViewHealthPolicy.action(r))
        val old = WebViewHealthPolicy.evaluate(huawei.copy(userAgent = "Chrome/99.0.4844.88"))
        assertEquals(Status.TOO_OLD, old.status)
        assertTrue(old.needsAction)
        assertFalse(WebViewHealthPolicy.detail(old).contains("Play Store"))
    }

    @Test fun googlesOwnWebViewsStillAskForTheUpdate() {
        for (pkg in listOf("com.google.android.webview", "com.google.android.webview.beta", "com.android.chrome", "com.android.webview")) {
            val r = WebViewHealthPolicy.evaluate(input(pkg = pkg, version = "114.0.1"))
            assertFalse(r.maker)
            assertEquals(Status.TOO_OLD, r.status)
            assertEquals("Update WebView", WebViewHealthPolicy.action(r))
        }
    }
}
