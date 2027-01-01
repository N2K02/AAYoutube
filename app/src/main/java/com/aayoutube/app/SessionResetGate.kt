package com.aayoutube.app

/** Main-thread transitions; volatile phase lets background bridge readers fail closed. */
internal class SessionResetGate {
    private enum class Phase { IDLE, COOKIES, HOME }
    @Volatile private var phase = Phase.IDLE
    private var serial = 0L
    val clearing get() = phase != Phase.IDLE
    val cookiePending get() = phase == Phase.COOKIES
    val homePending get() = phase == Phase.HOME

    // Android callbacks retain ownership of phase publication and request serials.
    private fun transition(event: Int, matchingSerial: Boolean = false): Phase? {
        val result = NativeMediaPolicy.call(10, NativeMediaPolicy.flags(matchingSerial),
            phase.ordinal.toLong(), event.toLong())
        return if (result != null) Phase.entries.getOrNull(result.toInt())
        else when (event) {
            0 -> if (phase == Phase.IDLE) Phase.COOKIES else null
            1 -> if (phase == Phase.COOKIES && matchingSerial) Phase.HOME else null
            2 -> if (phase == Phase.HOME) Phase.IDLE else null
            3 -> if (phase != Phase.COOKIES) Phase.IDLE else null
            else -> null
        }
    }

    fun begin(): Long? {
        phase = transition(0) ?: return null
        return ++serial
    }

    fun cookiesFinished(request: Long): Boolean {
        phase = transition(1, request == serial) ?: return false
        return true
    }

    fun finish(): Boolean {
        phase = transition(2) ?: return false
        return true
    }

    fun cancelIfSafe(): Boolean {
        val next = transition(3) ?: return false
        ++serial
        phase = next
        return true
    }
}
