package com.aayoutube.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.URI
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * Bounded, asynchronous artwork loader for [GeckoPlaybackService].
 * Downloads YouTube thumbnails from trusted hosts and provides bitmaps
 * for MediaSession metadata and notification artwork.
 *
 * Same-to-same port of the WebView module's [MediaArtworkLoader], using
 * standard HttpsURLConnection instead of ArneHttp (which depends on
 * dev.n2k02:networkcore, not available in the Gecko module).
 */
internal class GeckoArtworkLoader(
    /** Pictures are halved as long as this width is left. 0: halved once. */
    private val width: Int = 0,
    private val onChanged: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(1),
        { task -> Thread(task, "gecko-artwork").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardOldestPolicy()
    )
    private var selected = ""
    private var bitmap: Bitmap? = null
    @Volatile private var generation = 0
    @Volatile private var closed = false

    fun request(url: String) {
        if (closed || selected == url) return
        selected = url
        bitmap = null
        val version = ++generation
        val validated = allowedUrl(url)
        if (validated.isBlank()) return
        worker.execute {
            val decoded = runCatching {
                val conn = URL(validated).openConnection() as HttpsURLConnection
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                conn.instanceFollowRedirects = true
                try {
                    if (conn.responseCode != 200 || closed || generation != version) return@runCatching null
                    val bytes = conn.inputStream.use { it.readBytes() }
                    if (closed || generation != version) return@runCatching null
                    if (bytes.size > 768_000) return@runCatching null
                    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    if (width > 0) BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                    BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sampleFor(size.outWidth, width) }
                    )
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            main.post {
                if (!closed && generation == version && selected == url && decoded != null) {
                    bitmap = decoded
                    onChanged()
                }
            }
        }
    }

    fun bitmapFor(url: String): Bitmap? = if (!closed && url == selected) bitmap else null

    fun shutdown() {
        closed = true
        generation++
        selected = ""
        bitmap = null
        worker.shutdownNow()
    }

    companion object {
        private const val TAG = "GeckoArtwork"
        private val trusted = listOf("ytimg.com", "ggpht.com", "googleusercontent.com")

        fun sampleFor(pictureWidth: Int, wanted: Int): Int {
            if (wanted <= 0) return 2
            var sample = 1
            while (pictureWidth / (sample * 2) >= wanted) sample *= 2
            return sample
        }

        /** Construct artwork URL from video ID. */
        fun urlFor(videoId: String): String =
            if (videoId.matches(Regex("[A-Za-z0-9_-]{11}")))
                "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            else ""

        /** Do not request arbitrary URLs from browser-controlled metadata. */
        fun allowedUrl(input: String): String = try {
            val uri = URI(input)
            val host = uri.host?.lowercase().orEmpty()
            if (input.length <= 8192 && uri.scheme == "https" && uri.userInfo == null &&
                uri.port in listOf(-1, 443) && uri.rawFragment == null &&
                trusted.any { host == it || host.endsWith(".$it") }
            ) input else ""
        } catch (_: Exception) { "" }
    }
}
