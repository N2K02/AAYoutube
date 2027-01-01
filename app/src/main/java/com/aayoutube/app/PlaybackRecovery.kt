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
    private data class Pending(val command:Int,val id:Long)
    @Volatile private var pending:Pending? = null
    private var serial=0L
    val pendingCommand: Int? get() = pending?.command
    val pendingId: Long? get() = pending?.id

    /** Each NEW terminal command gets its own ID. Reconnect replays keep it. */
    @Synchronized fun onCommand(command: Int): Long? {
        when(command){
            Msg.PAUSE,Msg.STOP -> {
                if(serial==Long.MAX_VALUE)return null
                pending=Pending(command,++serial)
            }
            Msg.OPEN,Msg.SEARCH,Msg.PLAY,Msg.NEXT,Msg.PREV,Msg.QUIT -> pending=null
        }
        return pending?.id
    }
    /** An old Pause ACK must not acknowledge a newer Pause in the same epoch. */
    @Synchronized fun acknowledge(command: Int, id: Long) {
        if(pending==Pending(command,id))pending=null
    }
    @Synchronized fun clear() { pending=null }
}

/** Retry scheduling is a small platform state machine, not a native buffer. */
internal class PlaybackResumeBudget {
    private var tries=0L
    private var window=0L
    @Synchronized fun attempt(now:Long):Long {
        if(now-window>60_000L){window=now;tries=0}
        return if(tries>=2)0L else ++tries
    }
    @Synchronized fun reset(){tries=0;window=0}
}
