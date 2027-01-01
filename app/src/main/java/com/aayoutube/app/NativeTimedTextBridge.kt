package com.aayoutube.app

/** One bounded metadata batch crosses JNI; no networking or playback code. */
internal object NativeTimedTextBridge {
    @JvmStatic external fun performanceStep(thermal:Int,battery:Int,charging:Boolean,memory:Int,cpu:Boolean,
        dropped:Int,buffering:Long,current:Int,changed:Long,calm:Long,now:Long,window:Long,dwell:Long):Int
    @JvmStatic external fun parsePacked(input: String, unicodeSpace: Boolean): IntArray?
}
