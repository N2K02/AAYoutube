package com.aayoutube.app

/** Native calculation only; Android still owns visibility, user controls and player handovers.
 * Reasons formatted here retain the app's locale and diagnostics. */
internal object NativeSmartSong {
    fun evaluate(s: SmartSongPolicy.Signals): SmartSongPolicy.Decision? {
        if (!NativeTimedText.available()) return null
        var flags=0
        if (s.screenOn) flags=flags or 1
        if (s.appVisible) flags=flags or 2
        if (s.inPip) flags=flags or 4
        if (s.inCar) flags=flags or 8
        if (s.backgroundPlayEnabled) flags=flags or 16
        if (s.smartSongModeEnabled) flags=flags or 32
        if (s.isMusicContent) flags=flags or 64
        if (s.thermalElevated) flags=flags or 128
        if (s.carMusic) flags=flags or 256
        val packed=try { NativeTimedTextBridge.songDecision(flags,s.averageReturnMs) }
            catch (_: LinkageError) { return null } catch (_: SecurityException) { return null }
        if (packed<0) return null
        val code=(packed and 15L).toInt()
        val delay=packed ushr 4
        if (code in 1..5 && delay!=0L || code in 6..7 && delay !in 1500L..8000L) return null
        val reason=when(code) {
            1 -> "smart song mode disabled"
            2 -> "background play disabled"
            3 -> "car mode active"
            4 -> "picture-in-picture active"
            5 -> "user is watching"
            6 -> "music mode in the car"
            7 -> "weight=${"%.2f".format(SmartSongPolicy.signalWeight(s))} delay=${delay}ms" +
                if (s.isMusicContent) " (music)" else ""
            else -> return null
        }
        return SmartSongPolicy.Decision(code>=6,delay,reason)
    }

    fun average(current:Long, latest:Long, alpha:Double):Long? {
        if (!NativeTimedText.available()) return null
        return try { NativeTimedTextBridge.songAverage(current,latest,alpha) }
            catch (_: LinkageError) { null } catch (_: SecurityException) { null }
    }

    fun verified():Boolean {
        val s=SmartSongPolicy.Signals(true,false,false,false,true,true,true,false,5000,false)
        return evaluate(s)==SmartSongPolicy.evaluateKotlin(s) &&
            evaluate(s.copy(inPip=true))==SmartSongPolicy.evaluateKotlin(s.copy(inPip=true)) &&
            average(10000,20000,0.3)==13000L
    }
}
