package com.aayoutube.app

/** One bounded metadata batch crosses JNI; no networking or playback code. */
internal object NativeTimedTextBridge {
    @JvmStatic external fun appDispatch(state: java.nio.ByteBuffer, op: Int, a: Long, b: Long): Long
    @JvmStatic external fun performanceStep(thermal:Int,battery:Int,charging:Boolean,memory:Int,cpu:Boolean,
        dropped:Int,buffering:Long,current:Int,changed:Long,calm:Long,now:Long,window:Long,dwell:Long):Int
    @JvmStatic external fun songDecision(flags: Int, average: Long): Long
    @JvmStatic external fun songAverage(current: Long, latest: Long, alpha: Double): Long
    @JvmStatic external fun parsePacked(input: String, unicodeSpace: Boolean): IntArray?
    @JvmStatic external fun playerState(input: String): LongArray?
    @JvmStatic external fun decoderBit(mime: String): Int
    @JvmStatic external fun mediaVersionValid(input: String): Boolean
    @JvmStatic external fun mediaPolicy(op: Int, flags: Int, a: Long, b: Long): Long
    @JvmStatic external fun queueUnique(input: IntArray): IntArray?
    @JvmStatic external fun libraryKeep(input: IntArray, limit: Int): IntArray?
    @JvmStatic external fun mediaClock(op: Int, a: Long, b: Long, c: Long, d: Long, rate: Float): Long
}
