package com.aayoutube.app
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
/** Only the app's immutable notification PendingIntents dispatch these commands. */
class GeckoMediaActionReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        if(GeckoHost.session==null) return
        when(intent.action){
            "play"->GeckoHost.play()
            "pause"->GeckoHost.pause()
            "next"->GeckoHost.next()
            "previous"->GeckoHost.previous()
            "stop"->GeckoHost.stopPlayback()
        }
    }
}
