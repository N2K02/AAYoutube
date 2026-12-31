package com.aayoutube.app

/** Pure, bounded fallback when YouTube reports no transport capability for
 * an otherwise valid playlist or Mix. Never crosses the visible queue bounds. */
internal object MusicQueueNavigation {
    fun next(current: String, queue: List<QItem>): String? {
        val index = queue.indexOfFirst { it.id == current }
        return when {
            index >= 0 -> queue.getOrNull(index + 1)?.id
            current.isNotBlank() -> queue.firstOrNull()?.id?.takeIf { it != current }
            else -> null
        }
    }
    fun previous(current: String, queue: List<QItem>): String? {
        val index = queue.indexOfFirst { it.id == current }
        return queue.getOrNull(index - 1)?.id
    }
    /** Prefer the native queue for hardware/Android Auto transport controls.
     * A JavaScript MediaSession handler can acknowledge a skip without advancing
     * the YouTube page. Only trust a queue that contains the current video. */
    fun transportNext(current: String, queue: List<QItem>): String? =
        if (queue.any { it.id == current }) next(current, queue) else null

    fun transportPrevious(current: String, queue: List<QItem>): String? =
        if (queue.any { it.id == current }) previous(current, queue) else null

    /** Nothing comes before it: Previous starts it again, as in every other player, instead of doing nothing. */
    fun isFirst(current: String, queue: List<QItem>): Boolean =
        current.isNotBlank() && queue.firstOrNull()?.id == current

    fun at(position: Long, queue: List<QItem>): String? =
        if (position >= 0 && position < queue.size) queue[position.toInt()].id else null
}
