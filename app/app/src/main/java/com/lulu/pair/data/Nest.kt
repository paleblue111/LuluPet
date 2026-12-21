package com.lulu.pair.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
data class Nest(val items: List<NestItem>, val usage: NestUsage)

@Serializable
data class NestUsage(val calls: Int, val inputTokens: Long, val outputTokens: Long, val unmetered: Int, val failures: Int, val localCalls: Int = 0)

@Serializable
data class NestItem(
    val id: String,
    val title: String,
    val kind: String,
    val author: String,
    val revision: Int,
    val done: Boolean,
    val joined: Boolean,
    val fired: Boolean,
    val seen: Int,
    val remindAt: Long? = null,
    val sourceId: String? = null,
) {
    fun needsNotice(seat: Seat): Boolean {
        val bit = if (seat == Seat.LULU) 1 else 2
        return fired && !done && (author == seat.wire || joined) && (seen and bit) == 0
    }

    fun action(op: String, value: Boolean? = null) = buildJsonObject {
        put("t", "nest.change"); put("op", op); put("id", id); put("revision", revision)
        value?.let { put("value", it) }
    }
}

data class NestDraft(
    val kind: String,
    val source: Message? = null,
    val item: NestItem? = null,
    val remind: Boolean = false,
    val id: String = item?.id ?: UUID.randomUUID().toString(),
) {
    fun save(title: String, at: Long?) = buildJsonObject {
        put("t", "nest.change"); put("op", if (item == null) "create" else "edit")
        put("id", id); put("kind", kind); put("title", title.trim())
        item?.let { put("revision", it.revision) }
        source?.let { put("sourceId", it.id) }
        at?.let { put("remindAt", it) }
    }
}

@Serializable
data class TextResults(val query: String? = null, val anchor: String? = null, val rows: List<Original>)

@Serializable
data class Original(val id: String, val from: String, val text: String, val ts: Long)
