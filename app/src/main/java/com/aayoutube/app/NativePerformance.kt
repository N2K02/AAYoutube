package com.aayoutube.app

/** Native pure assessment and recovery plan. No app state or Android
 * objects cross JNI, and cold NORMAL sessions retain the managed fast path. */
internal object NativePerformance {
    data class Plan(val target: PerfAssessment,val action:Int)
    internal fun hasPressure(s:PerfSignals):Boolean =
        s.thermalStatus >= 1 || s.memory != MemoryLevel.OK || s.cpuPressure ||
            s.droppedFrames != PerfLevel.NORMAL || s.primaryBufferingMs >= 4000 ||
            (s.batteryTempDeciC != PerfSignals.UNKNOWN_TEMP &&
                s.batteryTempDeciC + (if(s.charging) 15 else 0) >= 400)

    fun plan(s:PerfSignals,current:PerfLevel,changed:Long,calm:Long,now:Long,window:Long,dwell:Long):Plan? {
        if(!NativeTimedText.available()) return null
        val packed = try {
            NativeTimedTextBridge.performanceStep(s.thermalStatus,s.batteryTempDeciC,s.charging,
                s.memory.ordinal,s.cpuPressure,s.droppedFrames.ordinal,s.primaryBufferingMs,current.ordinal,
                changed,calm,now,window,dwell)
        } catch(_:LinkageError) { return null } catch(_:SecurityException) { return null }
        if (packed < 0) return null
        val action=packed and 3
        val target=PerfLevel.entries[(packed ushr 2) and 3]
        if (action==0 && target!=current || action==1 && target.ordinal<=current.ordinal ||
            action>=2 && target.ordinal>=current.ordinal) return null
        val reason=when(packed ushr 4) {
            0 -> "calm"
            1 -> "thermal=${s.thermalStatus}"
            2 -> "memory=critical"
            3 -> AdaptivePerformancePolicy.batteryReason(s)
            4 -> "primaryBuffering=${s.primaryBufferingMs}ms"
            5 -> "droppedFrames=high"
            6 -> "memory=low"
            7 -> "cpu=sustained"
            8 -> "droppedFrames=elevated"
            else -> return null
        }
        return Plan(PerfAssessment(target,reason),action)
    }

    fun verified():Boolean {
        val never=Long.MIN_VALUE/2
        val hot=PerfSignals(thermalStatus=2,batteryTempDeciC=440)
        return plan(hot,PerfLevel.NORMAL,never,never,1,20000,10000)==
            Plan(AdaptivePerformancePolicy.assess(hot),1) &&
            plan(PerfSignals(),PerfLevel.HIGH,1,2,20002,20000,10000)==Plan(PerfAssessment(PerfLevel.NORMAL,"calm"),3)
    }
}
