package com.arcane.features

import androidx.compose.runtime.mutableStateOf
import com.arcane.core.store.nowMs
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * Play queue — "Play next" / "Play last" without Premium, with reorder,
 * removal, shuffle, loop and clear. The queue lives ABOVE the player: the
 * watch page enqueues episodes, the player's queue sheet edits the order and
 * the episode-ended handler advances automatically.
 */
object PlayQueue {

    @Serializable
    data class QueueItem(
        val id: String,          // "$mediaId:$episode"
        val mediaId: Int,
        val episode: Int,
        val title: String,
        val epLabel: String,
        val cover: String = "",
        val addedAt: Long = 0,
    )

    /** Ordered queue of what comes AFTER the currently playing item. */
    val items = mutableStateOf<List<QueueItem>>(emptyList())

    /** What is playing right now (kept so "next" can show context). */
    val current = mutableStateOf<QueueItem?>(null)

    /** off | one | all — one = repeat current, all = wrap around the queue. */
    val loopMode = mutableStateOf("off")

    val shuffled = mutableStateOf(false)

    private var shuffledOrder: List<QueueItem> = emptyList()

    fun isInQueue(mediaId: Int, episode: Int): Boolean =
        items.value.any { it.mediaId == mediaId && it.episode == episode }

    fun playNext(mediaId: Int, episode: Int, title: String, epLabel: String, cover: String) {
        val item = QueueItem(
            id = "$mediaId:$episode", mediaId = mediaId, episode = episode,
            title = title, epLabel = epLabel, cover = cover, addedAt = nowMs(),
        )
        // already queued? move it to the front instead of duplicating
        items.value = (listOf(item) + items.value.filter { it.id != item.id })
    }

    fun playLast(mediaId: Int, episode: Int, title: String, epLabel: String, cover: String) {
        val item = QueueItem(
            id = "$mediaId:$episode", mediaId = mediaId, episode = episode,
            title = title, epLabel = epLabel, cover = cover, addedAt = nowMs(),
        )
        if (items.value.none { it.id == item.id }) items.value = items.value + item
    }

    fun remove(id: String) {
        items.value = items.value.filter { it.id != id }
        reshuffleIfNeeded()
    }

    fun move(id: String, toIndex: Int) {
        val list = items.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val item = list.removeAt(from)
        val target = toIndex.coerceIn(0, list.size)
        list.add(target, item)
        items.value = list
        reshuffleIfNeeded()
    }

    fun clear() {
        items.value = emptyList()
        shuffledOrder = emptyList()
        shuffled.value = false
    }

    fun setLoop(mode: String) {
        loopMode.value = mode
    }

    fun toggleShuffle() {
        shuffled.value = !shuffled.value
        reshuffleIfNeeded()
    }

    private fun reshuffleIfNeeded() {
        if (shuffled.value) {
            shuffledOrder = items.value.shuffled()
        } else {
            shuffledOrder = emptyList()
        }
    }

    /** The effective play order (shuffled view without mutating the stored queue). */
    fun effectiveOrder(): List<QueueItem> =
        if (shuffled.value && shuffledOrder.size == items.value.size) shuffledOrder else items.value

    /**
     * Advance after an episode ends. Returns the next item and consumes it
     * (loop "one" re-plays the current, loop "all" wraps the queue).
     * Shuffle order is FILTERED (never rebuilt) on consumption so the
     * remaining shuffled sequence stays stable — rebuilding would reshuffle
     * everything after each advance.
     */
    fun advance(): QueueItem? {
        when (loopMode.value) {
            "one" -> return current.value
            "all" -> {
                val order = effectiveOrder()
                if (order.isNotEmpty()) {
                    val next = order.first()
                    items.value = items.value.filter { it.id != next.id } + next
                    if (shuffled.value) shuffledOrder = shuffledOrder.filter { it.id != next.id } + next
                    current.value = next
                    return next
                }
                return current.value
            }
        }
        val order = effectiveOrder()
        val next = order.firstOrNull() ?: return null
        items.value = items.value.filter { it.id != next.id }
        if (shuffled.value) shuffledOrder = shuffledOrder.filter { it.id != next.id }
        current.value = next
        return next
    }

    /** The item the user tapped — pop exactly that item and mark it current. */
    fun playById(id: String): QueueItem? {
        val hit = items.value.firstOrNull { it.id == id } ?: return null
        items.value = items.value.filter { it.id != id }
        if (shuffled.value) shuffledOrder = shuffledOrder.filter { it.id != id }
        current.value = hit
        return hit
    }

    /** Peek without consuming. */
    fun peekNext(): QueueItem? = effectiveOrder().firstOrNull()
}
