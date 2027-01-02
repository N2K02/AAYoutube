package com.aayoutube.app

/**
 * Low-frequency optional-work-only signal; two independent samples enter or recover,
 * a dead band holds the current state. Unknown, duplicate, and stale samples cannot
 * establish pressure. This object is main-thread confined and never schedules work.
 */
internal class OptionalPressureSignal(
    private val enter: Int, private val exit: Int, private val maxGapMs: Long,
) {
    private var last: Long? = null
    private var pressure = false
    private var high = 0
    private var calm = 0

    fun update(value: Int, now: Long, urgent: Boolean = false) {
        if (now < 0L) return
        val old = last
        if (old != null && (now < old || now - old > maxGapMs)) reset()
        if (last == now && !urgent) return
        if (urgent) {
            last = now; pressure = true; high = 0; calm = 0
            return
        }
        if (value < 0) { high = 0; calm = 0; return }
        last = now
        if (!pressure) {
            high = if (value >= enter) (high + 1).coerceAtMost(2) else 0
            if (high == 2) { pressure = true; calm = 0 }
        } else {
            calm = if (value <= exit) (calm + 1).coerceAtMost(2) else 0
            if (calm == 2) { pressure = false; high = 0 }
        }
    }

    fun active(now: Long): Boolean = pressure && last?.let { now >= it && now - it <= maxGapMs } == true
    fun reset() { last = null; pressure = false; high = 0; calm = 0 }
}

/** Earlier RAM warning is an optional-work hint, not Android's low/critical classification. */
internal object OptionalMemoryPressure {
    fun usedPermille(available: Long, total: Long): Int {
        if (total <= 0L || available < 0L || available > total) return -1
        return (1000.0 - available.toDouble() * 1000.0 / total).toInt().coerceIn(0, 1000)
    }
}
