package com.aayoutube.app

/**
 * What happened to the sound lately, in memory only. Logcat forgets within seconds on a busy phone,
 * and a gap is only ever reported minutes later. No titles, no video ids.
 */
internal class PlaybackHistory(private val size: Int = 96) {
    private class Entry(val atMs: Long, val text: String)
    private val entries = ArrayDeque<Entry>()

    @Synchronized fun add(atMs: Long, tag: String, message: String) {
        val text = shorten(tag, message) ?: return
        if (NativeMediaPolicy.call(13, 0, entries.size.toLong(), size.toLong())?.let { it == 1L }
                ?: (entries.size == size)) entries.removeFirst()
        entries.addLast(Entry(atMs, text))
    }

    /** Oldest first, each with its age in seconds, in as few lines as fit. */
    @Synchronized fun lines(nowMs: Long): List<String> {
        val out = mutableListOf<StringBuilder>()
        for (e in entries) {
            val tenths = NativeMediaPolicy.call(15, 0, nowMs, e.atMs) ?: ((nowMs - e.atMs) / 100)
            val item = "-${tenths / 10.0}s ${e.text}"
            if (out.isEmpty() || (NativeMediaPolicy.call(14, 0, out.last().length.toLong(), item.length.toLong())
                    ?.let { it == 1L } ?: (out.last().length + item.length > LINE))) out += StringBuilder(item)
            else out.last().append(" | ").append(item)
        }
        return out.map(StringBuilder::toString)
    }

    companion object {
        private const val LINE = 900
        private val tags = setOf("PLAY", "POWER", "VIEW", "FOCUS", "PLAYBACK", "MAP")
        private val fromPage = Regex("paused event|play event|sound goes on|sound went on|resume attempt|reconciled|" +
            "stale loading|video quality=|video loadstart|video waiting|recovery|other media|another app|new stream|quality asked|Continue watching|waits for a pause|mini expand|paused: quality|video source|told YouTube|position (once|again)|ignored x|Play (by|rejected|failed|deferred)|resume gesture|picture (shows|in front)|a copy waits|has the sound now|playing (tiny|small|medium|large|hd)")
        // One change to the car's screen or back, from the press to the picture.
        private val change = Regex("Video called for|Mode handoff (start|complete|cancelled)|Recreate Chromium|Car WebView bind|Projection ")
        private val video = Regex("^id=\\S* \".*\" (?=playing=)")

        /** Null: says nothing about playback. */
        fun shorten(tag: String, message: String): String? = when {
            tag in tags || tag == "CAR" && change.containsMatchIn(message) -> "$tag ${message.replace(video, "")}"
            tag == "JS" && fromPage.containsMatchIn(message) ->
                message.substringAfter("[aay] ").substringBefore(" (video=").substringBefore(" (script:")
            else -> null
        }?.take(110)
    }
}
