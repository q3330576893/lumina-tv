package com.lumina.tv.ui.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Confined to the STARTED screen's main scope. Keep nearby and reusable in-flight work.
 * A disjoint jump can reclaim one busy slot for the focused image.
 */
internal class HomeHeroPrefetch<Key : Any, Frame : Any>(
    private val scope: CoroutineScope,
    private val lowMemory: Boolean,
    private val load: suspend (Key) -> Frame?,
    private val distance: (Key, Key) -> Int = { _, _ -> 0 },
    private val memory: HeroPrefetchMemory<Frame>? = null,
    private val unavailable: (Key) -> Unit = {},
    private val publish: (Frame) -> Unit,
) {
    private val limit = if (lowMemory) 1 else 3
    private val ready = mutableMapOf<Key, Frame>()
    private class Request {
        lateinit var job: Job
        var retiring = false
    }
    private val running = linkedMapOf<Key, Request>()
    private val queued = ArrayDeque<Key>()
    private var wanted = emptyList<Key>()
    private var displayed: Key? = null

    /** Build image keys only for the selected item and its immediate successors. */
    fun <Item> window(items: List<Item>, index: Int, key: (Item) -> Key): List<Key> {
        val start = homeHeroSelectedIndex(index, items.size)
        return List(minOf(limit, items.size)) { offset -> key(items[(start + offset) % items.size]) }
    }

    fun select(window: List<Key>) {
        val disjoint = wanted.isNotEmpty() && window.none { it in wanted }
        wanted = window
        // Keep at most three window frames plus the last displayed one for a quick step back.
        ready.keys.removeAll { it !in wanted && (memory != null || lowMemory || it != displayed) }
        window.firstOrNull()?.let { key -> ready[key]?.let { show(key, it) } }
        queued.clear()
        window.filterTo(queued) { it !in ready && it !in running }
        val current = window.firstOrNull()
        if (!lowMemory && disjoint && current != null && queued.firstOrNull() == current &&
            running.size == limit && running.keys.none { it in wanted } && running.values.none { it.retiring }
        ) {
            val victim = running.entries.maxByOrNull { distance(it.key, current) }?.value
            // Keep this slot occupied until its loader actually exits.
            victim?.let { it.retiring = true; it.job.cancel() }
        }
        startQueued()
    }

    private fun startQueued() {
        while (scope.isActive && running.size < limit && queued.isNotEmpty()) {
            val key = queued.first()
            if (memory != null && key != wanted.firstOrNull() && !memory.canPrefetch(ready.values, running.size)) return
            queued.removeFirst()
            if (key in running) continue
            val request = Request()
            running[key] = request
            request.job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val frame = load(key)
                    ensureActive()
                    if (frame == null && key == wanted.firstOrNull()) unavailable(key)
                    if (frame != null && key in wanted) {
                        if (key == wanted.firstOrNull()) show(key, frame)
                        if (memory == null || memory.canRetain(ready.values, frame)) ready[key] = frame
                    }
                } finally {
                    // A cancelled request must not permanently occupy a slot in a live screen.
                    running.remove(key)
                    if (scope.isActive) startQueued()
                }
            }
            request.job.start()
        }
    }

    fun memoryChanged() = startQueued()

    private fun show(key: Key, frame: Frame) {
        displayed = key
        publish(frame)
    }
}
