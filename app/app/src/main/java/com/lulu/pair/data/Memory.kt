package com.lulu.pair.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.UUID

@Serializable
data class MemoryPermission(val seat: String, val mode: String, val since: Long)

@Serializable
data class MemoryBook(
    val bound: Boolean,
    val provider: String? = null,
    val scope: String,
    val cards: List<MemoryCard>,
    val smart: Boolean = false,
    val permissions: List<MemoryPermission> = emptyList(),
    val conversation: Boolean = false,
    val companion: Boolean = false,
) {
    fun joint(mode: String) = smart && Seat.entries.all { seat -> permissions.any { it.seat == seat.wire && it.mode == mode } }
    fun consent(mode: String, value: Boolean, since: Long? = null) = buildJsonObject {
        put("t", "memory.change"); put("op", "consent"); put("mode", mode); put("value", value)
        if (mode == "context" || mode == "recent" || mode == "companion") put("scope", scope)
        if (mode == "history" && value) since?.let { put("since", it) }
    }
}

@Serializable
data class MemoryCard(
    val id: String,
    val revision: Int,
    val subject: String,
    val kind: String,
    val title: String,
    val date: String? = null,
    val author: String,
    val createdAt: Long,
    val sourceId: String? = null,
    val saidBy: String? = null,
    val saidAt: Long? = null,
    val automatic: Boolean = false,
    val status: String,
    val confirmations: List<String>,
    val verifiedAt: Long? = null,
    val allowed: List<String>,
    val deadline: Long? = null,
) {
    fun canConfirm(seat: Seat) = status in listOf("pending", "paused", "stale") &&
        (subject == seat.wire || subject == "both") && seat.wire !in confirmations

    fun matches(query: String, person: String, category: String): Boolean {
        if (person.isNotEmpty() && subject != person || category.isNotEmpty() && category != kind) return false
        val content = Normalizer.normalize("$title ${date.orEmpty()}", Normalizer.Form.NFKC)
        return Normalizer.normalize(query.trim(), Normalizer.Form.NFKC).split(Regex("\\s+")).all { content.contains(it, ignoreCase = true) }
    }

    fun action(op: String, book: MemoryBook? = null, allow: Boolean? = null) = buildJsonObject {
        put("t", if (op == "history") "memory.history" else "memory.change")
        put("op", op); put("id", id); put("revision", revision)
        book?.let { put("scope", it.scope) }
        allow?.let { put("value", it) }
    }
}

@Serializable
data class MemoryHistory(val id: String, val revision: Int, val history: List<PastMemory>)

@Serializable
data class PastMemory(
    val subject: String, val title: String, val kind: String, val date: String? = null,
    val verifiedAt: Long, val ended: Long,
)

data class MemoryDraft(
    val prior: MemoryCard? = null,
    val title: String = prior?.title.orEmpty(),
    val sourceId: String? = prior?.sourceId,
    val subject: String = prior?.subject ?: "both",
    val id: String = prior?.id ?: UUID.randomUUID().toString(),
) {
    fun propose(text: String, person: String, category: String, date: String) = buildJsonObject {
        put("t", "memory.change"); put("op", if (prior == null) "create" else "correct")
        put("id", id); put("title", text.trim()); put("subject", person); put("kind", category)
        if (category == "date") put("date", date.trim())
        prior?.let { put("revision", it.revision) }
        sourceId?.let { put("sourceId", it) }
    }
}

// 凭据仅保存在本机免备份目录。换服务器、配对码或角色都不复用原凭据。
internal class MemoryDevice(context: Context, server: String, code: String, seat: Seat) {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    private val key = MessageDigest.getInstance("SHA-256").digest("$server\n$code\n${seat.wire}".toByteArray())
    private val file = context.noBackupFilesDir.resolve("memory-${hex(key)}")

    fun open() = buildJsonObject {
        put("t", "memory.open")
        val secret = if (file.exists()) file.readText() else {
            hex(ByteArray(32).also { SecureRandom().nextBytes(it) }).also { file.writeText(it) }
        }
        put("device", secret)
    }

    fun clear() { file.delete() }
}
