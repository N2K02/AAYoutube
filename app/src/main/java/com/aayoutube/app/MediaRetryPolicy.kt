package com.aayoutube.app

/** Capped reconnect delay shared by media service and active phone/car clients. */
internal object MediaRetryPolicy {
    fun delayMs(attempt: Int): Long =
        NativeMediaPolicy.call(0, 0, attempt.toLong()) ?: delayKotlin(attempt)

    fun shouldRetry(attempt: Int, hasActiveWork: Boolean): Boolean =
        NativeMediaPolicy.call(1, NativeMediaPolicy.flags(hasActiveWork), attempt.toLong())
            ?.let { it == 1L } ?: retryKotlin(attempt, hasActiveWork)

    internal fun delayKotlin(attempt: Int): Long = 1_000L shl attempt.coerceIn(0, 5)
    internal fun retryKotlin(attempt: Int, hasActiveWork: Boolean): Boolean =
        attempt < 4 || hasActiveWork
}
