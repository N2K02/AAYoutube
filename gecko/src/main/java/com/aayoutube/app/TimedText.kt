package com.aayoutube.app

internal data class LyricLine(val atMs: Long, val text: String)

internal object LyricsParser {
    private val stamp = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")
    /** Karaoke files time every word too: "<00:12.34>word". The line's own time is enough here. */
    private val wordStamp = Regex("""<\d{1,2}:\d{2}(?:\.\d{1,3})?>""")
    private val spaces = Regex("""\s+""")
    fun parse(input: String): List<LyricLine> {
        // Keep oversized metadata out of both engines (the normal provider
        // response is already bounded at 512k). No partial/truncated matches.
        if (input.length > NativeTimedText.MAX_UNITS) return emptyList()
        return parseWith(input, NativeTimedText::parse)
    }
    internal fun parseWith(input: String, native: (String) -> List<LyricLine>?): List<LyricLine> {
        if (input.length > NativeTimedText.MAX_UNITS) return emptyList()
        return native(input) ?: parseKotlin(input)
    }
    internal fun parseKotlin(input: String): List<LyricLine> = input.lineSequence().flatMap { line ->
        val text = line.replace(stamp, "").replace(wordStamp, " ").replace(spaces, " ").trim()
        if (text.isEmpty()) emptySequence() else stamp.findAll(line).map { m ->
            val fraction = m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            LyricLine(m.groupValues[1].toLong() * 60000L + m.groupValues[2].toLong() * 1000L + fraction, text)
        }
    }.sortedBy { it.atMs }.toList()
    fun current(lines: List<LyricLine>, position: Long): Int =
        lines.indexOfLast { it.atMs <= position }
}
