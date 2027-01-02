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
    var secondsLeft by mutableLongStateOf(0)
        private set
    private var watched=false
    fun setWatched(value:Boolean){if(watched!=value){watched=value;if(deadline>0){handler.removeCallbacks(tick);handler.post(tick)}}}
    internal fun duration(minutes:Long):Long?=minutes.takeIf{it in 1L..1440L}?.times(60000L)
    internal fun durationFor(amount:Long,hours:Boolean):Long?=if(hours)amount.takeIf{it in 1L..24L}?.times(3600000L) else duration(amount)
    internal fun tickDelay(left:Long,watched:Boolean):Long=if(left<=0)0L else if(watched)minOf(left,1000L) else (left-1)%60000+1
    private val tick=object:Runnable{
        override fun run(){
            if(deadline==0L)return
            val left=(deadline-SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            if(left==0L){cancel();GeckoHost.quit();return}
            minutesLeft=(left-1)/60000+1
            secondsLeft=(left-1)/1000+1
            handler.postDelayed(this,tickDelay(left,watched))
        }
    }
    fun start(minutes:Long)=startAmount(minutes,false)
    fun startAmount(amount:Long,hours:Boolean){
        val ms=durationFor(amount,hours)?:return
        cancel();deadline=SystemClock.elapsedRealtime()+ms;handler.post(tick)
    }
    fun cancel(){handler.removeCallbacks(tick);deadline=0;minutesLeft=0;secondsLeft=0}
}
