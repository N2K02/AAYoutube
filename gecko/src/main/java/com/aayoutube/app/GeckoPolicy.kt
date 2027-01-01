package com.aayoutube.app
internal object GeckoPolicy {
    private val native by lazy { runCatching { System.loadLibrary("aay_timed_text") }.isSuccess }
    fun visible(started: Boolean, settings: Boolean) = started && !settings
    fun milliseconds(seconds: Double): Long = if(seconds.isFinite() && seconds>=0 && seconds<=Long.MAX_VALUE/1000.0) (seconds*1000).toLong() else -1L
    fun position(seconds: Double,duration: Long): Long = milliseconds(seconds).let { if(it>=0 && duration>=0) it.coerceAtMost(duration) else it }
    fun rate(value: Double): Float = if(value.isFinite() && value in 0.25..4.0) value.toFloat() else 1f
    fun seek(position: Long,duration: Long): Long? = if(position<0) null else if(duration>=0) position.coerceAtMost(duration) else position
    fun evidence(elapsed: Long, advance: Long, frames: Long, rate: Double, same: Boolean): String {
        if (!same || elapsed !in 5000L..120000L || advance < 0 || frames !in 0L..600000L ||
            !rate.isFinite() || rate !in 0.25..4.0) return "unknown"
        val progress = (advance * 1000.0 / (elapsed * rate)).coerceIn(0.0,600000.0).toLong()
        if (progress < 500) return "clock-stalled"
        if (frames != 0L) return "frames-observed"
        return if (!native || runCatching { NativeTimedTextBridge.mediaPolicy(32,0,progress,frames)==1L }.getOrDefault(false))
            "zero-frames-observed" else "unknown"
    }
}
