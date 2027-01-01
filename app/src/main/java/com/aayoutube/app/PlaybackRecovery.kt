package com.aayoutube.app

/**
 * Restores confirmed playback intent without reloading a surviving player.
 * Explicit PAUSE / STOP / OPEN / SEARCH / Quit cancels this state.
 */
internal class PlaybackRecovery {
    private var intended: Snap? = null
    val active: Boolean get() = intended != null

    fun onLinkLost(snapshot: Snap): Boolean {
        if (NativeMediaPolicy.capture(snapshot)) intended = snapshot
        return active
    }

    fun onRendererGone(snapshot: Snap): Boolean = onLinkLost(snapshot)

    /** Resume the same paused WebView only if the user had actually been playing. */
    fun onExistingPlayer(current: Snap): Boolean {
        val previous = intended ?: return false
        // Loading/buffering retains intent; a different video or explicit
        // user Pause clears it, exactly as in the previous managed policy.
        return when (NativeMediaPolicy.existing(current, previous.id)) {
            0 -> false
            2 -> { intended = null; true }
            else -> { intended = null; false }
        }
    }

    fun onMissingPlayer(): Snap? = intended.also { intended = null }
    fun cancel() { intended = null }
}


// A Pause/Stop from Android Auto or the notification must survive Messenger
// loss. Retain the last explicit terminal command until the WebView actually
// confirms it was paused. A later Play/selection supersedes that command.
internal class TerminalTransportIntent {
    private val state = NativeAppState()
    val pendingCommand: Int? get() = state.get(0).toInt().takeIf { it != 0 }
    val pendingId: Long? get() = state.get(1).takeIf { it != 0L }

    /** Each NEW terminal command gets its own ID. Reconnect replays keep it. */
    fun onCommand(command: Int): Long? = state.dispatch(10, command.toLong()).takeIf { it != 0L }

    /** An old Pause ACK must not acknowledge a newer Pause in the same epoch. */
    fun acknowledge(command: Int, id: Long) { state.dispatch(11, command.toLong(), id) }
    fun clear() { state.dispatch(12) }
}
