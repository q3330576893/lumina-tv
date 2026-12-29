package com.lumina.tv.ui.screens

import com.lumina.tv.data.MediaItem
import com.github.promeg.pinyinhelper.Pinyin

internal fun rankSearchItems(
    items: List<MediaItem>,
    query: String,
    pinyinRank: (name: String, needle: String) -> Int,
): List<MediaItem> {
    val needle = query.filterNot(Char::isWhitespace)
    val ranked = items.mapNotNull { item ->
        val name = item.name.trim()
        val rank = when {
            name.equals(query, true) -> 0
            name.startsWith(query, true) -> 1
            name.contains(query, true) -> 2
            else -> pinyinRank(name, needle).coerceIn(0, 3)
        }
        item.takeIf { rank < 3 }?.let { it to rank }
    }
    return ranked.sortedWith(
        compareBy<Pair<MediaItem, Int>> { it.second }
            .thenByDescending { it.first.rating ?: it.first.communityRating ?: 0.0 }
            .thenByDescending { it.first.year ?: 0 },
    ).map { it.first }
}


/** One locale per screen index. The bound covers the entire paginated result limit. */
internal class SearchPinyinIndex(
    private val capacity: Int = 384,
    private val convert: (String) -> String = { Pinyin.toPinyin(it, " ") },
) {
    init { require(capacity > 0) }

    private data class NameForms(val full: String, val initials: String) {
        fun rank(needle: String): Int = when {
            full.equals(needle, true) || initials.equals(needle, true) -> 0
            full.startsWith(needle, true) || initials.startsWith(needle, true) -> 1
            full.contains(needle, true) || initials.contains(needle, true) -> 2
            else -> 3
        }
    }

    private val cache = LinkedHashMap<String, NameForms?>(16, 0.75f, true)

    @Synchronized
    fun rank(name: String, needle: String): Int {
        if (name !in cache) {
            cache[name] = runCatching {
                val segmented = convert(name)
                NameForms(
                    full = segmented.filterNot(Char::isWhitespace),
                    initials = segmented.split(' ').mapNotNull { it.firstOrNull() }.joinToString(""),
                )
            }.getOrNull()
            if (cache.size > capacity) cache.remove(cache.keys.first())
        }
        return cache[name]?.rank(needle) ?: 3
    }
}
