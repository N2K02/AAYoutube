package com.aayoutube.app

/**
 * One best-effort compatibility snapshot per media service instance.
 * It does not select modes, start playback, change app registration or poll.
 */
internal class MediaHostDiagnostics {
    companion object {
        const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"
        private val versionPattern = Regex("[A-Za-z0-9][A-Za-z0-9._+() -]{0,79}")
        internal fun version(value: String?): String =
            value?.trim()?.takeIf { versionPattern.matches(it) } ?: "unavailable"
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
