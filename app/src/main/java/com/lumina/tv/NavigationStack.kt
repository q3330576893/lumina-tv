package com.lumina.tv

internal class NavigationStack<T>(root: T, private val entries: MutableList<Entry<T>> = mutableListOf()) {
    // IDs are local to the account generation's holder and never reused within it.
    data class Entry<T>(val id: Long, val destination: T)

    private var nextId = 0L
    private fun entry(destination: T) = Entry(nextId++, destination)

    init {
        entries.add(entry(root))
    }

    val current: Entry<T> get() = entries.last()
    fun contains(entry: Entry<T>): Boolean = entries.any { it.id == entry.id }

    fun push(destination: T) {
        entries.add(entry(destination))
    }

    fun replaceRoot(destination: T): List<Long> {
        val removed = entries.map { it.id }
        entries.clear()
        push(destination)
        return removed
    }

    fun replaceCurrent(destination: T): Long =
        current.id.also { entries[entries.lastIndex] = entry(destination) }

    fun pop(fallback: T): Long = if (entries.size == 1) replaceCurrent(fallback)
        else entries.removeAt(entries.lastIndex).id
}
