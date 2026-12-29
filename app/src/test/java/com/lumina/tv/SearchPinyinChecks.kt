package com.lumina.tv

import com.github.promeg.pinyinhelper.Pinyin
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.screens.SearchPinyinIndex
import com.lumina.tv.ui.screens.rankSearchItems

internal object SearchPinyinChecks {
    fun run() {
        val names = listOf("\u91cd\u5e86\u68ee\u6797", "\u957f\u5b89 12 \u65f6\u8fb0", "A\u00b7\u5367\u864e\u85cf\u9f99", "\u97f3\u4e50\u2014ABC", "\u7247\u540d\t\u7eed\u96c6", "V2\uff1a\u6d4b\u8bd5", "\u7eaf\u82f1\u6587 English", "\ud83d\ude00\u91cd\u6765")
        val items = List(300) { i -> MediaItem(id = "$i", name = names[i % names.size] + " $i", year = 2000 + i % 23) }
        var conversions = 0
        val index = SearchPinyinIndex { conversions++; Pinyin.toPinyin(it, " ") }
        fun baseline(name: String, needle: String): Int {
            val full = Pinyin.toPinyin(name, "").filterNot(Char::isWhitespace)
            val initials = Pinyin.toPinyin(name, " ").split(' ').mapNotNull { it.firstOrNull() }.joinToString("")
            return when {
                full.equals(needle, true) || initials.equals(needle, true) -> 0
                full.startsWith(needle, true) || initials.startsWith(needle, true) -> 1
                full.contains(needle, true) || initials.contains(needle, true) -> 2
                else -> 3
            }
        }
        val first = rankSearchItems(items.take(40), "whcl", index::rank)
        check(first == rankSearchItems(items.take(40), "whcl", ::baseline) && conversions == 40)
        val queries = listOf("whcl", "zhong qing", "\u91cd\u5e86", "A\u00b7", "ABC", "ce shi", "p m", "ying wen", "\ud83d\ude00", "changan")
        queries.forEach { query ->
            check(rankSearchItems(items, query, index::rank) == rankSearchItems(items, query, ::baseline))
        }
        check(conversions == 300)
        rankSearchItems(items.take(40), "xyz", index::rank)
        check(conversions == 300)
        val bounded = SearchPinyinIndex(2) { conversions++; Pinyin.toPinyin(it, " ") }
        listOf("\u4e00", "\u4e8c", "\u4e00", "\u4e09", "\u4e8c").forEach { bounded.rank(it, "x") }
        check(conversions == 304) { "Expected LRU eviction, conversions=$conversions" }
    }
}
