package com.aayoutube.app

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class LyricLine(val atMs: Long, val text: String)

/** The latest resolved lyrics belong to a specific video and title/artist combination. */
internal data class LyricsContent(
    val key: String = "",
    val lines: List<LyricLine> = emptyList(),
    val plain: String? = null,
) {
    fun foundFor(currentKey: String): Boolean =
        key == currentKey && (lines.isNotEmpty() || !plain.isNullOrBlank())
}

/** A lookup is valid only for the video explicitly selected on the Watch
 * route. Title/artist/provider changes create a new token immediately and
 * cannot briefly render an older result with the same video ID. */
internal data class LyricsRequestIdentity(
    val videoId: String,
    val title: String,
    val artist: String,
    val providerVersion: Int,
) {
    companion object {
        fun forSelection(
            snap: Snap, selectedWatchVideoId: String,
            enabled: Boolean, providerVersion: Int,
        ): LyricsRequestIdentity? {
            if (!enabled || snap.ad || snap.live || snap.id.isBlank() ||
                snap.id != selectedWatchVideoId || snap.title.isBlank()) return null
            return LyricsRequestIdentity(
                snap.id, LyricsQuery.title(snap.title, snap.artist).lowercase(),
                snap.artist.trim().lowercase(), providerVersion
            )
        }
    }
}

internal object LyricsParser {
    private val stamp = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")
    /** Karaoke files time every word too: "<00:12.34>word". The line's own time is enough here. */
    private val wordStamp = Regex("""<\d{1,2}:\d{2}(?:\.\d{1,3})?>""")
    private val spaces = Regex("""\s+""")
    fun parse(input: String): List<LyricLine> = input.lineSequence().flatMap { line ->
        val text = line.replace(stamp, "").replace(wordStamp, " ").replace(spaces, " ").trim()
        if (text.isEmpty()) emptySequence() else stamp.findAll(line).map { m ->
            val fraction = m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            LyricLine(m.groupValues[1].toLong() * 60000L + m.groupValues[2].toLong() * 1000L + fraction, text)
        }
    }.sortedBy { it.atMs }.toList()
    fun current(lines: List<LyricLine>, position: Long): Int =
        lines.indexOfLast { it.atMs <= position }
}

internal object LyricsCache {
    private data class Entry(
        val title: String, val artist: String,
        val result: Pair<List<LyricLine>, String?>
    )
    private val values = mutableMapOf<String, Entry>()
    // The video ID, not rapidly changing Media Session title/artist metadata, owns the lyrics.
    // Metadata changes during playback used to invalidate the displayed lyrics every time.
    fun key(snap: Snap) = snap.id
    @Synchronized fun get(key: String, snap: Snap): Pair<List<LyricLine>, String?>? {
        val entry = values[key] ?: return null
        val title = LyricsQuery.title(snap.title, snap.artist)
        // A plain match found before the artist or accurate title arrived
        // must not prevent a fresh search for better synchronized lyrics.
        return entry.result.takeIf {
            entry.title.equals(title, ignoreCase = true) &&
                entry.artist.equals(snap.artist.trim(), ignoreCase = true)
        }
    }
    @Synchronized fun clear() { values.clear() }
    @Synchronized fun put(key: String, snap: Snap, value: Pair<List<LyricLine>, String?>) {
        if (value.first.isNotEmpty() || !value.second.isNullOrBlank()) {
            if (values.size >= 40) values.remove(values.keys.first())
            values[key] = Entry(LyricsQuery.title(snap.title, snap.artist), snap.artist.trim(), value)
        }
    }
}

internal object LyricsSync {
    fun position(baseMs: Long, playing: Boolean, buffering: Boolean, rate: Float, elapsedMs: Long, offsetMs: Long): Long {
        val advanced = if (playing && !buffering) (elapsedMs.coerceAtLeast(0L) * rate.coerceAtLeast(0f)).toLong() else 0L
        return (baseMs + advanced + offsetMs).coerceAtLeast(0L)
    }
}

internal object LyricsTiming {
    /** The page sends a sample at least this often while the video moves as expected. */
    const val SAMPLE_VALID_MS = 3_500L
    private const val MIN_WAIT_MS = 30L
    private const val MAX_WAIT_MS = 1_000L

    /**
     * How long the shown line stays right: until the next line starts. A new sample from the
     * video (seek, pause, speed) ends the wait early, so nothing else needs a fast clock.
     */
    fun waitMs(lines: List<LyricLine>, positionMs: Long, moving: Boolean, rate: Float): Long {
        if (!moving || rate <= 0f) return MAX_WAIT_MS
        val next = lines.firstOrNull { it.atMs > positionMs } ?: return MAX_WAIT_MS
        return kotlin.math.ceil((next.atMs - positionMs) / rate.toDouble()).toLong()
            .coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
    }
}

/** Direct video-element position, sampled only while synchronized lyrics are visible.
 * Unlike a media-session snapshot, this handles seeking and buffering within 250 ms. */
