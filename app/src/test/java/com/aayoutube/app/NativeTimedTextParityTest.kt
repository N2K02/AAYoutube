package com.aayoutube.app

import kotlin.random.Random
import kotlin.system.measureNanoTime
import org.junit.Test

/** Host JVM exercises the same Kotlin production wrapper and JNI bridge.
 * No downloaded media, metadata or network requests. */
class NativeTimedTextParityTest {
    @Test fun nativeParityAndBenchmark() {
        if (System.getenv("AAY_TIMED_TEXT_HOST_LIBS").isNullOrBlank() &&
            System.getProperty("aay.requireNativeTimedText") != "true") return
        check(System.getProperty("aay.requireNativeTimedText") == "true") { "CI must require JNI parity" }
        check(NativeTimedText.verified()) { "Native Rust parser failed to load" }
        val fixed = listOf(
            "", "metadata only", "[00:01.22]X\r[00:01.220]Y\n[00:00]Z",
            "[0:01.005][0:1]T🧪<01:10.01> X",
            "[00:02]<00:[00:01]10>   sample\ttext",
            "[00:00.1234]bad\r\n[00:99]accepted",
            "[00:01] \u001c\u3000\u00a0\n[0:01]X\u2000Y\u000b Z\u205f",
            "[00:01]\ud800 [00:02]\udfff",
            "[00:01]X\u0085Y\u00a0Z"
        )
        val random = Random(0xA411)
        val atoms = listOf("X", " ", "\t", "\u3000", "\u0085", "🧪", "[00:01]", "[99:99.999]", "[0:00.05]", "[123:33]", "[00:00.1234]", "<00:12.12>", "\r", "\n", "[]", "<>", "\u001d", "\ud800")
        val generated = List(500) {
            buildString { repeat(random.nextInt(1, 300)) { append(atoms.random(random)) } }
        }
        for ((i, sample) in (fixed + generated).withIndex()) {
            val expected = LyricsParser.parseKotlin(sample)
            val actual = NativeTimedText.parse(sample)
            check(expected == actual) { "Native/Kotlin mismatch for synthetic sample $i" }
            check(LyricsParser.parse(sample) == expected)
            check(LyricsParser.parseWith(sample) { null } == expected)
        }
        check(LyricsParser.parse("x".repeat(NativeTimedText.MAX_UNITS + 1)).isEmpty())
        check(NativeTimedText.unpack(intArrayOf(1, 1, 4, 1, 2), 4) == null)
        check(NativeTimedText.unpack(intArrayOf(1, 1, 1, 0, 1, 1000, 9), 10) == null)
        check(NativeTimedText.unpack(intArrayOf(1, 1, 1, 65, 2, 1001, 0, 1000, 0), 10) == null)
        check(NativeTimedText.unpack(intArrayOf(1, 0, -1), 2) == null)
        println("Rust JNI parity PASS: ${fixed.size+generated.size} synthetic samples; malformed packing and fallback checks")

        // Warm both implementations, interleave batches and compare identical
        // timed-text metadata, including duplicate/out-of-order time stamps.
        for (size in listOf(80, 600)) {
        val sample = buildString {
            repeat(size) {
                val minute = (it % 60).toString().padStart(2, '0')
                append("[${minute}:32.005][00:01]<00:13.12> synthetic fragment 🧪\t$it\n")
            }
        }
        val expected = LyricsParser.parseKotlin(sample)
        check(NativeTimedText.parse(sample) == expected)
        var sink = 0
        repeat(60) { sink += LyricsParser.parseKotlin(sample).size + NativeTimedText.parse(sample)!!.size }
        val kotlinNs = ArrayList<Long>()
        val rustNs = ArrayList<Long>()
        repeat(7) {
            fun kotlinBatch() { kotlinNs.add(measureNanoTime { repeat(50) { sink += LyricsParser.parseKotlin(sample).size } }) }
            fun rustBatch() { rustNs.add(measureNanoTime { repeat(50) { sink += NativeTimedText.parse(sample)!!.size } }) }
            if (it % 2 == 0) { kotlinBatch(); rustBatch() } else { rustBatch(); kotlinBatch() }
        }
        println("BENCHMARK synthetic timed-text ${sample.length} UTF16 units / ${expected.size} timestamps; median ns/parse Kotlin=${kotlinNs.sorted()[3]/50} Rust+JNI=${rustNs.sorted()[3]/50}; checksum=$sink")
        }
    }
}
