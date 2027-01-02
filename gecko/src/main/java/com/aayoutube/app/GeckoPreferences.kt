package com.aayoutube.app
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import org.json.JSONObject

/** Keep the original preference keys; only expose options with an actual Gecko adapter. */
internal object GeckoPreferences {
    private lateinit var prefs:SharedPreferences
    private lateinit var app:Context
    val speeds=listOf(.5f,.75f,1f,1.25f,1.5f,1.75f,2f)
    val qualities=listOf("auto","tiny","small","medium","large","hd720","hd1080","hd1440","hd2160","highres")
    val fits=listOf("fit","fill","stretch")
    val captionModes=listOf("default","on","off")
    val seekChoices=listOf(5,10,15,30)
    val defaults=linkedMapOf("hideShorts" to true,"hidePromos" to true,"hideComments" to false,"hideEndCards" to false,
        "loopVideo" to false,"autoContinue" to true,"sponsorBlock" to true,"sponsorExtra" to false,"returnDislike" to true,"blockAds" to true)
    var flags by mutableStateOf(defaults.toMap())
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var rememberSpeed by mutableStateOf(true)
        private set
    var speedPerChannel by mutableStateOf(true)
        private set
    private lateinit var habitsPrefs:SharedPreferences
    private var channelSpeeds=GeckoChannelSpeeds()
    fun changeRememberSpeed(value:Boolean){rememberSpeed=value;prefs.edit().putBoolean("rememberSpeed",value).apply()}
    fun changeSpeedPerChannel(value:Boolean){speedPerChannel=value;prefs.edit().putBoolean("speedPerChannel",value).apply()}
    fun forgetChannelSpeeds(){channelSpeeds=GeckoChannelSpeeds();habitsPrefs.edit().remove("channelSpeeds").apply()}
    fun effectiveSpeed(channel:String):Float=(if(rememberSpeed&&speedPerChannel)channelSpeeds.of(channel) else null)?:speed
    fun recordSpeed(channel:String,value:Float){
        if(!rememberSpeed||!value.isFinite()||value !in .25f..2f)return
        val rate=GeckoPolicy.preferredSpeed(value)
        if(speedPerChannel&&channel.isNotBlank()){
            channelSpeeds=channelSpeeds.learned(channel,rate,speed)
            habitsPrefs.edit().putString("channelSpeeds",channelSpeeds.encode()).apply()
        }else if(rate!=speed)selectSpeed(rate)
    }
    var smartSong by mutableStateOf(true)
        private set
    fun changeSmartSong(value:Boolean){smartSong=value;prefs.edit().putBoolean("smartSongMode",value).apply();if(!value)GeckoHost.clearSongReduction()}
    var desktop by mutableStateOf(false)
        private set
    var mobileQuality by mutableStateOf("")
        private set
    var quality by mutableStateOf("hd720")
        private set
    var fit by mutableStateOf("fit")
        private set
    var captions by mutableStateOf("default")
        private set
    var skipSeeks by mutableStateOf(false)
        private set
    var seekSeconds by mutableIntStateOf(10)
        private set
    var zoom by mutableIntStateOf(100)
        private set
    var menuTimeout by mutableIntStateOf(3)
        private set
    var controlsLeft by mutableStateOf(false)
        private set
    var portraitPosition by mutableFloatStateOf(.5f)
        private set
    var landscapePosition by mutableFloatStateOf(.5f)
        private set
    fun selectMenuTimeout(value:Int){menuTimeout=GeckoPolicy.menuSeconds(value);prefs.edit().putInt("topMenuTimeoutSeconds",menuTimeout).apply()}
    fun changeControlsSide(value:Boolean){controlsLeft=value;prefs.edit().putBoolean("controlsOnLeft",value).apply()}
    fun saveRailPosition(landscape:Boolean,value:Float){
        val normalized=GeckoPolicy.railPosition(value)
        if(landscape)landscapePosition=normalized else portraitPosition=normalized
        prefs.edit().putFloat(if(landscape)"controlsPosLandscape" else "controlsPosPortrait",normalized).apply()
    }
    fun init(context:Context){
        if(::prefs.isInitialized)return
        app=context.applicationContext
        prefs=app.getSharedPreferences("aay_features",Context.MODE_PRIVATE)
        menuTimeout=GeckoPolicy.menuSeconds(prefs.getInt("topMenuTimeoutSeconds",3))
        controlsLeft=prefs.getBoolean("controlsOnLeft",false)
        portraitPosition=GeckoPolicy.railPosition(prefs.getFloat("controlsPosPortrait",.5f))
        landscapePosition=GeckoPolicy.railPosition(prefs.getFloat("controlsPosLandscape",.5f))
        smartSong=prefs.getBoolean("smartSongMode",true)
        desktop=prefs.getBoolean("desktopSite",false)
        mobileQuality=prefs.getString("mobileQuality","")?.takeIf(qualities::contains).orEmpty()
        flags=defaults.mapValues{(key,default)->prefs.getBoolean(key,default)}
        speed=GeckoPolicy.preferredSpeed(prefs.getFloat("playbackSpeed",1f))
        rememberSpeed=prefs.getBoolean("rememberSpeed",true)
        speedPerChannel=prefs.getBoolean("speedPerChannel",true)
        habitsPrefs=app.getSharedPreferences("playback_habits",Context.MODE_PRIVATE)
        channelSpeeds=GeckoChannelSpeeds.decode(habitsPrefs.getString("channelSpeeds",null))
        quality=prefs.getString("preferredQuality","hd720")?.takeIf(qualities::contains)?:"hd720"
        fit=prefs.getString("videoFit","fit")?.takeIf(fits::contains)?:"fit"
        captions=prefs.getString("captions","default")?.takeIf(captionModes::contains)?:"default"
        skipSeeks=prefs.getBoolean("skipSeeks",false)
        seekSeconds=GeckoPolicy.preferredSeek(prefs.getInt("seekSeconds",10))
        zoom=prefs.getInt("pageZoom",100).coerceIn(50,200)
    }
    fun toggle(key:String,value:Boolean){if(key in defaults){flags=flags+(key to value);prefs.edit().putBoolean(key,value).apply()}}
    fun selectSpeed(value:Float){speed=GeckoPolicy.preferredSpeed(value);prefs.edit().putFloat("playbackSpeed",speed).apply()}
    fun changeDesktop(value:Boolean){desktop=value;prefs.edit().putBoolean("desktopSite",value).apply();GeckoHost.changeDesktopMode()}
    fun selectMobileQuality(value:String){if(value.isEmpty()||value in qualities){mobileQuality=value;prefs.edit().putString("mobileQuality",value).apply()}}
    private fun effectiveQuality():String {
        val metered=runCatching{app.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered}.getOrDefault(false)
        return if(metered&&mobileQuality.isNotEmpty())mobileQuality else quality
    }
    fun selectQuality(value:String){if(value in qualities){quality=value;prefs.edit().putString("preferredQuality",value).apply()}}
    fun selectFit(value:String){if(value in fits){fit=value;prefs.edit().putString("videoFit",value).apply()}}
    fun selectCaptions(value:String){if(value in captionModes){captions=value;prefs.edit().putString("captions",value).apply()}}
    fun changeSkipSeeks(value:Boolean){skipSeeks=value;prefs.edit().putBoolean("skipSeeks",value).apply();GeckoPlaybackService.instance?.refresh()}
    fun selectSeek(value:Int){seekSeconds=GeckoPolicy.preferredSeek(value);prefs.edit().putInt("seekSeconds",seekSeconds).apply()}
    fun selectZoom(value:Int){zoom=value.coerceIn(50,200);prefs.edit().putInt("pageZoom",zoom).apply()}
    fun json(channel:String="",songReduced:Boolean=false):JSONObject=JSONObject().apply{
        flags.forEach{(k,v)->put(k,v)}
        put("speed",effectiveSpeed(channel).toDouble());put("rememberSpeed",rememberSpeed);put("quality",if(smartSong&&songReduced)"tiny" else effectiveQuality());put("fit",fit);put("captions",captions);put("zoom",zoom)
    }
}