internal data class LyricsClock(
    val videoId: String = "",
    val posMs: Long = 0L,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val rate: Float = 1f,
    val sampledAtMs: Long = 0L,
) {
    fun positionFor(id: String, nowMs: Long, offsetMs: Long): Long? {
        val age = nowMs - sampledAtMs
        return if (id.isBlank() || videoId != id || age !in 0..LyricsTiming.SAMPLE_VALID_MS) null
        else LyricsSync.position(posMs, playing, buffering, rate, age, offsetMs)
    }
}

internal object LyricsPrefs {
    private const val FILE = "lyrics"
    private val _enabled = MutableStateFlow(true)
    private val _shown = MutableStateFlow(true)
    private val _providersVersion = MutableStateFlow(0)
    val enabledState: StateFlow<Boolean> = _enabled
    val shownState: StateFlow<Boolean> = _shown
    val providersVersion: StateFlow<Int> = _providersVersion

    /** Initialize once in the web process, before composing any screen. */
    fun init(context: Context) {
        _enabled.value = enabled(context)
        _shown.value = show(context)
    }
    fun enabled(context: Context) = context.getSharedPreferences(FILE, 0).getBoolean("enabled", true)
    fun show(context: Context) = context.getSharedPreferences(FILE, 0).getBoolean("show", true)
    fun position(context: Context, key: String, fallback: Float) = context.getSharedPreferences(FILE, 0).getFloat(key, fallback)
    fun setPosition(context: Context, key: String, value: Float) = context.getSharedPreferences(FILE, 0).edit().putFloat(key, value).apply()
    fun set(context: Context, key: String, value: Boolean) {
        context.getSharedPreferences(FILE, 0).edit().putBoolean(key, value).apply()
        when (key) {
            "enabled" -> _enabled.value = value
            "show" -> _shown.value = value
        }
    }
    fun providersChanged() {
        LyricsCache.clear()
        _providersVersion.value++
    }
}

internal object LyricsLookup {
    suspend fun fetch(snap: Snap): Pair<List<LyricLine>, String?> = withContext(Dispatchers.IO) {
        if (snap.title.isBlank() || snap.live || snap.ad) return@withContext emptyList<LyricLine>() to null
        try {
            val query = URLEncoder.encode((snap.title + " " + snap.artist).trim(), "UTF-8")
            val conn = (URL("https://lrclib.net/api/search?q=$query").openConnection() as HttpURLConnection)
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            conn.setRequestProperty("User-Agent", "AAYoutube/lyrics (https://github.com/N2K02/AAYoutube)")
            try {
                if (conn.responseCode !in 200..299) return@withContext emptyList<LyricLine>() to null
                val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
                val normalized = snap.title.lowercase().trim()
                var plainFallback: String? = null
                for (i in 0 until arr.length().coerceAtMost(20)) {
                    val item = arr.getJSONObject(i)
                    val name = item.optString("trackName").lowercase().trim()
                    if (name != normalized) continue
                    val candidateDuration = item.optDouble("duration", 0.0)
                    if (snap.durMs > 0L && candidateDuration > 0 &&
                        kotlin.math.abs(candidateDuration * 1000.0 - snap.durMs) > 12_000) continue
                    val candidateArtist = item.optString("artistName").trim()
                    if (snap.artist.isNotBlank() && candidateArtist.isNotBlank() &&
                        !candidateArtist.contains(snap.artist, true) &&
                        !snap.artist.contains(candidateArtist, true)) continue
                    val synced = item.optString("syncedLyrics")
                    if (synced.isNotBlank() && synced != "null") {
                        val lines = LyricsParser.parse(synced)
                        if (lines.isNotEmpty()) return@withContext lines to null
                    }
                    val plain = item.optString("plainLyrics")
                    if (plain.isNotBlank() && plain != "null" && plainFallback == null) plainFallback = plain
                }
                emptyList<LyricLine>() to plainFallback
            } finally { conn.disconnect() }
        } catch (_: Exception) { emptyList<LyricLine>() to null }
    }
}

