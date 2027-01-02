package com.aayoutube.app
import android.app.*
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.MediaMetadata
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.media.MediaDescription
import android.media.browse.MediaBrowser
import android.service.media.MediaBrowserService
import android.content.pm.PackageManager
import android.content.pm.ApplicationInfo
import org.mozilla.geckoview.MediaSession as GeckoMediaSession

/** Foreground lifetime and Android media controls for the one Gecko player. */
class GeckoPlaybackService : MediaBrowserService() {
    companion object {
        internal var instance: GeckoPlaybackService?=null
            private set
        private const val CHANNEL="aay_gecko_media"
        private const val ID=703
        private const val ACTION_CAR_ATTACHED="com.aayoutube.app.CAR_ATTACHED"
        private const val ACTION_CAR_DETACHED="com.aayoutube.app.CAR_DETACHED"

        /** Called by the car screen when it is created / destroyed. */
        fun carAttached(context: android.content.Context, attached: Boolean) {
            runCatching {
                val intent = Intent(context, GeckoPlaybackService::class.java)
                    .setAction(if (attached) ACTION_CAR_ATTACHED else ACTION_CAR_DETACHED)
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { android.util.Log.w("GeckoMedia", "Car foreground request failed: ${it.javaClass.simpleName}") }
        }
    }
    private lateinit var controls: MediaSession
    private val handler=Handler(Looper.getMainLooper())
    private var foreground=false
    private var stopping=false
    private var lastBrowseTitle=""
    private var receiverRegistered=false
    private var pauseDeadline=-1L
    private var hadPlayback=false
    private var carAttached=false
    private val demote=Runnable { if(!GeckoHost.playing&&!carAttached&&foreground){stopForeground(STOP_FOREGROUND_DETACH);foreground=false} }
    private val idle=Runnable { if(!GeckoHost.playing && !carAttached) finishPlayback() }
    private val noisy=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){
            if(intent?.action==AudioManager.ACTION_AUDIO_BECOMING_NOISY && GeckoHost.playing) GeckoHost.pause()
        }
    }
    override fun onCreate() {
        super.onCreate(); instance=this
        GeckoLibrary.init(this)
        val filter=IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if(Build.VERSION.SDK_INT>=33) registerReceiver(noisy,filter,Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(noisy,filter)
        receiverRegistered=true
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"AAYouTube playback",NotificationManager.IMPORTANCE_LOW))
        controls=MediaSession(this,"AAYouTube").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if(GeckoHost.hasMedia){stopping=false;GeckoHost.play()} }
                override fun onPlayFromMediaId(mediaId:String?,extras:Bundle?){
                    when {
                        mediaId=="current" && GeckoHost.hasMedia -> {stopping=false;GeckoHost.play()}
                        mediaId?.startsWith("q:")==true -> onPlayFromSearch(mediaId.removePrefix("q:"),extras)
                        mediaId!=null && GeckoHost.session!=null && (GeckoLibrary.recents+GeckoLibrary.favourites).any{it.id==mediaId} -> GeckoHost.openSaved(mediaId)
                    }
                }
                override fun onPause()=GeckoHost.pause()
                override fun onStop()=GeckoHost.stopPlayback()
                override fun onSkipToNext()=GeckoHost.next()
                override fun onSkipToPrevious()=GeckoHost.previous()
                override fun onSeekTo(pos: Long)=GeckoHost.seek(pos)
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    if (query.isNullOrBlank()) onPlay()
                    else GeckoHost.search(query)
                }
                override fun onFastForward() {
                    if (GeckoHost.positionMs>=0 && GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)) {
                        val target=(GeckoHost.positionMs+30_000L).coerceAtMost(if(GeckoHost.durationMs>0) GeckoHost.durationMs else Long.MAX_VALUE)
                        GeckoHost.seek(target)
                    }
                }
                override fun onRewind() {
                    if (GeckoHost.positionMs>=0 && GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)) {
                        GeckoHost.seek((GeckoHost.positionMs-10_000L).coerceAtLeast(0L))
                    }
                }
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        "favourite" -> { if(GeckoHost.videoId.isNotEmpty()) GeckoLibrary.toggle(GeckoHost.videoId,GeckoHost.title,GeckoHost.artist) }
                        "exit" -> finishPlayback()
                    }
                }
            }); isActive=true
        }
        sessionToken=controls.sessionToken
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        when (intent?.action) {
            ACTION_CAR_ATTACHED -> {
                carAttached=true
                handler.removeCallbacks(idle)
                stopping=false
                if (GeckoHost.playing || GeckoHost.hasMedia) refresh(requireForeground=true)
                return START_NOT_STICKY
            }
            ACTION_CAR_DETACHED -> {
                carAttached=false
                if (!GeckoHost.playing) {
                    val remaining=(pauseDeadline-SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    if (remaining==0L) finishPlayback() else handler.postDelayed(idle,remaining)
                }
                return START_NOT_STICKY
            }
        }
        if (intent?.action != null || GeckoHost.session == null) { if (!GeckoHost.playing) stopSelf(startId); return START_NOT_STICKY }
        stopping=false
        refresh(requireForeground=intent?.action==null); return START_NOT_STICKY
    }
    private fun action(name:String,request:Int)=PendingIntent.getBroadcast(this,request,Intent(this,GeckoMediaActionReceiver::class.java).setAction(name),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    internal fun refreshState() {
        if(!::controls.isInitialized) return
        val playing=GeckoHost.playing
        val metadata=MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,GeckoHost.title).putString(MediaMetadata.METADATA_KEY_ARTIST,GeckoHost.artist)
        if(GeckoHost.durationMs>=0) metadata.putLong(MediaMetadata.METADATA_KEY_DURATION,GeckoHost.durationMs)
        controls.setMetadata(metadata.build())
        var actions=PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_PLAY_FROM_SEARCH or PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        if(GeckoHost.supports(GeckoMediaSession.Feature.NEXT_TRACK) || GeckoPreferences.skipSeeks && GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)) actions=actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if(GeckoHost.supports(GeckoMediaSession.Feature.PREVIOUS_TRACK) || GeckoPreferences.skipSeeks && GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)) actions=actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if(GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)) actions=actions or PlaybackState.ACTION_SEEK_TO
        controls.setPlaybackState(PlaybackState.Builder().setActions(if(GeckoHost.hasMedia)actions else 0L)
            .setState(if(playing) PlaybackState.STATE_PLAYING else if(GeckoHost.hasMedia) PlaybackState.STATE_PAUSED else PlaybackState.STATE_NONE,GeckoHost.positionMs,if(playing) GeckoHost.speed else 0f).build())
    }
    internal fun refresh(requireForeground:Boolean=false) {
        if(!::controls.isInitialized || stopping && !GeckoHost.playing && !requireForeground) return
        if(GeckoHost.playing){stopping=false;hadPlayback=true}
        // Android Auto may bind merely to browse. Never create an idle notification for that.
        if(!hadPlayback && !requireForeground){refreshState();return}
        val browseTitle=if(GeckoHost.hasMedia) GeckoHost.title else ""
        if(browseTitle!=lastBrowseTitle){lastBrowseTitle=browseTitle;notifyChildrenChanged("root")}
        refreshState()
        val playing=GeckoHost.playing
        val next=GeckoHost.supports(GeckoMediaSession.Feature.NEXT_TRACK)||GeckoPreferences.skipSeeks&&GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)
        val previous=GeckoHost.supports(GeckoMediaSession.Feature.PREVIOUS_TRACK)||GeckoPreferences.skipSeeks&&GeckoHost.supports(GeckoMediaSession.Feature.SEEK_TO)
        val builder=Notification.Builder(this,CHANNEL).setSmallIcon(com.aayoutube.app.R.drawable.ic_stat_app).setContentTitle(GeckoHost.title).setContentText("AAYouTube · Gecko")
            .setContentIntent(PendingIntent.getActivity(this,1,Intent(this,GeckoMainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setOngoing(playing).setVisibility(Notification.VISIBILITY_PUBLIC)
        if(previous) builder.addAction(Notification.Action.Builder(android.R.drawable.ic_media_previous,"Previous",action("previous",4)).build())
        builder.addAction(Notification.Action.Builder(if(playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,if(playing) "Pause" else "Play",action(if(playing) "pause" else "play",2)).build())
        if(next) builder.addAction(Notification.Action.Builder(android.R.drawable.ic_media_next,"Next",action("next",5)).build())
        builder.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Stop",action("stop",3)).build())
        val count=2 + (if(previous) 1 else 0) + (if(next) 1 else 0)
        val compact=IntArray(minOf(3,count)) { it }
        val notification=builder.setStyle(Notification.MediaStyle().setMediaSession(controls.sessionToken).setShowActionsInCompactView(*compact)).build()
        handler.removeCallbacks(idle)
        handler.removeCallbacks(demote)
        val now=SystemClock.elapsedRealtime()
        pauseDeadline=GeckoPolicy.pausedDeadline(playing,pauseDeadline,now)
        try {
            if(playing || requireForeground){startForeground(ID,notification);foreground=true}
            if(!playing){
                if(foreground && !carAttached)handler.postDelayed(demote,2000L)
                getSystemService(NotificationManager::class.java).notify(ID,notification)
                if(!carAttached){
                    val remaining=(pauseDeadline-SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    if(remaining==0L) finishPlayback() else handler.postDelayed(idle,remaining)
                }
            }
        } catch(_:RuntimeException){GeckoHost.pause();finishPlayback()}
    }
    internal fun finishPlayback(){
        handler.removeCallbacks(idle)
        handler.removeCallbacks(demote)
        stopping=true;pauseDeadline=-1L;hadPlayback=false
        stopForeground(STOP_FOREGROUND_REMOVE);foreground=false
        getSystemService(NotificationManager::class.java).cancel(ID)
        stopSelf()
    }
    override fun onTaskRemoved(rootIntent:Intent?){
        if(!GeckoHost.playing) GeckoHost.quit()
        super.onTaskRemoved(rootIntent)
    }
    override fun onGetRoot(clientPackageName:String,clientUid:Int,rootHints:Bundle?):BrowserRoot? {
        val verified=packageManager.getPackagesForUid(clientUid)?.contains(clientPackageName)==true
        if(!verified) return null
        val trusted=clientUid==Process.myUid() || clientUid==Process.SYSTEM_UID ||
            (clientPackageName=="com.google.android.projection.gearhead" && runCatching {
                val app=packageManager.getApplicationInfo(clientPackageName,0)
                app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0 ||
                    packageManager.checkSignatures(clientPackageName,"com.google.android.gms")==PackageManager.SIGNATURE_MATCH
            }.getOrDefault(false))
        return if(trusted) BrowserRoot("root",null) else null
    }
    internal fun libraryChanged(){notifyChildrenChanged("recent");notifyChildrenChanged("favourites")}
    override fun onSearch(query:String,extras:Bundle?,result:Result<MutableList<MediaBrowser.MediaItem>>){
        result.sendResult(mutableListOf(MediaBrowser.MediaItem(MediaDescription.Builder().setMediaId("q:$query")
            .setTitle("Play search results").setSubtitle(query).build(),MediaBrowser.MediaItem.FLAG_PLAYABLE)))
    }
    override fun onLoadChildren(parentId:String,result:Result<MutableList<MediaBrowser.MediaItem>>){
        val items=mutableListOf<MediaBrowser.MediaItem>()
        if(parentId=="root" && GeckoHost.hasMedia) {
            items.add(MediaBrowser.MediaItem(MediaDescription.Builder().setMediaId("current")
                .setTitle(GeckoHost.title).setSubtitle(GeckoHost.artist).build(),MediaBrowser.MediaItem.FLAG_PLAYABLE))
        }
        if(parentId=="root"){
            for((id,label) in listOf("recent" to "Recently played","favourites" to "Favourites")) items.add(MediaBrowser.MediaItem(MediaDescription.Builder().setMediaId(id).setTitle(label).build(),MediaBrowser.MediaItem.FLAG_BROWSABLE))
        }
        val saved=when(parentId){"recent"->GeckoLibrary.recents;"favourites"->GeckoLibrary.favourites;else->emptyList()}
        saved.forEach{items.add(MediaBrowser.MediaItem(MediaDescription.Builder().setMediaId(it.id).setTitle(it.title).setSubtitle(it.artist).build(),MediaBrowser.MediaItem.FLAG_PLAYABLE))}
        result.sendResult(items)
    }
    override fun onDestroy(){
        handler.removeCallbacks(idle)
        handler.removeCallbacks(demote)
        if(receiverRegistered){unregisterReceiver(noisy);receiverRegistered=false}
        if(instance===this){instance=null;if(GeckoHost.playing) GeckoHost.pause();getSystemService(NotificationManager::class.java).cancel(ID)}
        if(::controls.isInitialized){controls.isActive=false;controls.release()}
        super.onDestroy()
    }
}
