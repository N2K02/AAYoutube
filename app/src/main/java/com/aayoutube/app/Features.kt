package com.aayoutube.app

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** Saved quality values use YouTube's player codes, not display-dependent pixel sizes. */
internal object VideoQualityPolicy {
    private val levels = setOf("auto", "tiny", "small", "medium", "large",
        "hd720", "hd1080", "hd1440", "hd2160", "highres")
    fun isSupported(value: String): Boolean = value in levels
    fun normalize(value: String?): String = value?.takeIf(::isSupported) ?: "hd720"
    fun optional(value: String?): String = value?.takeIf(::isSupported).orEmpty()

    /** Offered in Settings; YouTube's own menu can still pick any other. */
    val choices = listOf("auto", "medium", "large", "hd720", "hd1080", "hd1440", "hd2160")
    fun label(value: String): String = when (value) {
        "" -> "Same as Wi-Fi"
        "auto" -> "Auto"
        "tiny" -> "144p"
        "small" -> "240p"
        "medium" -> "360p"
        "large" -> "480p"
        "highres" -> "4320p"
        else -> value.removePrefix("hd") + "p"
    }
}

/** Opt-in phone codec negotiation hint; never an assertion of decoder support. */
internal object AudioCompatibilityPolicy {
    val choices = listOf("auto", "aac-lc", "opus")
    fun normalize(value: String?): String = value?.takeIf(choices::contains) ?: "auto"
    fun label(value: String): String = when (normalize(value)) {
        "aac-lc" -> "Prefer AAC-LC"
        "opus" -> "Prefer Opus"
        else -> "Auto (default)"
    }
}

/** The switches on the Features page. Part of them is read by the page script (see aay.js). */
data class FeatureFlags(
    val blockAds: Boolean = true,
    val hideShorts: Boolean = true,
    val hidePromos: Boolean = true,
    val backgroundPlay: Boolean = true,
    /** 720p initially; manual quality picks become the default for subsequent videos. */
    val preferredQuality: String = "hd720",
    /** Quality on mobile data; empty follows [preferredQuality] until one is picked there. */
    val mobileQuality: String = "",
    val audioCompatibility: String = "auto",
    val autoPip: Boolean = true,
    val autoContinue: Boolean = true,
    val sponsorBlock: Boolean = true,
    val sponsorExtra: Boolean = false,
    val returnDislike: Boolean = true,
    val desktopSite: Boolean = false,
    /** Page text size in percent (bigger helps on a car screen). */
    val pageZoom: Int = 100,
    /** Open the last page you were on when the app starts. */
    val resumeLast: Boolean = false,
    /** App's watch-screen top header on phone and car; 0 keeps it visible. */
    val topMenuTimeoutSeconds: Int = TopMenuPolicy.DEFAULT_SECONDS,
    /** Floating video controls rail on the left instead of the right (phone and car). */
    val controlsOnLeft: Boolean = false,
    /** Where the controls sit along their edge (0..1); dragged by the user. */
    val controlsPosPortrait: Float = 0.5f,
    val controlsPosLandscape: Float = 0.5f,
    /** Opt-in car-only surface recovery; never changes the media service. */
    val experimentalVideo: Boolean = false,
    /** Speed every video starts at; a speed picked in YouTube's menu replaces it when remembered. */
    val playbackSpeed: Float = 1f,
    val rememberSpeed: Boolean = true,
    /** A speed picked while watching belongs to that channel instead of to every video. */
    val speedPerChannel: Boolean = true,
    val loopVideo: Boolean = false,
    /** Filled video (car, landscape, fullscreen): fit, fill (cropped) or stretch. */
    val videoFit: String = "fit",
    /** Android Auto / headset skip buttons seek 10 s instead of changing video. */
    val skipSeeks: Boolean = false,
    /** "default" leaves YouTube's own caption choice alone. */
    val captions: String = "default",
    /** Double-tap seek length; 10 is YouTube's own gesture. */
    val seekSeconds: Int = PlayerPrefsPolicy.YOUTUBE_SEEK_SECONDS,
    val hideComments: Boolean = false,
    val hideEndCards: Boolean = false,
    /** The smallest picture while nobody looks: in the background, with the screen off, in the car's music mode. */
    val smartSongMode: Boolean = true,
    /** Attempt to suspend unseen video independently of its quality; audio remains on the same player. */
    val suspendBackgroundVideo: Boolean = true,
    /** The phone's running Google Maps or Waze in a card over the car's video. Off: nothing of it is made or asked. */
    val mapCard: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("blockAds", blockAds)
        .put("hideShorts", hideShorts)
        .put("hidePromos", hidePromos)
        .put("backgroundPlay", backgroundPlay)
        .put("preferredQuality", preferredQuality)
        .put("audioCompatibility", AudioCompatibilityPolicy.normalize(audioCompatibility))
        .put("autoContinue", autoContinue)
        .put("sponsorBlock", sponsorBlock)
        .put("sbExtra", sponsorExtra)
        .put("returnDislike", returnDislike)
        .put("speed", playbackSpeed.toDouble())
        .put("rememberSpeed", rememberSpeed)
        .put("loop", loopVideo)
        .put("videoFit", VideoFitPolicy.normalize(videoFit))
        .put("captions", captions)
        .put("seekSeconds", seekSeconds)
        .put("hideComments", hideComments)
        .put("hideEndCards", hideEndCards)
        .put("smartSongMode", smartSongMode)
        .put("suspendBackgroundVideo", suspendBackgroundVideo)
}

