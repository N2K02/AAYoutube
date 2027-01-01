package com.aayoutube.app

/** Native-first pure media decisions. Android services retain lifecycle and
 * user intent ownership; an unavailable native library uses the original rules. */
internal object NativeMediaPolicy {
    fun flags(vararg values: Boolean): Int {
        var result = 0
        values.forEachIndexed { i, value -> if (value) result = result or (1 shl i) }
        return result
    }

    fun call(op: Int, flags: Int, a: Long = 0L, b: Long = 0L): Long? {
        if (!NativeTimedText.available()) return null
        return try {
            val value = NativeTimedTextBridge.mediaPolicy(op, flags, a, b)
            when (op) {
                0 -> value.takeIf { it in 1000L..32000L }
                1, 2, 4 -> value.takeIf { it in 0L..1L }
                3 -> value.takeIf { it == a || it == b }
                5 -> value.takeIf { it in 0L..2L }
                6 -> value.takeIf { it in 0L..4L }
                7 -> value.takeIf { it in 1L..(1L shl 30) && (it and (it - 1)) == 0L }
                8 -> value.takeIf { it in 0L..1L }
                9 -> value.takeIf { it == -1L || it in 0 until b }
                10 -> value.takeIf { it in -1L..2L }
                11 -> value.takeIf { it in listOf(5L, 10L, 15L, 30L) }
                12 -> value.takeIf { it in 0L..6L }
                13, 14, 20, 21 -> value.takeIf { it in 0L..1L }
                15, 18 -> value
                16 -> value.takeIf { it in 0L..2L }
                17 -> value.takeIf { it in 0L..12000L }
                19 -> value.takeIf { it in 100L..2000L }
                22 -> value.takeIf { it in 0L..3L }
                23 -> value.takeIf { it in 0L..6L }
                24 -> value.takeIf { it in 0L..4L }
                25, 26 -> value.takeIf { it in 0L..1L }
                else -> null
            }
        } catch (_: LinkageError) { null }
        catch (_: SecurityException) { null }
    }

    /** Bounded, side-effect-free single-stream decision. Only the page executes player actions. */
    fun qualityTransition(op: Int, flags: Int, aheadMs: Long, elapsedMs: Long): Int {
        if (op !in 25..26 || flags !in 0..15 || aheadMs !in 0L..600_000L || elapsedMs !in 0L..60_000L) return 0
        return call(op, flags, aheadMs, elapsedMs)?.toInt() ?: qualityTransitionKotlin(op, flags, aheadMs, elapsedMs)
    }

    internal fun qualityTransitionKotlin(op: Int, flags: Int, aheadMs: Long, elapsedMs: Long): Int {
        fun bit(n: Int) = flags and (1 shl n) != 0
        return when (op) {
            25 -> if (!bit(0) && (!bit(3) || !bit(1) || (bit(2) && aheadMs >= 750) || elapsedMs >= 650)) 1 else 0
            26 -> if (bit(0) && bit(1) && bit(2) && !bit(3) && elapsedMs in 120L..12_000L &&
                (aheadMs >= 250 || elapsedMs >= 900)) 1 else 0
            else -> 0
        }
    }

    fun capture(s: Snap): Boolean =
        call(4, flags(s.playing, s.recovering, s.userPaused, s.ended, s.id.isNotBlank()))
            ?.let { it == 1L } ?: captureKotlin(s)

    internal fun captureKotlin(s: Snap): Boolean =
        (s.playing || s.recovering) && !s.userPaused && !s.ended && s.id.isNotBlank()

    fun existing(s: Snap, previousId: String): Int =
        call(5, flags(s.id.isNotBlank(), s.id == previousId, s.userPaused, s.ended, s.buffering, s.playing))
            ?.toInt() ?: existingKotlin(s, previousId)

    internal fun existingKotlin(s: Snap, previousId: String): Int = when {
        s.id.isBlank() -> 0
        s.id != previousId || s.userPaused || s.ended -> 1
        s.buffering -> 0
        s.playing -> 1
        else -> 2
    }

    fun clock(op: Int, a: Long, b: Long, c: Long, d: Long, rate: Float): Long? {
        if (!NativeTimedText.available()) return null
        return try {
            val result = NativeTimedTextBridge.mediaClock(op, a, b, c, d, rate)
            when (op) {
                0 -> result
                1 -> result.takeIf { it in 0L..1L }
                2 -> result.takeIf { it in 0L..2L }
                else -> null
            }
        } catch (_: LinkageError) { null }
        catch (_: SecurityException) { null }
    }

    fun uniqueQueue(reported: List<QItem>): List<QItem>? {
        if (reported.size > 4096 || !NativeTimedText.available()) return null
        // Equality and whitespace semantics stay JVM-exact, including Unicode.
        val keys = HashMap<String, Int>()
        val ids = IntArray(reported.size) { index ->
            val id = reported[index].id
            if (id.isBlank()) 0 else keys.getOrPut(id) { keys.size + 1 }
        }
        return try {
            val indices = NativeTimedTextBridge.queueUnique(ids) ?: return null
            if (indices.size > 40 || indices.any { it !in reported.indices } ||
                indices.asList().zipWithNext().any { (a,b) -> a >= b }) return null
            indices.map { reported[it] }
        } catch (_: LinkageError) { null }
        catch (_: SecurityException) { null }
    }

    fun libraryKeep(matches: IntArray, limit: Int): IntArray? {
        if (matches.size > 4096 || limit < 0 || !NativeTimedText.available()) return null
        return try {
            val result = NativeTimedTextBridge.libraryKeep(matches, limit) ?: return null
            if (result.size > limit || result.any { it !in matches.indices || matches[it] != 0 } ||
                result.asList().zipWithNext().any { (a,b) -> a >= b }) null else result
        } catch (_: LinkageError) { null }
        catch (_: SecurityException) { null }
    }

    fun verified(): Boolean =
        call(0, 0, 6) == 32000L && call(2, 9) == 1L &&
            call(3, 1, 0, 95000) == 95000L && call(4, 17) == 1L &&
            call(5, 3) == 2L && call(6, 3) == 4L && call(7, 0, 512, 128) == 4L &&
            call(8, 0, 20, 20) == 1L && clock(0, 60000, 200000, 14000, 5000, 1f) == 69000L &&
            clock(1, 2501, 1000, 1000, 1000, 1f) == 1L &&
            call(9, 1, 0, 2) == 1L && call(10, 1, 1, 1) == 2L && call(11, 0, 7) == 10L &&
            call(12, 0, 1f.toRawBits().toLong()) == 2L &&
            uniqueQueue(listOf(QItem("a", "A", ""), QItem("a", "B", "")))?.singleOrNull()?.title == "A" &&
            libraryKeep(intArrayOf(1,0,1,0), 1)?.contentEquals(intArrayOf(1)) == true &&
            call(16, 9) == 1L && clock(2, 1000, 2000, 2750, 2, 0f) == 1L &&
            call(24, 7, 114, 500) == 0L
}
