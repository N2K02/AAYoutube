package com.aayoutube.app

/**
 * One best-effort compatibility snapshot per media service instance.
 * It does not select modes, start playback, change app registration or poll.
 */
internal class MediaHostDiagnostics {
    companion object {
        const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"
        // Keep a conservative fallback for missing native libraries: diagnostic
        // labels become unavailable, never affect the media browser result.
        internal fun version(value: String?): String {
            val candidate = value?.trim() ?: return "unavailable"
            if (!NativeTimedText.available()) return "unavailable"
            return try {
                if (NativeTimedTextBridge.mediaVersionValid(candidate)) candidate else "unavailable"
            } catch (_: LinkageError) { "unavailable" }
            catch (_: SecurityException) { "unavailable" }
        }
    }

    private var recorded = false

    @Synchronized
    fun recordOnce(
        androidApi: Int,
        appVersion: String?,
        hostVersion: () -> String?,
        webViewVersion: () -> String?,
        log: (String) -> Unit,
    ) {
        if (recorded) return
        recorded = true
        // Independent failure handling: one inaccessible provider cannot hide the other.
        val host = readVersion(hostVersion)
        val webView = readVersion(webViewVersion)
        try {
            log("Native media environment: androidApi=$androidApi app=${version(appVersion)} " +
                "androidAuto=$host webView=$webView")
        } catch (_: RuntimeException) {
            // Diagnostics must not change the media browser connection result.
        }
    }

    private fun readVersion(read: () -> String?): String = try {
        version(read())
    } catch (_: Exception) {
        "unavailable"
    }
}
