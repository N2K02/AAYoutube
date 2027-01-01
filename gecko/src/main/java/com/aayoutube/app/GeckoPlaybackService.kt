package com.aayoutube.app
import android.app.*
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.MediaMetadata
import android.os.IBinder

/** Foreground lifetime and Android media controls for the one Gecko player. */
class GeckoPlaybackService : Service() {
    companion object {
        internal var instance: GeckoPlaybackService?=null
            private set
        private const val CHANNEL="aay_gecko_media"
        private const val ID=703
    }
    private lateinit var controls: MediaSession
    override fun onCreate() {
        super.onCreate(); instance=this
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"AAYouTube playback",NotificationManager.IMPORTANCE_LOW))
        controls=MediaSession(this,"AAYouTube").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay()=GeckoHost.play()
                override fun onPause()=GeckoHost.pause()
                override fun onStop()=GeckoHost.stopPlayback()
            }); isActive=true
        }
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        when(intent?.action) { "play"->GeckoHost.play(); "pause"->GeckoHost.pause(); "stop"->{GeckoHost.stopPlayback();return START_NOT_STICKY} }
        refresh(); return START_NOT_STICKY
    }
    private fun action(name:String,request:Int)=PendingIntent.getService(this,request,Intent(this,GeckoPlaybackService::class.java).setAction(name),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    internal fun refresh() {
        if(!::controls.isInitialized) return
        val playing=GeckoHost.playing
        controls.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,GeckoHost.title).build())
        controls.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
            .setState(if(playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,PlaybackState.PLAYBACK_POSITION_UNKNOWN,if(playing) 1f else 0f).build())
        val notification=Notification.Builder(this,CHANNEL).setSmallIcon(com.aayoutube.app.R.drawable.ic_stat_app).setContentTitle(GeckoHost.title).setContentText("AAYouTube · Gecko")
            .setContentIntent(PendingIntent.getActivity(this,1,Intent(this,GeckoMainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setOngoing(playing).setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(if(playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,if(playing) "Pause" else "Play",action(if(playing) "pause" else "play",2)).build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Stop",action("stop",3)).build())
            .setStyle(Notification.MediaStyle().setMediaSession(controls.sessionToken).setShowActionsInCompactView(0,1)).build()
        // Meet startForegroundService's deadline even if playback paused before service startup.
        startForeground(ID,notification)
        if(!playing) finishPlayback()
    }
    internal fun finishPlayback() { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    override fun onBind(intent: Intent?): IBinder?=null
    override fun onDestroy() { if(instance===this) instance=null; if(::controls.isInitialized){ controls.isActive=false; controls.release() }; super.onDestroy() }
}
