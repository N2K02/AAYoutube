package com.aayoutube.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.WebSettings
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Is the phone's WebView current enough? Apps cannot ship their own Chromium WebView, so the app
 * checks the installed one and sends the user to the Play Store page of the stable Google WebView.
 */
internal object WebViewHealthPolicy {
    const val STABLE_PACKAGE = "com.google.android.webview"
    /** Oldest Chromium major the app is tested against; older builds miss page-script features. */
    const val MIN_MAJOR = 120
    /**
     * Phones without Google services run apps on their maker's WebView only. Google's can be installed and
     * updated there, but Android does not hand it to apps. Huawei's stops at 114, and the emulator check
     * passes with 113.
     */
    const val MAKER_MIN_MAJOR = 113
    private val GOOGLE = listOf("com.google.android.webview", "com.android.webview", "com.android.chrome", "com.chrome.")
    /** Stable WebView ships about every 4 weeks; no update for this long means updates are stuck. */
    const val STALE_DAYS = 45L
    private const val DAY_MS = 24L * 60 * 60 * 1000

    enum class Status { OK, STALE, TOO_OLD, MISSING_FEATURE, UNKNOWN }

    data class Input(
        val packageName: String?,
        val versionName: String?,
        val lastUpdateMs: Long?,
        val nowMs: Long,
        val documentStartScript: Boolean,
        /** "Chrome/114.0..." of the engine itself; a maker may number its package differently. */
        val userAgent: String? = null,
    )

    data class Report(val status: Status, val major: Int?, val daysSinceUpdate: Long?, val stable: Boolean,
        val maker: Boolean = false) {
        val needsAction get() = status == Status.STALE || status == Status.TOO_OLD || status == Status.MISSING_FEATURE
    }

    fun major(versionName: String?): Int? =
        versionName?.trim()?.substringBefore('.')?.toIntOrNull()?.takeIf { it > 0 }

    fun engineMajor(userAgent: String?): Int? =
        userAgent?.let { Regex("Chrome/(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it > 0 }

    fun fromMaker(packageName: String?): Boolean =
        !packageName.isNullOrBlank() && GOOGLE.none { packageName.startsWith(it) }

    fun daysSince(lastUpdateMs: Long?, nowMs: Long): Long? =
        lastUpdateMs?.takeIf { it > 0 && it <= nowMs }?.let { (nowMs - it) / DAY_MS }

    fun evaluate(i: Input): Report {
        val major = engineMajor(i.userAgent) ?: major(i.versionName)
        val maker = fromMaker(i.packageName)
        val days = daysSince(i.lastUpdateMs, i.nowMs)
        val stable = i.packageName == STABLE_PACKAGE
        val status = NativeMediaPolicy.call(24, NativeMediaPolicy.flags(!i.packageName.isNullOrBlank(), maker,
            i.documentStartScript), major?.toLong() ?: 0L, days ?: -1L)?.toInt()?.let { Status.entries.getOrNull(it) }
            ?: when {
            i.packageName.isNullOrBlank() || major == null -> Status.UNKNOWN
            major < (if (maker) MAKER_MIN_MAJOR else MIN_MAJOR) -> Status.TOO_OLD
            !i.documentStartScript -> Status.MISSING_FEATURE
            !maker && days != null && days > STALE_DAYS -> Status.STALE
            else -> Status.OK
        }
        return Report(status, major, days, stable, maker)
    }

    fun headline(r: Report): String = when (r.status) {
        Status.OK -> if (r.maker) "WebView ${r.major} from the phone's maker" else "WebView is up to date"
        Status.STALE -> "WebView has not updated in ${r.daysSinceUpdate} days"
        Status.TOO_OLD -> "WebView ${r.major} is too old (needs ${if (r.maker) MAKER_MIN_MAJOR else MIN_MAJOR}+)"
        Status.MISSING_FEATURE -> "WebView is missing features the app needs"
        Status.UNKNOWN -> "WebView version unknown"
    }

    fun detail(r: Report): String = if (r.maker) MAKER_DETAIL + (if (r.needsAction)
        " This one is too old for some of the app's features. The maker's app store or a system update may have a newer one."
        else " The app works with this one.") else when (r.status) {
        Status.OK -> if (r.stable) "Google WebView (stable), updated by the Play Store."
            else "Not the stable Google WebView. Stable is recommended."
        Status.STALE, Status.TOO_OLD, Status.MISSING_FEATURE ->
            "Video playback, ad blocking and the car screen depend on it. Update Android System WebView in the Play Store."
        Status.UNKNOWN -> "Could not read the WebView version. Check Android System WebView in the Play Store."
    }

    private const val MAKER_DETAIL = "This phone runs apps on its maker's own WebView. Updating Google's does not change it, " +
        "unless the phone lets you choose Google's."

    fun action(r: Report): String = if (r.maker) "Choose WebView" else "Update WebView"

    fun storeUris(pkg: String = STABLE_PACKAGE): List<String> = listOf(
        "market://details?id=$pkg",
        "https://play.google.com/store/apps/details?id=$pkg",
    )
}

/** Device side of [WebViewHealthPolicy]. */
internal object WebViewHealth {
    fun report(context: Context): WebViewHealthPolicy.Report {
        val pkg = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull()
        val lastUpdate = pkg?.lastUpdateTime?.takeIf { it > 0 } ?: runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(pkg?.packageName ?: WebViewHealthPolicy.STABLE_PACKAGE, 0).lastUpdateTime
        }.getOrNull()
        return WebViewHealthPolicy.evaluate(
            WebViewHealthPolicy.Input(
                packageName = pkg?.packageName,
                versionName = pkg?.versionName,
                lastUpdateMs = lastUpdate,
                nowMs = System.currentTimeMillis(),
                userAgent = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull(),
                documentStartScript = runCatching {
                    WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                }.getOrDefault(false),
            ),
        )
    }

    fun act(context: Context, report: WebViewHealthPolicy.Report) {
        if (!report.maker) return openStore(context)
        // Android's list of the WebViews that this phone accepts, or the developer options around it.
        for (action in listOf("android.settings.WEBVIEW_SETTINGS", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) {
            if (runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    /** Opens the stable Google WebView in the Play Store (web page if the store app is missing). */
    fun openStore(context: Context) {
        for (uri in WebViewHealthPolicy.storeUris()) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { context.startActivity(intent); return } catch (_: ActivityNotFoundException) {}
        }
    }
}
