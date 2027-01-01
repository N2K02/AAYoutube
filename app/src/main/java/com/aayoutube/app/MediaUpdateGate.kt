package com.aayoutube.app

import kotlin.math.abs

/**
 * Coalesces frequent WebView position reports before publishing them to MediaCompat.
 *
 * Android Auto can discard metadata changes when the session is updated too often.
 * Position still advances on the receiver using the published playback speed.
 * This class has no Android dependencies so the timing policy is unit-testable.
 */
internal class MediaUpdateGate {
    private data class Metadata(
        val id: String,
        val title: String,
        val artist: String,
        val artwork: String,
        val durationMs: Long,
    )

    private data class Playback(
        val state: Int,
        val actions: Long,
        val positionMs: Long,
        val speed: Float,
        val atMs: Long,
    )

    companion object {
        /**
         * Android and Android Auto move the position on by themselves. A repeat only guards
         * against a lost update; every real change or drift still goes out at once.
         */
        private const val REFRESH_MS = 60_000L

        internal fun clockChangedKotlin(positionMs: Long, previousPosition: Long, atMs: Long,
                                        previousAt: Long, speed: Float): Boolean {
            val expected = previousPosition + ((atMs - previousAt).coerceAtLeast(0L) * speed).toLong()
            return (speed == 0f && positionMs != previousPosition) ||
                abs(positionMs - expected) > 1_500L || (speed > 0f && atMs - previousAt >= REFRESH_MS)
        }
    }

    private var metadata: Metadata? = null
    private var playback: Playback? = null

    fun invalidateMetadata() { metadata = null }

    fun metadataChanged(id: String, title: String, artist: String, artwork: String, durationMs: Long): Boolean {
        val next = Metadata(id, title, artist, artwork, durationMs)
        if (metadata == next) return false
        metadata = next
        return true
    }

    fun playbackChanged(state: Int, actions: Long, positionMs: Long, speed: Float, atMs: Long): Boolean {
        val previous = playback
        val changed = previous == null ||
            previous.state != state ||
            previous.actions != actions ||
            previous.speed != speed ||
            (NativeMediaPolicy.clock(1, positionMs, previous.positionMs, atMs, previous.atMs, speed)
                ?.let { it == 1L }
                ?: clockChangedKotlin(positionMs, previous.positionMs, atMs, previous.atMs, speed))

        if (changed) playback = Playback(state, actions, positionMs, speed, atMs)
        return changed
    }
}
