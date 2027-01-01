package com.aayoutube.app
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.*

internal object GeckoSleep {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var deadline=0L
    var minutesLeft by mutableLongStateOf(0)
        private set
    internal fun duration(minutes:Long):Long?=minutes.takeIf{it in 1L..1440L}?.times(60000L)
    private val tick=object:Runnable{
        override fun run(){
            if(deadline==0L)return
            val left=(deadline-SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            if(left==0L){cancel();GeckoHost.quit();return}
            minutesLeft=(left-1)/60000+1
            handler.postDelayed(this,(left-1)%60000+1)
        }
    }
    fun start(minutes:Long){
        val ms=duration(minutes)?:return
        cancel();deadline=SystemClock.elapsedRealtime()+ms;handler.post(tick)
    }
    fun cancel(){handler.removeCallbacks(tick);deadline=0;minutesLeft=0}
}
