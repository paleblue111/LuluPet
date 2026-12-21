package com.lulu.pair.data

/**
 * 数据模型。字段和服务端 server/src/protocol.js 一一对应；
 * 校验上限沿用原项目 LuluCore（文字 500 UTF-16 单位、id 类字段 64）。
 */

object Limits {
    const val MAX_TEXT = 500
    const val MAX_FIELD = 64
    const val PAGE = 50
}

enum class Seat(val wire: String, val label: String) {
    LULU("lulu", "噜噜"),
    LUMEI("lumei", "噜妹");

    val other: Seat get() = if (this == LULU) LUMEI else LULU

    companion object {
        fun from(wire: String?): Seat? = entries.firstOrNull { it.wire == wire }
    }
}

enum class MsgKind(val wire: String) {
    TEXT("text"),
    STICKER("sticker"),
    HEART("heart"),
    REMIND("remind"),
    ACK("ack"),
    LOCATION_REQUEST("location_request"),
    LOCATION("location"),
    AI("ai");

    companion object {
        fun from(wire: String?): MsgKind = entries.firstOrNull { it.wire == wire } ?: TEXT
    }
}

data class LocationPoint(
    val lat: Double, val lon: Double, val accuracy: Float, val measuredAt: Long,
    val weather: Boolean = false,
)

enum class RemindKind(val wire: String) {
    WATER("water"),
    STAND("stand")
}

/** 一条消息。`id` 由服务端给（本地待发消息为空）。 */
data class Message(
    val id: String = "",
    val from: String,          // "lulu" / "lumei" / "ai"
    val kind: MsgKind,
    val ts: Long,
    val text: String? = null,
    val stickerId: String? = null,
    val remind: String? = null,
    val ackOf: String? = null,
    val answer: String? = null,    // "done" / "later"
    val replyTo: String? = null,
    val sourceId: String? = null,
    val memoryId: String? = null,
    val sources: List<String> = emptyList(),
    val memoryCount: Int = 0,
    val location: LocationPoint? = null,
    val aiModel: String? = null,
    val aiBy: String? = null,      // 谁问的小橘
    val pending: Boolean = false,  // 还没收到服务器 ack
) {
    val isMine: Boolean get() = from != "ai"
}

/** 表情目录：和原项目 web/assets/manifest.json 同源，正式版由 App 内置资源提供。 */
data class Sticker(
    val id: String,
    val label: String,
    val group: String,
    val pinyin: String,
    val initials: String,
    val keywords: List<String> = emptyList(),
)

/** 设置里能改的东西（只存本机 + 能同步的那部分由服务器保存）。 */
data class Prefs(
    val serverUrl: String = "",
    val pairCode: String = "",
    val seat: Seat = Seat.LULU,
    val aiEnabled: Boolean = true,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val readReceipt: Boolean = true,
    val quietHours: String = "23:00 – 08:00",
    val quickBar: List<String> = emptyList(),
)

/** 连接状态，给顶部状态条用。 */
sealed interface ConnState {
    data object Idle : ConnState
    data object Connecting : ConnState
    data object Online : ConnState
    data class Retrying(val seconds: Int) : ConnState
    data class Failed(val reason: String) : ConnState
}

/** 对方状态。 */
data class PartnerState(
    val online: Boolean = false,
    val typing: Boolean = false,
    val offsetMinutes: Int? = null,
)
