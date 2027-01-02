package com.aayoutube.app

/** Typed session-reset state. Reads do not cross JNI; transitions serialize
 * stale callbacks and cancellation exactly as before. */
internal class SessionResetGate {
    private enum class Phase { IDLE, COOKIES, HOME }
    @Volatile private var phase=Phase.IDLE
    private var serial=0L
    val clearing get()=phase!=Phase.IDLE
    val cookiePending get()=phase==Phase.COOKIES
    val homePending get()=phase==Phase.HOME

    @Synchronized fun begin():Long? {
        if(phase!=Phase.IDLE||serial==Long.MAX_VALUE)return null
        phase=Phase.COOKIES
        return ++serial
    }
    @Synchronized fun cookiesFinished(request:Long):Boolean {
        if(phase!=Phase.COOKIES||request!=serial)return false
        phase=Phase.HOME
        return true
    }
    @Synchronized fun finish():Boolean {
        if(phase!=Phase.HOME)return false
        phase=Phase.IDLE
        return true
    }
    @Synchronized fun cancelIfSafe():Boolean {
        if(phase==Phase.COOKIES)return false
        if(serial<Long.MAX_VALUE)serial++
        phase=Phase.IDLE
        return true
    }
}
