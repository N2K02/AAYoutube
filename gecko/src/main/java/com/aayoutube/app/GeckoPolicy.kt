package com.aayoutube.app
internal object GeckoPolicy {
    private val native by lazy { runCatching { System.loadLibrary("aay_timed_text") }.isSuccess }
    const val PAUSED_CONTROLS_MS=5*60*1000L
    fun visible(started: Boolean, settings: Boolean) = started && !settings
    fun canEnterPip(supported:Boolean,started:Boolean,settings:Boolean,inPip:Boolean,playing:Boolean)=
        supported && started && !settings && !inPip && playing
    fun thermal(status:Int,memory:Int,current:Int,changed:Long,calm:Long,now:Long):Int =
        if(!native) -1 else runCatching { NativeTimedTextBridge.performanceStep(status,Int.MIN_VALUE,false,memory,false,0,0L,current,changed,calm,now,20000L,10000L) }.getOrDefault(-1)
    fun recoveryFlags(playing:Boolean,visible:Boolean,enabled:Boolean,wanted:Boolean,unused:Boolean):Int =
        (if(playing) 1 else 0) or (if(visible) 2 else 0) or (if(enabled) 4 else 0) or (if(wanted) 8 else 0) or (if(unused) 16 else 0)
    fun recover(playing:Boolean,visible:Boolean,enabled:Boolean,wanted:Boolean,unused:Boolean,stalls:Int,age:Long):Boolean {
        val flags=recoveryFlags(playing,visible,enabled,wanted,unused)
        if(stalls !in 0..3 || age<0) return false
        return native && runCatching { NativeTimedTextBridge.mediaPolicy(33,flags,stalls.toLong(),age)==1L }.getOrDefault(false)
    }
    fun milliseconds(seconds: Double): Long = if(seconds.isFinite() && seconds>=0 && seconds<=Long.MAX_VALUE/1000.0) (seconds*1000).toLong() else -1L
    fun position(seconds: Double,duration: Long): Long = milliseconds(seconds).let { if(it>=0 && duration>=0) it.coerceAtMost(duration) else it }
    fun rate(value: Double): Float = if(value.isFinite() && value in 0.25..4.0) value.toFloat() else 1f
    fun seek(position: Long,duration: Long): Long? = if(position<0) null else if(duration>=0) position.coerceAtMost(duration) else position
    fun evidence(elapsed: Long, advance: Long, frames: Long, rate: Double, same: Boolean, decodedCounter:Boolean=true): String {
        if (!same || elapsed !in 5000L..120000L || advance < 0 || frames !in 0L..600000L ||
            !rate.isFinite() || rate !in 0.25..4.0) return "unknown"
        val progress = (advance * 1000.0 / (elapsed * rate)).coerceIn(0.0,600000.0).toLong()
        if (progress < 500) return "clock-stalled"
        if (frames != 0L) return "frames-observed"
        if (!decodedCounter) return "zero-browser-frames-unverified"
        return if (!native || runCatching { NativeTimedTextBridge.mediaPolicy(32,0,progress,frames)==1L }.getOrDefault(false))
            "zero-frames-observed" else "unknown"
    }
}
