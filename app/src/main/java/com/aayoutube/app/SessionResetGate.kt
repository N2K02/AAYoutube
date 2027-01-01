package com.aayoutube.app

/** Rust owns the phase and request serial. Synchronized adapter reads let
 * background bridge callbacks observe completed transitions atomically. */
internal class SessionResetGate {
    private val state = NativeAppState()
    val clearing get() = state.get(0) != 0L
    val cookiePending get() = state.get(0) == 1L
    val homePending get() = state.get(0) == 2L

    fun begin(): Long? = state.dispatch(20).takeIf { it != 0L }
    fun cookiesFinished(request: Long): Boolean = state.dispatch(21, request) == 1L
    fun finish(): Boolean = state.dispatch(22) == 1L
    fun cancelIfSafe(): Boolean = state.dispatch(23) == 1L
}
