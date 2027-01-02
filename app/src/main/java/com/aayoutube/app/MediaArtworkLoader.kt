package com.aayoutube.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import dev.n2k02.networkcore.ArneHttp
import dev.n2k02.networkcore.ArneHttpDiagnostics
import java.net.URI
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Bounded, asynchronous MediaCompat artwork loader owned by PlaybackService. */
internal class MediaArtworkLoader(
    /** Pictures are halved as long as this width is left. 0: halved once, whatever their size. */
    private val width: Int = 0,
    private val onChanged: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(1), { task -> Thread(task, "aay-artwork").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardOldestPolicy())
    private val http = ArneHttp()
    private var active: ArneHttp.Cancellation? = null
    private var selected = ""
    private var bitmap: Bitmap? = null
    @Volatile private var generation = 0
    @Volatile private var closed = false

    fun request(url: String) {
        if (closed || selected == url) return
        selected = url
        bitmap = null
        val version = ++generation
        active?.cancelAsync()
        active = null
        val request = arneRequest(url) ?: return
        val cancel = ArneHttp.Cancellation()
        active = cancel
        worker.execute {
            val decoded = runCatching {
                val result = http.execute(request, cancel,
                    { !closed && generation == version }, ArneHttpDiagnostics.sink())
                if (!result.successful() || closed || generation != version) return@runCatching null
                val bytes = result.body()
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                if (width > 0) BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sampleFor(size.outWidth, width) })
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
        active?.cancelAsync()
        active = null
        worker.shutdownNow()
    }

    companion object {
        private val trusted = listOf("ytimg.com", "ggpht.com", "googleusercontent.com")
        private val arneHosts = ArneHttp.Hosts(emptyList(), trusted)
        private val arneLimits = ArneHttp.Limits(0, 768_000, 0, 4_000, 4_000, 8_000, 3)

        /** Requests are validated again on every redirect by shared ARNE. */
        internal fun arneRequest(url: String): ArneHttp.Request? =
            allowedUrl(url).takeIf { it.isNotBlank() }?.let {
                ArneHttp.Request.get(it, arneHosts, ArneHttp.Operation.ARTWORK,
                    emptyMap(), arneLimits)
            }
        fun sampleFor(pictureWidth: Int, wanted: Int): Int =
            NativeMediaPolicy.call(7, 0, pictureWidth.toLong(), wanted.toLong())?.toInt()
                ?: sampleKotlin(pictureWidth, wanted)

        internal fun sampleKotlin(pictureWidth: Int, wanted: Int): Int {
            if (wanted <= 0) return 2
            var sample = 1
            while (pictureWidth / (sample * 2) >= wanted) sample *= 2
            return sample
        }

        /** Do not request arbitrary URLs from WebView-controlled metadata. */
        fun urlFor(input: String, videoId: String): String {
            val trusted = allowedUrl(input)
            if (trusted.isNotBlank()) return trusted
            return if (videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) {
                "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            } else ""
        }

        fun allowedUrl(input: String): String = try {
            val uri = URI(input)
            val host = uri.host?.lowercase().orEmpty()
            if (input.length <= 8192 && uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443) && uri.rawFragment == null &&
                trusted.any { host == it || host.endsWith(".$it") }) input else ""
        } catch (_: Exception) { "" }
    }
}
