package com.lulu.pair.data

/**
 * 搜表情：名字 / 全拼 / 首字母 / 分组 / 关键词。
 * 移植自 LuluCore/StickerSearch.swift 的层级规则（web 的 searchStickers 是同一套）：
 *
 *   0 名字完全相同 · 1 名字前缀 · 2 名字包含 · 3 首字母前缀 · 4 全拼前缀 ·
 *   5 首字母 / 全拼出现在后面（「kuaile」→ 圣诞快乐）· 6 分组名或关键词
 *
 * 纯函数，方便单测和以后换实现。
 */
object StickerSearch {

    /** 只留字母和数字，NFKC + 小写：「 Bao～抱！」→「bao抱」。 */
    fun normalize(s: String): String {
        val folded = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFKC)
        val out = StringBuilder(folded.length)
        for (ch in folded) {
            if (ch.isLetterOrDigit()) out.append(ch)
        }
        return out.toString()
    }

    private fun tier(q: String, s: Sticker, groupTitle: String): Int? {
        val label = normalize(s.label)
        val pinyin = s.pinyin.replace(" ", "")
        val initials = s.initials
        return when {
            label == q -> 0
            label.startsWith(q) -> 1
            label.contains(q) -> 2
            initials.startsWith(q) -> 3
            pinyin.startsWith(q) -> 4
            pinyin.contains(q) || initials.contains(q) -> 5
            normalize(groupTitle).contains(q) || s.keywords.any { normalize(it).contains(q) } -> 6
            else -> null
        }
    }

    /**
     * 返回匹配的表情，最好的在前；同样好按原来的顺序。
     * `query` 空 → null（调用方显示常规的分组列表）。
     */
    fun search(
        query: String,
        stickers: List<Sticker>,
        groupTitles: Map<String, String>,
        limit: Int = 40,
    ): List<Sticker>? {
        val q = normalize(query)
        if (q.isEmpty()) return null
        return stickers
            .mapNotNull { s -> tier(q, s, groupTitles[s.group] ?: "其他")?.let { it to s } }
            .sortedBy { it.first }
            .take(limit)
            .map { it.second }
    }
}
