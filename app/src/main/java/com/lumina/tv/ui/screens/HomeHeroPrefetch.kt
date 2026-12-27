package com.lumina.tv.ui.screens

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Confined to the STARTED screen's main scope. A change of selection replaces queued work,
 * never an in-flight decode. The next free slot always goes to the newest window's first miss.
 */
internal class HomeHeroPrefetch<Key : Any, Frame : Any>(
    private val scope: CoroutineScope,
    private val lowMemory: Boolean,
    private val load: suspend (Key) -> Frame?,
    private val publish: (Frame) -> Unit,
) {
    private val limit = if (lowMemory) 1 else 3
    private val ready = mutableMapOf<Key, Frame>()
    private val running = mutableSetOf<Key>()
    private val queued = ArrayDeque<Key>()
    private var wanted = emptyList<Key>()
    private var displayed: Key? = null

    /** Build image keys only for the selected item and its immediate successors. */
    fun <Item> window(items: List<Item>, index: Int, key: (Item) -> Key): List<Key> {
        val start = homeHeroSelectedIndex(index, items.size)
        return List(minOf(limit, items.size)) { offset -> key(items[(start + offset) % items.size]) }
    }

    fun select(window: List<Key>) {
        wanted = window
        // Keep at most three window frames plus the last displayed one for a quick step back.
        ready.keys.removeAll { it !in wanted && (lowMemory || it != displayed) }
        window.firstOrNull()?.let { key -> ready[key]?.let { show(key, it) } }
        queued.clear()
        window.filterTo(queued) { it !in ready && it !in running }
        startQueued()
    }

    private fun startQueued() {
        while (running.size < limit && queued.isNotEmpty()) {
            val key = queued.removeFirst()
            if (!running.add(key)) continue
            scope.launch {
                try {
                    val frame = load(key)
                    ensureActive()
                    if (frame != null && key in wanted) {
                        ready[key] = frame
                        if (key == wanted.firstOrNull()) show(key, frame)
                    }
                } finally {
                    // A cancelled request must not permanently occupy a slot in a live screen.
                    running.remove(key)
                    if (scope.isActive) startQueued()
                }
            }
        }
    }

    private fun show(key: Key, frame: Frame) {
        displayed = key
        publish(frame)
    }
}
