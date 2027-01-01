package com.aayoutube.app

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Owns one native state buffer for the lifetime of its Android adapter.
 * Rust is the sole writer in native mode. The JVM monitor serializes callbacks
 * (including renderer bridge reads); no native handle or allocation needs
 * explicit destruction. Managed mode is selected if JNI is unavailable.
 */
internal class NativeAppState(private val forceManaged: Boolean = false) {
    private val managed = LongArray(8)
    private var buffer: ByteBuffer? = null
    private var initialized = false

    private fun initialize() {
        if (initialized) return
        initialized = true
        if (forceManaged || !NativeTimedText.available()) return
        val candidate = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder())
        for (i in managed.indices) candidate.putLong(i * 8, 0L)
        try {
            if (NativeTimedTextBridge.appDispatch(candidate, 0, 0, 0) == ABI) buffer = candidate
        } catch (_: LinkageError) { }
        catch (_: SecurityException) { }
    }

    @Synchronized fun isNative(): Boolean {
        initialize()
        return buffer != null
    }

    @Synchronized fun dispatch(op: Int, a: Long = 0, b: Long = 0): Long {
        initialize()
        val state = buffer
        if (state != null) {
            try { return NativeTimedTextBridge.appDispatch(state, op, a, b) }
            catch (_: LinkageError) { }
            catch (_: SecurityException) { }
            // Preserve in-flight state if an already initialized bridge fails.
            for (i in managed.indices) managed[i] = state.getLong(i * 8)
            buffer = null
        }
        return managedDispatch(op, a, b)
    }

    fun get(slot: Int): Long = dispatch(1, slot.toLong())
    fun set(slot: Int, value: Long) { dispatch(2, slot.toLong(), value) }
    fun bool(slot: Int): Boolean = get(slot) != 0L
    fun setBool(slot: Int, value: Boolean) = set(slot, if (value) 1 else 0)

    private fun managedDispatch(op: Int, a: Long, b: Long): Long {
        val s = managed
        return when (op) {
            0 -> ABI
            1 -> s.getOrNull(a.toInt()) ?: Long.MIN_VALUE
            2 -> if (a in 0L..7L) { s[a.toInt()] = b; b } else Long.MIN_VALUE
            10 -> {
                when (a.toInt()) {
                    Msg.PAUSE, Msg.STOP -> { s[2]++; s[0] = a; s[1] = s[2] }
                    Msg.OPEN, Msg.SEARCH, Msg.PLAY, Msg.NEXT, Msg.PREV, Msg.QUIT -> { s[0] = 0; s[1] = 0 }
                }
                s[1]
            }
            11 -> { if (s[0] == a && s[1] == b) { s[0] = 0; s[1] = 0 }; 0 }
            12 -> { s[0] = 0; s[1] = 0; 0 }
            20 -> if (s[0] != 0L) 0 else { s[0] = 1; ++s[1] }
            21 -> if (s[0] == 1L && s[1] == a) { s[0] = 2; 1 } else 0
            22 -> if (s[0] == 2L) { s[0] = 0; 1 } else 0
            23 -> if (s[0] == 1L) 0 else { s[1]++; s[0] = 0; 1 }
            30 -> {
                if (a - s[2] > 60_000L) { s[2] = a; s[1] = 0 }
                if (s[1] >= 2L) 0 else ++s[1]
            }
            31 -> { s[1] = 0; s[2] = 0; s[3] = 0; 0 }
            40 -> { s[0] = 1; s[1] = 0; 0 }
            41 -> { s[0] = 0; 0 }
            else -> Long.MIN_VALUE
        }
    }

    companion object {
        private const val ABI = 0x41415901L
        fun verified(): Boolean {
            val engine = NativeAppState()
            return engine.isNative() && engine.dispatch(10, Msg.PAUSE.toLong()) == 1L &&
                engine.dispatch(10, Msg.PAUSE.toLong()) == 2L &&
                engine.dispatch(11, Msg.PAUSE.toLong(), 1) == 0L &&
                engine.get(1) == 2L
        }
    }
}
