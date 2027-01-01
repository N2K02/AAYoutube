package com.aayoutube.app
internal object GeckoPolicy {
    private val native by lazy { runCatching { System.loadLibrary("aay_timed_text") }.isSuccess }
    fun visible(started: Boolean, settings: Boolean) = started && !settings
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