/**
 * Settings that no longer exist. Background play never decodes the unseen video, for everyone, so an
 * old switch that was off must not stay behind and mean something else one day.
 */
internal object RetiredSettings {
    const val OLD_AUDIO_FILE = "aay_native_audio"
    private val keys = listOf("lowQuality", "qualityPolicyV2", "qualityPolicyV3", "nativeAudio", "localSabr",
        "nativeAudioProviderUrl", "videoCodec")

    fun clean(prefs: SharedPreferences) {
        val left = keys.filter(prefs::contains)
        if (left.isEmpty()) return
        prefs.edit().apply { left.forEach(::remove) }.apply()
    }
}

/** Saved settings (web process only). */
object Features {
    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(FeatureFlags())
    val state: StateFlow<FeatureFlags> = _state
    val current: FeatureFlags get() = _state.value

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("aay_features", Context.MODE_PRIVATE)
        val d = FeatureFlags()
        RetiredSettings.clean(prefs)
        context.applicationContext.deleteSharedPreferences(RetiredSettings.OLD_AUDIO_FILE)
        _state.value = FeatureFlags(
            blockAds = prefs.getBoolean("blockAds", d.blockAds),
            hideShorts = prefs.getBoolean("hideShorts", d.hideShorts),
            hidePromos = prefs.getBoolean("hidePromos", d.hidePromos),
            backgroundPlay = prefs.getBoolean("backgroundPlay", d.backgroundPlay),
            preferredQuality = VideoQualityPolicy.normalize(prefs.getString("preferredQuality", d.preferredQuality)),
            mobileQuality = VideoQualityPolicy.optional(prefs.getString("mobileQuality", d.mobileQuality)),
            audioCompatibility = AudioCompatibilityPolicy.normalize(runCatching { prefs.getString("audioCompatibility", d.audioCompatibility) }.getOrNull()),
            autoPip = prefs.getBoolean("autoPip", d.autoPip),
            autoContinue = prefs.getBoolean("autoContinue", d.autoContinue),
            sponsorBlock = prefs.getBoolean("sponsorBlock", d.sponsorBlock),
            sponsorExtra = prefs.getBoolean("sponsorExtra", d.sponsorExtra),
            returnDislike = prefs.getBoolean("returnDislike", d.returnDislike),
            desktopSite = prefs.getBoolean("desktopSite", d.desktopSite),
            pageZoom = prefs.getInt("pageZoom", d.pageZoom).coerceIn(50, 200),
            resumeLast = prefs.getBoolean("resumeLastPage", d.resumeLast),
            topMenuTimeoutSeconds = TopMenuPolicy.normalize(
                prefs.getInt("topMenuTimeoutSeconds", d.topMenuTimeoutSeconds)
            ),
            controlsOnLeft = prefs.getBoolean("controlsOnLeft", d.controlsOnLeft),
            controlsPosPortrait = ControlsSidePolicy.normalize(prefs.getFloat("controlsPosPortrait", d.controlsPosPortrait)),
            controlsPosLandscape = ControlsSidePolicy.normalize(prefs.getFloat("controlsPosLandscape", d.controlsPosLandscape)),
            // The Experimental video page was removed: the car recovery tests stay off for everyone.
            experimentalVideo = false.also { if (prefs.contains("experimentalVideo")) prefs.edit().remove("experimentalVideo").apply() },
            playbackSpeed = PlayerPrefsPolicy.normalizeSpeed(prefs.getFloat("playbackSpeed", d.playbackSpeed)),
            rememberSpeed = prefs.getBoolean("rememberSpeed", d.rememberSpeed),
            speedPerChannel = prefs.getBoolean("speedPerChannel", d.speedPerChannel),
            loopVideo = prefs.getBoolean("loopVideo", d.loopVideo),
            videoFit = VideoFitPolicy.normalize(prefs.getString("videoFit", d.videoFit)),
            skipSeeks = prefs.getBoolean("skipSeeks", d.skipSeeks),
            captions = PlayerPrefsPolicy.normalizeCaptions(prefs.getString("captions", d.captions)),
            seekSeconds = PlayerPrefsPolicy.normalizeSeek(prefs.getInt("seekSeconds", d.seekSeconds)),
            hideComments = prefs.getBoolean("hideComments", d.hideComments),
            hideEndCards = prefs.getBoolean("hideEndCards", d.hideEndCards),
            smartSongMode = prefs.getBoolean("smartSongMode", d.smartSongMode),
            suspendBackgroundVideo = prefs.getBoolean("suspendBackgroundVideo", d.suspendBackgroundVideo),
            mapCard = prefs.getBoolean("mapCard", d.mapCard),
        )
    }

    fun update(change: (FeatureFlags) -> FeatureFlags) {
        val n = change(_state.value).let {
            it.copy(topMenuTimeoutSeconds = TopMenuPolicy.normalize(it.topMenuTimeoutSeconds),
                preferredQuality = VideoQualityPolicy.normalize(it.preferredQuality),
                mobileQuality = VideoQualityPolicy.optional(it.mobileQuality),
                audioCompatibility = AudioCompatibilityPolicy.normalize(it.audioCompatibility),
                playbackSpeed = PlayerPrefsPolicy.normalizeSpeed(it.playbackSpeed),
                seekSeconds = PlayerPrefsPolicy.normalizeSeek(it.seekSeconds),
                captions = PlayerPrefsPolicy.normalizeCaptions(it.captions))
        }
        _state.value = n
        prefs.edit()
            .putBoolean("blockAds", n.blockAds)
            .putBoolean("hideShorts", n.hideShorts)
            .putBoolean("hidePromos", n.hidePromos)
            .putBoolean("backgroundPlay", n.backgroundPlay)
            .putString("preferredQuality", n.preferredQuality)
            .putString("mobileQuality", n.mobileQuality)
            .putString("audioCompatibility", n.audioCompatibility)
            .putBoolean("autoPip", n.autoPip)
            .putBoolean("autoContinue", n.autoContinue)
            .putBoolean("sponsorBlock", n.sponsorBlock)
            .putBoolean("sponsorExtra", n.sponsorExtra)
            .putBoolean("returnDislike", n.returnDislike)
            .putBoolean("desktopSite", n.desktopSite)
            .putInt("pageZoom", n.pageZoom)
            .putBoolean("resumeLastPage", n.resumeLast)
            .putInt("topMenuTimeoutSeconds", n.topMenuTimeoutSeconds)
            .putBoolean("controlsOnLeft", n.controlsOnLeft)
            .putFloat("controlsPosPortrait", n.controlsPosPortrait)
            .putFloat("controlsPosLandscape", n.controlsPosLandscape)
            .putFloat("playbackSpeed", n.playbackSpeed)
            .putBoolean("rememberSpeed", n.rememberSpeed)
            .putBoolean("speedPerChannel", n.speedPerChannel)
            .putBoolean("loopVideo", n.loopVideo)
            .putString("videoFit", VideoFitPolicy.normalize(n.videoFit))
            .putBoolean("skipSeeks", n.skipSeeks)
            .putString("captions", n.captions)
            .putInt("seekSeconds", n.seekSeconds)
            .putBoolean("hideComments", n.hideComments)
            .putBoolean("hideEndCards", n.hideEndCards)
            .putBoolean("smartSongMode", n.smartSongMode)
            .putBoolean("suspendBackgroundVideo", n.suspendBackgroundVideo)
            .putBoolean("mapCard", n.mapCard)
            .apply()
    }
}
