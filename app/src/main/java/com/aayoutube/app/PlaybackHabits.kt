package com.aayoutube.app

import android.app.Application
import android.content.SharedPreferences
import android.net.ConnectivityManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** Speeds learned from what the user picks: talks at 1.5x and music at 1x need no menu any more. */
internal data class ChannelSpeeds(private val entries: List<Pair<String, Float>> = emptyList()) {
    val size: Int get() = entries.size

    fun of(channel: String): Float? = key(channel)?.let { k -> entries.firstOrNull { it.first == k }?.second }

    /** The most recent pick wins. A channel put back to the usual speed needs no entry. */
    fun learned(channel: String, speed: Float, usual: Float): ChannelSpeeds {
        val k = key(channel) ?: return this
        val others = entries.filter { it.first != k }
        return ChannelSpeeds(if (speed == usual) others else (listOf(k to speed) + others).take(LIMIT))
    }

    fun encode(): String = entries.joinToString("\n") { "${it.second} ${it.first}" }

    companion object {
        const val LIMIT = 300
        private fun key(channel: String): String? =
            channel.lowercase().replace(Regex("\\s+"), " ").trim().take(100).takeIf { it.isNotEmpty() }

        fun decode(text: String?): ChannelSpeeds = ChannelSpeeds(text.orEmpty().lineSequence().mapNotNull { line ->
            val speed = line.substringBefore(' ').toFloatOrNull()?.takeIf { it in 0.25f..2f }
            val channel = key(line.substringAfter(' ', ""))
            if (speed == null || channel == null) null else channel to speed
        }.toList())
    }
}

internal object PlaybackHabitsPolicy {
    /** What a new video on [channel] starts at. */
    fun speed(f: FeatureFlags, speeds: ChannelSpeeds, channel: String): Float =
        (if (f.rememberSpeed && f.speedPerChannel) speeds.of(channel) else null) ?: f.playbackSpeed

    /** Mobile data keeps its own quality once one was chosen there. */
    fun quality(f: FeatureFlags, metered: Boolean): String =
        if (metered && f.mobileQuality.isNotEmpty()) f.mobileQuality else f.preferredQuality
}

/** Applies what was learned to the player page. Kept on the phone, in the app's own settings. */
internal object PlaybackHabits {
    private const val KEY = "channelSpeeds"
    private var prefs: SharedPreferences? = null
    private var channel = ""
    private var metered = false
    private val _speeds = MutableStateFlow(ChannelSpeeds())
    val speeds: StateFlow<ChannelSpeeds> = _speeds

    fun init(application: Application) {
        val saved = application.getSharedPreferences("playback_habits", 0)
        prefs = saved
        _speeds.value = ChannelSpeeds.decode(saved.getString(KEY, null))
        metered = runCatching {
            application.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        }.getOrDefault(false)
    }

    /** [config] with the speed and quality that fit this channel and connection. */
    fun adapt(config: JSONObject, f: FeatureFlags): JSONObject = config
        .put("speed", PlaybackHabitsPolicy.speed(f, _speeds.value, channel).toDouble())
        .put("preferredQuality", PlaybackHabitsPolicy.quality(f, metered))

    /** @return the settings to send when the new channel plays at another speed than the last one. */
    fun onChannel(name: String, f: FeatureFlags): JSONObject? {
        if (name.isBlank() || name == channel) return null
        val before = PlaybackHabitsPolicy.speed(f, _speeds.value, channel)
        channel = name
        val now = PlaybackHabitsPolicy.speed(f, _speeds.value, channel)
        return if (now == before) null else JSONObject().put("speed", now.toDouble())
    }

    /** @return the settings to send when this connection has its own quality. */
    fun onMetered(now: Boolean, f: FeatureFlags): JSONObject? {
        if (now == metered) return null
        val before = PlaybackHabitsPolicy.quality(f, metered)
        metered = now
        val quality = PlaybackHabitsPolicy.quality(f, metered)
        return if (quality == before) null else JSONObject().put("preferredQuality", quality)
    }

    /** A quality picked on mobile data is meant for mobile data only. */
    fun pickedQuality(quality: String, f: FeatureFlags): Boolean {
        if (!metered) return false
        if (quality != PlaybackHabitsPolicy.quality(f, true)) Features.update { it.copy(mobileQuality = quality) }
        return true
    }

    /** @return false when the speed belongs to no channel, so it becomes the general one. */
    fun pickedSpeed(name: String, speed: Float, f: FeatureFlags): Boolean {
        if (!f.speedPerChannel || name.isBlank()) return false
        channel = name
        save(_speeds.value.learned(name, speed, f.playbackSpeed))
        return true
    }

    fun forget() = save(ChannelSpeeds())

    private fun save(next: ChannelSpeeds) {
        if (next == _speeds.value) return
        _speeds.value = next
        prefs?.edit()?.putString(KEY, next.encode())?.apply()
    }
}
