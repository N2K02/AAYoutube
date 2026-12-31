package com.aayoutube.app

/** One bounded metadata batch crosses JNI; no networking or playback code. */
internal object NativeTimedTextBridge {
    @JvmStatic external fun parsePacked(input: String, unicodeSpace: Boolean): IntArray?
}