@Composable
internal fun LyricsSettingsPage() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled by LyricsPrefs.enabledState.collectAsState()
    val shown by LyricsPrefs.shownState.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ListItem(headlineContent = { Text("Enable lyrics") },
            supportingContent = { Text("Search for lyrics when a video plays.") },
            trailingContent = { Switch(enabled, onCheckedChange = { LyricsPrefs.set(context, "enabled", it) }) })
        ListItem(headlineContent = { Text("Show lyrics overlay") },
            supportingContent = { Text("Show lyrics when found. Use the music icon before Settings in the top header to show or hide them.") },
            trailingContent = { Switch(shown, onCheckedChange = { LyricsPrefs.set(context, "show", it) }) })
        Text("Free lyrics providers (priority order)", style = MaterialTheme.typography.titleMedium)
        var revision by remember { mutableIntStateOf(0) }
        val prefs = context.getSharedPreferences("lyrics", 0)
        val providers = remember(revision) {
            prefs.getString("providers", LyricsProviders.ORDER).orEmpty().split(",")
                .mapNotNull { id -> LyricsProvider.entries.firstOrNull { it.name == id } }
        }
        providers.forEach { provider ->
            var checked by remember(provider, revision) {
                mutableStateOf(prefs.getBoolean("provider_" + provider.name, provider != LyricsProvider.NETEASE))
            }
            ListItem(
                headlineContent = { Text(provider.title) },
                leadingContent = {
                    Row {
                        IconButton(onClick = { LyricsProviders.reorder(context, provider, -1); revision++ },
                            enabled = provider != providers.first()) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Try ${provider.title} earlier")
                        }
                        IconButton(onClick = { LyricsProviders.reorder(context, provider, 1); revision++ },
                            enabled = provider != providers.last()) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Try ${provider.title} later")
                        }
                    }
                },
                trailingContent = {
                    Switch(checked, onCheckedChange = {
                        checked = it
                        prefs.edit().putBoolean("provider_" + provider.name, it).apply()
                        LyricsPrefs.providersChanged()
                        revision++
                    })
                },
            )
        }
        Text("Providers are tried in order. LRCLIB, SimpMusic, NetEase, RMM Revival, bLyrics and BiniLyrics can return timed lyrics; Lyrics.ovh offers plain text.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun LyricsOverlay(snap: Snap, content: LyricsContent, onToggle: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lines = content.lines
    val plain = content.plain
    // Do not start a 100 ms UI clock when there are no lyrics to display.
    if (!content.foundFor(LyricsCache.key(snap))) return
    val snapshotAnchor = remember(snap) { snap to SystemClock.elapsedRealtime() }
    val latestSnapshot by rememberUpdatedState(snapshotAnchor)
    var verticalOffset by remember { mutableFloatStateOf(LyricsPrefs.position(context, "panel_y", 0f)) }
    var now by remember { mutableLongStateOf(0L) }
    // Position samples arrive often, but only a change of lyric line
    // should recompose the text and run its Crossfade.
    val activeLine by remember(lines) { derivedStateOf { LyricsParser.current(lines, now) } }
    var offsetMs by remember { mutableLongStateOf(LyricsPrefs.position(context, "sync_offset_ms", 0f).toLong()) }
    // The direct WebView clock is authoritative. the media session's snapshot is only a
    // fallback before the first sample arrives or after WebView replacement.
    // One loop stays alive while samples arrive; restarting it for every sample caused
    // flickering and sometimes prevented a line transition from completing.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(snap.id, offsetMs, lines, lifecycleOwner) {
        // With the screen off or another app in front nobody can read along.
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val tickAt = SystemClock.elapsedRealtime()
                val clock = WebHost.lyricsClock.value
                val (fallback, sampleAt) = latestSnapshot
                val direct = clock.positionFor(snap.id, tickAt, offsetMs)
                now = direct ?: LyricsSync.position(fallback.posMs, fallback.playing, fallback.buffering,
                    fallback.rate, tickAt - sampleAt, offsetMs)
                val moving = if (direct != null) clock.playing && !clock.buffering
                    else fallback.playing && !fallback.buffering
                withTimeoutOrNull(LyricsTiming.waitMs(lines, now, moving,
                    if (direct != null) clock.rate else fallback.rate)) {
                    WebHost.lyricsClock.first { it != clock }
                }
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().offset { IntOffset(0, verticalOffset.roundToInt()) }
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .pointerInput(Unit) {
                detectDragGestures(onDragEnd = {
                    LyricsPrefs.setPosition(context, "panel_y", verticalOffset)
                }) { change, drag ->
                    change.consume()
                    verticalOffset = (verticalOffset + drag.y).coerceIn(0f, size.height * 9f)
                }
            }
            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(18.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lyrics  ↕", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Text("×", color = Color.White, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.clickable { onToggle() }.padding(horizontal = 8.dp))
        }
        if (lines.isNotEmpty()) {
            Text("Synchronized lyrics", color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    offsetMs = (offsetMs - 250L).coerceAtLeast(-5000L)
                    LyricsPrefs.setPosition(context, "sync_offset_ms", offsetMs.toFloat())
                }) { Text("−0.25s") }
                Text("Sync " + (if (offsetMs >= 0) "+" else "") + (offsetMs / 1000.0) + "s",
                    color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = {
                    offsetMs = (offsetMs + 250L).coerceAtMost(5000L)
                    LyricsPrefs.setPosition(context, "sync_offset_ms", offsetMs.toFloat())
                }) { Text("+0.25s") }
            }
        }
        Spacer(Modifier.height(12.dp))
        val index = activeLine
        when {
            lines.isNotEmpty() -> {
                // Animate only when the lyric index changes, not every clock sample.
                // Crossfade is cheap for a small number of text lines.
                Crossfade(targetState = index, animationSpec = tween(170), label = "lyric-line") { active ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val first = (active - 1).coerceAtLeast(0)
                        val last = (active + 2).coerceAtMost(lines.lastIndex)
                        for (i in first..last) {
                            Text(lines[i].text, color = if (i == active) Color.White else Color.LightGray,
                                style = if (i == active) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 5.dp))
                        }
                    }
                }
            }
            !plain.isNullOrBlank() -> {
                Text("Lyrics without timestamps — cannot follow the song",
                    color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(8.dp))
                Text(plain.take(1500), color = Color.White, textAlign = TextAlign.Center,
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
            }
        }
    }
}

