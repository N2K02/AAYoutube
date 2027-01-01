package com.aayoutube.app
internal object DecoderLabEvidence {
    fun classify(elapsedMs: Long, advanceMs: Long, frames: Long, rate: Double, sameStream: Boolean): String {
        if (!sameStream || elapsedMs !in 5_000L..120_000L || advanceMs < 0 ||
            frames !in 0L..600_000L || !rate.isFinite() || rate !in 0.25..4.0) return "unknown"
        val progress = (advanceMs * 1000.0 / (elapsedMs * rate)).coerceIn(0.0, 600_000.0).toLong()
        if (progress < 500) return "clock-stalled"
        return if (frames == 0L && NativeMediaPolicy.qualityTransition(32, 0, progress, frames) == 1)
            "zero-video-frames" else "video-frames-observed"
    }
}
