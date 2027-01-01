package com.aayoutube.app

/** Native-first timed text metadata; lazy because opening the player must not
 * depend on native loading. An unavailable or invalid result falls back to the
 * original Kotlin parser. Nothing is transferred or persisted. */
internal object NativeTimedText {
    const val MAX_UNITS = 512_000
    private val loaded by lazy {
        try {
            System.loadLibrary("aay_timed_text")
            true
        } catch (_: LinkageError) { false }
        catch (_: SecurityException) { false }
    }

    internal fun available(): Boolean = loaded

    // Android uses ICU Unicode regex classes while host JVM tests use the
    // Java defaults. Detect the actual runtime instead of assuming parity.
    private val unicodeSpace by lazy { Regex("\\s").matches("\u0085") }
    private val unicodeDigit by lazy { Regex("\\d").matches("\u0661") }
    private val nonAsciiDigit = Regex("""[\p{Nd}&&[^0-9]]""")

    internal fun supportsDigits(input: String, unicodeDigits: Boolean): Boolean =
        !unicodeDigits || !nonAsciiDigit.containsMatchIn(input)

    fun parse(input: String): List<LyricLine>? {
        if (input.length > MAX_UNITS || !loaded || !supportsDigits(input, unicodeDigit)) return null
        return try {
            NativeTimedTextBridge.parsePacked(input, unicodeSpace)?.let { unpack(it, input.length) }
        } catch (_: LinkageError) { null }
        catch (_: SecurityException) { null }
    }

    /** Defensive validation before allocating any strings from a native result.
     * Repeated timestamps refer to the same row, avoiding copied text. */
    internal fun unpack(data: IntArray, inputUnits: Int): List<LyricLine>? {
        if (inputUnits !in 0..MAX_UNITS || data.size !in 3..(2 * inputUnits + 3) || data[0] != 1) return null
        var cursor = 2
        val rowCount = data[1]
        if (rowCount !in 0..inputUnits || rowCount > data.size - cursor) return null
        val rows = ArrayList<String>(rowCount)
        var totalUnits = 0
        repeat(rowCount) {
            if (cursor >= data.size) return null
            val length = data[cursor++]
            if (length <= 0 || length > data.size - cursor || length > inputUnits - totalUnits) return null
            totalUnits += length
            val chars = CharArray(length)
            for (index in chars.indices) {
                val c = data[cursor++]
                if (c !in 0..65535) return null
                chars[index] = c.toChar()
            }
            rows.add(chars.concatToString())
        }
        if (cursor >= data.size) return null
        val count = data[cursor++]
        if (count < 0 || count > inputUnits || count > (data.size - cursor) / 2 ||
            data.size - cursor != 2 * count) return null
        val result = ArrayList<LyricLine>(count)
        var previous = -1
        repeat(count) {
            val ms = data[cursor++]
            val row = data[cursor++]
            if (ms !in 0..6_039_999 || ms < previous || row !in rows.indices) return null
            previous = ms
            result.add(LyricLine(ms.toLong(), rows[row]))
        }
        return result
    }

    /** About page verifies the bundled ABI and JNI entry point on demand with
     * a synthetic metadata fixture; never loads native code at app startup. */
    fun verified(): Boolean {
        val text = "[0:01.005][00:02]Example 🧪"
        val spacing = "[00:01]A\u00a0B\u0085C\u2028D"
        return parse(text) == listOf(LyricLine(1005, "Example 🧪"), LyricLine(2000, "Example 🧪")) &&
            parse(spacing) == LyricsParser.parseKotlin(spacing) && NativePerformance.verified() && NativeSmartSong.verified() && StateReportParser.verified() && NativeMediaPolicy.verified() && NativeAppState.verified()
    }
}
