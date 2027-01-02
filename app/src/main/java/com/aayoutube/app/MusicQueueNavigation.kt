package com.aayoutube.app

/** Pure, bounded fallback when YouTube reports no transport capability for
 * an otherwise valid playlist or Mix. Never crosses the visible queue bounds. */
internal object MusicQueueNavigation {
    private fun select(current: String, queue: List<QItem>, forward: Boolean, transport: Boolean): String? {
        val index = queue.indexOfFirst { it.id == current }
        val native = NativeMediaPolicy.call(9, NativeMediaPolicy.flags(forward, transport, current.isNotBlank()),
            index.toLong(), queue.size.toLong())
        val candidate = native?.toInt() ?: indexKotlin(index, queue.size, forward, transport, current.isNotBlank())
        return queue.getOrNull(candidate)?.id
    }

    internal fun indexKotlin(index: Int, size: Int, forward: Boolean, transport: Boolean, nonBlank: Boolean): Int {
        val candidate = if (index >= 0) {
            if (forward) index + 1 else index - 1
        } else if (forward && !transport && nonBlank) 0 else -1
        return if (candidate in 0 until size) candidate else -1
    }

    fun next(current: String, queue: List<QItem>): String? = select(current, queue, true, false)
    fun previous(current: String, queue: List<QItem>): String? = select(current, queue, false, false)

    /** Hardware transport never jumps to an unrelated queue. */
    fun transportNext(current: String, queue: List<QItem>): String? = select(current, queue, true, true)
    fun transportPrevious(current: String, queue: List<QItem>): String? = select(current, queue, false, true)

    fun isFirst(current: String, queue: List<QItem>): Boolean =
        current.isNotBlank() && queue.firstOrNull()?.id == current

    fun at(position: Long, queue: List<QItem>): String? =
        if (position >= 0 && position < queue.size) queue[position.toInt()].id else null
}
