package com.aayoutube.app
internal object GeckoPolicy {
    private val native by lazy { runCatching { System.loadLibrary("aay_timed_text") }.isSuccess }
    const val PAUSED_CONTROLS_MS=5*60*1000L
    fun menuSeconds(value:Int):Int {
        val result=if(native)runCatching{NativeTimedTextBridge.mediaPolicy(36,0,value.toLong(),0L).toInt()}.getOrNull() else null
        return result?:if(value in listOf(0,1,2,3,5,10,15))value else 3
    }
    fun menuTimeoutMs(value:Int)=menuSeconds(value)*1000L
    // UI visibility is independent of media state, navigation URL and extension health.
    // Keep the same active compositor while native settings cover the phone view.
    fun sessionActive(phoneStarted:Boolean,carShown:Boolean)=phoneStarted||carShown
    fun phoneVisible(started:Boolean,pip:Boolean,pending:Boolean)=started||pip||pending
    fun canStartPlaybackService(phoneVisible:Boolean,carVisible:Boolean)=phoneVisible||carVisible
    fun skipAvailable(nativeTrack:Boolean,nativeSeek:Boolean,domTrack:Boolean,domSeek:Boolean)=nativeTrack||nativeSeek||domTrack||domSeek
    fun skipRoute(preferSeek:Boolean,nativeTrack:Boolean,nativeSeek:Boolean,domTrack:Boolean,domSeek:Boolean):Int = when{
        preferSeek&&nativeSeek->2
        preferSeek&&domSeek->4
        nativeTrack->1
        domTrack->3
        nativeSeek->2
        domSeek->4
        else->0
    }
    fun floatingMenuAllowed(started:Boolean,settings:Boolean,pip:Boolean)=started&&!settings&&!pip
    fun loadStalled(loading:Boolean,idleMs:Long)=loading&&idleMs>=20000L
    fun railPosition(value:Float):Float=if(value.isNaN()) .5f else value.coerceIn(0f,1f)
    fun dragRail(position:Float,delta:Float,travel:Float):Float=
        if(!delta.isFinite()||!travel.isFinite()||travel<=0f)railPosition(position) else railPosition(railPosition(position)+delta/travel)
    fun transportReady(hasMedia:Boolean,supported:Boolean,pending:Boolean)=hasMedia&&supported&&!pending
    fun songReduction(enabled:Boolean,background:Boolean,playing:Boolean,hidden:Boolean,decodedProgress:Boolean,age:Long):Boolean {
        val flags=(if(enabled)1 else 0) or (if(background)2 else 0) or (if(playing)4 else 0) or (if(hidden)8 else 0) or (if(decodedProgress)16 else 0)
        return native&&runCatching{NativeTimedTextBridge.mediaPolicy(37,flags,age,0L)==1L}.getOrDefault(false)
    }
    private val youtubeHosts=setOf("youtube.com","www.youtube.com","m.youtube.com","music.youtube.com","youtu.be")
    private val authHosts=setOf("accounts.google.com","accounts.youtube.com","consent.google.com","consent.youtube.com")
    private fun trustedHost(url:String?):String?=runCatching{
        val uri=java.net.URI(url?:return null)
        if(!uri.scheme.equals("https",true)||uri.rawUserInfo!=null||uri.port!=-1)null
        else uri.host?.lowercase(java.util.Locale.ROOT)
    }.getOrNull()
    fun youtubePage(url:String?)=trustedHost(url) in youtubeHosts
    fun authenticationPage(url:String?):Boolean {
        if(trustedHost(url) in authHosts)return true
        if(!youtubePage(url))return false
        val path=runCatching{java.net.URI(url).path}.getOrNull().orEmpty().trimEnd('/')
        return path in setOf("/signin","/login","/logout","/signout")
    }
    fun allowedNavigation(url:String)=youtubePage(url)||authenticationPage(url)
    fun playbackPage(url:String?)=youtubePage(url)&&!authenticationPage(url)
    fun allowedExternalIntent(url:String)=playbackPage(url)
    // Browse-only sessions may display feeds, but video destinations belong to the one player.
    fun browseVideo(url:String?):Boolean {
        if(!playbackPage(url))return false
        val uri=runCatching{java.net.URI(url)}.getOrNull()?:return false
        val path=uri.path.orEmpty().trimEnd('/')
        return uri.host.equals("youtu.be",true)&&path.isNotEmpty()||path=="/watch"||path.startsWith("/shorts/")||path.startsWith("/live/")||path.startsWith("/embed/")
    }
    fun allowedExtension(url:String?,topLevel:Boolean)=topLevel&&playbackPage(url)
    fun allowPlayback(youtube:Boolean,auth:Boolean)=youtube&&!auth
    fun allowedPopup(url:String,source:String?,gesture:Boolean,redirect:Boolean)=
        allowedNavigation(url)&&source!=null&&allowedNavigation(source)&&(gesture||redirect)
    fun pausedDeadline(playing:Boolean,previous:Long,now:Long):Long {
        val result=if(native)runCatching{NativeTimedTextBridge.mediaPolicy(35,if(playing)1 else 0,previous,now)}.getOrNull() else null
        return result?:if(playing||now<0L)-1L else if(previous>=0L)previous else now.coerceAtMost(Long.MAX_VALUE-PAUSED_CONTROLS_MS)+PAUSED_CONTROLS_MS
    }
    private fun flag(value:Boolean,bit:Int)=if(value) 1 shl bit else 0
    // Android supplies facts; Rust owns the session policy. Fail closed if JNI is unavailable.
    private fun sessionDecision(flags:Int):Int =
        if(!native) -1 else runCatching { NativeTimedTextBridge.mediaPolicy(34,flags,0L,0L).toInt() }.getOrDefault(-1)
    private fun decision(flags:Int,bit:Int)=sessionDecision(flags).let{it>=0 && it and (1 shl bit)!=0}
    fun visible(started:Boolean,settings:Boolean)=
        if(native) decision(flag(started,0) or flag(!settings,1),0) else started&&!settings
    fun highPriority(started:Boolean,playing:Boolean)=
        if(native) decision(flag(started,0) or flag(playing,2),1) else started||playing
    fun pauseForVisibility(backgroundAudio:Boolean,started:Boolean,playing:Boolean):Boolean {
        val result=sessionDecision(flag(started,0) or flag(playing,2) or flag(backgroundAudio,3))
        return if(result<0) !backgroundAudio&&!started&&playing else result and 4!=0
    }
    fun canEnterPip(supported:Boolean,started:Boolean,settings:Boolean,inPip:Boolean,playing:Boolean):Boolean {
        val flags=flag(started,0) or flag(!settings,1) or flag(playing,2) or flag(supported,4) or flag(inPip,5)
        return if(native) decision(flags,3) else supported&&started&&!settings&&!inPip&&playing
    }
    fun thermal(status:Int,memory:Int,current:Int,changed:Long,calm:Long,now:Long):Int =
        if(!native) -1 else runCatching { NativeTimedTextBridge.performanceStep(status,Int.MIN_VALUE,false,memory,false,0,0L,current,changed,calm,now,20000L,10000L) }.getOrDefault(-1)
    fun recoveryFlags(playing:Boolean,visible:Boolean,enabled:Boolean,wanted:Boolean,unused:Boolean):Int =
        (if(playing) 1 else 0) or (if(visible) 2 else 0) or (if(enabled) 4 else 0) or (if(wanted) 8 else 0) or (if(unused) 16 else 0)
    fun recover(playing:Boolean,visible:Boolean,enabled:Boolean,wanted:Boolean,unused:Boolean,stalls:Int,age:Long):Boolean {
        val flags=recoveryFlags(playing,visible,enabled,wanted,unused)
        if(stalls !in 0..3 || age<0) return false
        return native && runCatching { NativeTimedTextBridge.mediaPolicy(33,flags,stalls.toLong(),age)==1L }.getOrDefault(false)
    }
    fun preferredSpeed(value:Float):Float {
        val values=listOf(.5f,.75f,1f,1.25f,1.5f,1.75f,2f)
        val index=if(native)runCatching{NativeTimedTextBridge.mediaPolicy(12,0,value.toRawBits().toLong(),0L).toInt()}.getOrNull() else null
        return index?.let(values::getOrNull)?:if(value.isFinite())values.minByOrNull{kotlin.math.abs(it-value)}?:1f else 1f
    }
    fun preferredSeek(value:Int):Int {
        val result=if(native)runCatching{NativeTimedTextBridge.mediaPolicy(11,0,value.toLong(),0L).toInt()}.getOrNull() else null
        return (result?:value).takeIf{it in listOf(5,10,15,30)}?:10
    }
    fun skip(position:Long,duration:Long,forward:Boolean,seconds:Int):Long {
        val delta=preferredSeek(seconds)*1000L
        val target=if(forward)position.coerceIn(0L,Long.MAX_VALUE-delta)+delta else (position.coerceAtLeast(0L)-delta).coerceAtLeast(0L)
        return seek(target,duration)?:0L
    }
    fun milliseconds(seconds: Double): Long = if(seconds.isFinite() && seconds>=0 && seconds<=Long.MAX_VALUE/1000.0) (seconds*1000).toLong() else -1L
    fun position(seconds: Double,duration: Long): Long = milliseconds(seconds).let { if(it>=0 && duration>=0) it.coerceAtMost(duration) else it }
    fun rate(value: Double): Float = if(value.isFinite() && value in 0.25..4.0) value.toFloat() else 1f
    fun seek(position: Long,duration: Long): Long? = if(position<0) null else if(duration>=0) position.coerceAtMost(duration) else position
    /** Whether to suspend GeckoView video decoding when only car audio is needed. */
    fun audioOnlySuspend(carShown: Boolean, phoneVisible: Boolean, playing: Boolean): Boolean =
        carShown && !phoneVisible && playing

    fun evidence(elapsed: Long, advance: Long, frames: Long, rate: Double, same: Boolean, decodedCounter:Boolean=true): String {
        if (!same || elapsed !in 5000L..120000L || advance < 0 || frames !in 0L..600000L ||
            !rate.isFinite() || rate !in 0.25..4.0) return "unknown"
        val progress = (advance * 1000.0 / (elapsed * rate)).coerceIn(0.0,600000.0).toLong()
        if (progress < 500) return "clock-stalled"
        if (frames != 0L) return "frames-observed"
        if (!decodedCounter) return "zero-browser-frames-unverified"
        return if (!native || runCatching { NativeTimedTextBridge.mediaPolicy(32,0,progress,frames)==1L }.getOrDefault(false))
            "zero-frames-observed" else "unknown"
    }
}
