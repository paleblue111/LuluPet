package com.lulu.pair.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 线格式的编解码。和 server/src/protocol.js、functions/vendor/message.js 保持一致：
 * 服务端发来的就是 `{id, from, kind, ts, text?, …}`。
 *
 * 不改用 @Serializable 数据类：消息里有很多可选字段和新字段，JsonObject 手动读更宽松，
 * 也和老客户端「未知字段原样保留」的规则一致。
 */
object Wire {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    /** 客户端 → 服务器：新消息（只带这个类型该有的字段）。 */
    fun outgoing(m: Message): JsonObject = buildJsonObject {
        put("kind", m.kind.wire)
        when (m.kind) {
            MsgKind.TEXT -> put("text", clampText(m.text ?: ""))
            MsgKind.STICKER -> put("stickerId", clampField(m.stickerId))
            MsgKind.REMIND -> put("remind", m.remind ?: "water")
            MsgKind.ACK -> {
                put("ackOf", clampField(m.ackOf))
                put("answer", if (m.answer == "later") "later" else "done")
            }
            else -> Unit
        }
        m.replyTo?.let { put("replyTo", clampText(it)) }
    }

    /** 客户端 → 服务器：整条帧。 */
    fun send(clientId: String, m: Message): String = buildJsonObject {
        put("t", "send")
        put("clientId", clientId)
        put("msg", outgoing(m))
    }.toString()

    /** 读服务器发来的一条 msg（字段缺失按空处理，不抛异常）。 */
    fun message(obj: JsonObject): Message? {
        val from = obj["from"]?.jsonPrimitive?.contentOrNull ?: return null
        val ts = obj["ts"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return null
        val kind = MsgKind.from(obj["kind"]?.jsonPrimitive?.contentOrNull)
        val ai = obj["ai"]?.let { runCatching { it.jsonObject }.getOrNull() }
        return Message(
            id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "",
            from = from,
            kind = kind,
            ts = ts,
            text = obj["text"]?.jsonPrimitive?.contentOrNull?.let(::clampText),
            stickerId = obj["stickerId"]?.jsonPrimitive?.contentOrNull?.let(::clampField),
            remind = obj["remind"]?.jsonPrimitive?.contentOrNull,
            ackOf = obj["ackOf"]?.jsonPrimitive?.contentOrNull,
            answer = obj["answer"]?.jsonPrimitive?.contentOrNull,
            replyTo = obj["replyTo"]?.jsonPrimitive?.contentOrNull,
            aiModel = ai?.get("model")?.jsonPrimitive?.contentOrNull,
            aiBy = ai?.get("by")?.jsonPrimitive?.contentOrNull,
        )
    }

    /** 解析整帧。返回 JsonObject，具体按 t 取。 */
    fun frame(raw: String): JsonObject? = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()

    /** 文字截断到 MAX_TEXT 个 UTF-16 单位，不切开 surrogate 对（和原项目 clipUTF16 同义）。 */
    fun clampText(s: String): String {
        if (s.length <= Limits.MAX_TEXT) return s
        var end = Limits.MAX_TEXT
        if (end > 0 && s[end - 1].isHighSurrogate()) end -= 1
        return s.substring(0, end)
    }

    /** id 类字段：超长直接视为无效（截断会指向另一个东西）。 */
    fun clampField(s: String?): String? =
        if (s != null && s.isNotEmpty() && s.length <= Limits.MAX_FIELD) s else null
}
