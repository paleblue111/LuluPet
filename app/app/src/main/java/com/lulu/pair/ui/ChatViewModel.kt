package com.lulu.pair.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lulu.pair.data.ConnState
import com.lulu.pair.data.LocationPoint
import com.lulu.pair.data.Message
import com.lulu.pair.data.MsgKind
import com.lulu.pair.data.MemoryBook
import com.lulu.pair.data.MemoryCard
import com.lulu.pair.data.MemoryDevice
import com.lulu.pair.data.MemoryHistory
import com.lulu.pair.data.Nest
import com.lulu.pair.data.TextResults
import com.lulu.pair.data.PartnerState
import com.lulu.pair.data.Seat
import com.lulu.pair.data.Store
import com.lulu.pair.data.Wire
import com.lulu.pair.data.WeatherUpdate
import com.lulu.pair.location.AutoShare
import com.lulu.pair.net.PairSocket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

// 普通提及（如「我问过小橘了」）不触发，直接呼唤不要求名字后留空格。
private val xiaojuCall = Regex(
    """[@＠](?:小橘|ai(?![a-z0-9_.]))|(?:^|[\s　，,。!！?？：:；;])(?:嘿|嗨|喂|哈喽|你好|在吗|早安|晚安|hi|hello)?小橘(?!子)""",
    RegexOption.IGNORE_CASE,
)

/** 一屏界面需要的全部状态。 */
data class ChatUiState(
    val paired: Boolean = false,
    val seat: Seat = Seat.LULU,
    val messages: List<Message> = emptyList(),
    val conn: ConnState = ConnState.Idle,
    val partner: PartnerState = PartnerState(),
    val weather: WeatherUpdate? = null,
    val aiEnabled: Boolean = true,
    val memory: MemoryBook? = null,
    val history: MemoryHistory? = null,
    val memoryError: String? = null,
    val nest: Nest? = null,
    val nestSupported: Boolean = false,
    val aiConfigured: Boolean = false,
    val results: TextResults? = null,
    val input: String = "",
    val aiMode: Boolean? = null,  // null 自动识别；点 🍊 后以本条手动选择为准
    val aiStreaming: String? = null,      // 流式中的小橘文本
    val aiStreamingModel: String? = null,
    val error: String? = null,
) {
    val asksAi: Boolean get() = aiEnabled && (aiMode ?: xiaojuCall.containsMatchIn(input))
    fun toggleAsk() = copy(aiMode = !asksAi)
    fun withInput(text: String) = copy(input = Wire.clampText(text), aiMode = if (text.isBlank()) null else aiMode)

    val smartAsk: Boolean get() = memory?.let { it.bound && (it.joint("history") || it.joint("context")) } == true
    val recentChat: Boolean get() = memory?.let { it.conversation && it.bound && it.joint("recent") } == true
    val askBlock: String? get() = when {
        conn !is ConnState.Online -> "请连接服务器后再问小橘"
        !nestSupported -> "请先升级服务器，旧版本会附带聊天历史"
        !aiEnabled -> "小橘问答已关闭"
        !aiConfigured -> "服务器还没配置模型，记事和提醒照常可用"
        aiStreaming != null -> "小橘正在回答，请稍后再问"
        else -> null
    }
    val partnerName: String get() = seat.other.label
    val meName: String get() = seat.label
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private var socket: PairSocket? = null
    private var device: MemoryDevice? = null

    private val _state = MutableStateFlow(
        ChatUiState(
            paired = store.paired,
            seat = store.seat,
            aiEnabled = store.aiEnabled,
        )
    )
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    init {
        if (store.paired) connect()
    }

    /* ---------- 配对 ---------- */

    fun pair(serverUrl: String, code: String, seat: Seat) {
        // 地址和配对码先存下，连接失败的话用户还能改
        store.serverUrl = serverUrl
        store.pairCode = code
        store.seat = seat
        _state.update { it.copy(paired = true, seat = seat, error = null) }
        connect()
    }

    fun unpair() {
        socket?.stop()
        socket = null
        AutoShare.stop(getApplication())
        device?.clear()
        device = null
        store.clearPairing()
        _state.value = ChatUiState(paired = false)
    }

    private fun connect() {
        socket?.stop()
        val identity = MemoryDevice(getApplication(), store.serverUrl, store.pairCode, store.seat)
        device = identity
        val s = PairSocket(store.serverUrl, store.pairCode, store.seat.wire, identity::open)
        socket = s
        viewModelScope.launch {
            s.state.collect { conn ->
                if (socket === s) _state.update {
                    if (conn is ConnState.Online) it.copy(conn = conn)
                    else it.copy(conn = conn, partner = PartnerState(), weather = null, nestSupported = false, memory = null, history = null,
                        aiStreaming = null, aiStreamingModel = null)
                }
            }
        }
        viewModelScope.launch {
            s.events.collect { ev -> if (socket === s) onEvent(ev) }
        }
        s.start()
    }

    private fun onEvent(ev: PairSocket.Event) {
        when (ev) {
            is PairSocket.Event.Ready -> {
                _state.update { it.copy(partner = it.partner.copy(online = ev.partnerOnline),
                    nestSupported = ev.nest, aiConfigured = ev.aiConfigured, nest = if (ev.nest) it.nest else null) }
                ev.settings?.let { st ->
                    val enabled = st["aiEnabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
                    if (enabled != null) _state.update { it.copy(aiEnabled = enabled, aiMode = if (enabled) it.aiMode else null) }
                }
            }
            is PairSocket.Event.Memory -> _state.update { state ->
                val history = state.history?.takeIf { h -> ev.book.cards.any { it.id == h.id && it.revision == h.revision } }
                state.copy(memory = ev.book, history = history, memoryError = null)
            }
            is PairSocket.Event.History -> _state.update { state ->
                if (state.memory?.cards?.any { it.id == ev.versions.id && it.revision == ev.versions.revision } == true)
                    state.copy(history = ev.versions) else state
            }
            is PairSocket.Event.Snapshot -> _state.update { it.copy(nest = ev.nest) }
            is PairSocket.Event.Results -> _state.update { it.copy(results = ev.results) }
            is PairSocket.Event.Settings -> {
                store.aiEnabled = ev.enabled
                _state.update { it.copy(aiEnabled = ev.enabled, aiMode = if (ev.enabled) it.aiMode else null) }
            }
            is PairSocket.Event.Msg -> {
                val msg = Wire.message(ev.json) ?: return
                addMessage(msg)
                // 记游标，断线时补收
                socket?.let { s -> s.cursorTs = msg.ts; s.cursorId = msg.id }
                if (msg.from == store.seat.other.wire && store.readReceipt) socket?.markRead(msg.ts)
            }
            is PairSocket.Event.Presence ->
                _state.update { it.copy(partner = PartnerState(ev.online, ev.typing, ev.offsetMinutes)) }
            is PairSocket.Event.Weather -> _state.update { it.copy(weather = ev.update) }
            is PairSocket.Event.Ack -> {
                val msg = Wire.message(ev.json) ?: return
                _state.update { st ->
                    val tmpId = ev.clientId
                    val replaced = if (tmpId == null) st.messages else st.messages.map { m ->
                        if (m.pending && m.id == tmpId) msg else m
                    }
                    st.copy(messages = mergeOne(replaced.filter { it.id != msg.id }, msg))
                }
                socket?.let { s -> s.cursorTs = msg.ts; s.cursorId = msg.id }
            }
            is PairSocket.Event.AiStart -> _state.update {
                it.copy(aiStreaming = "", aiStreamingModel = ev.model)
            }
            is PairSocket.Event.AiDelta -> _state.update {
                it.copy(aiStreaming = (it.aiStreaming ?: "") + ev.text)
            }
            is PairSocket.Event.AiDone -> {
                val msg = Wire.message(ev.json)
                _state.update { it.copy(aiStreaming = null, aiStreamingModel = null) }
                if (msg != null) {
                    addMessage(msg)
                    socket?.let { s -> s.cursorTs = msg.ts; s.cursorId = msg.id }
                }
            }
            is PairSocket.Event.AiError -> _state.update {
                it.copy(aiStreaming = null, aiStreamingModel = null, error = "小橘：${ev.message}")
            }
            is PairSocket.Event.ServerError -> {
                if (ev.code == "memory") {
                    _state.update { it.copy(memoryError = ev.message) }
                } else if (ev.code == "replaced") {
                    socket?.failPermanently(ev.message)
                    _state.update { it.copy(error = ev.message) }
                } else if (ev.code == "bad-code") {
                    socket?.failPermanently("配对码不对")
                    _state.update { it.copy(paired = false, error = "配对码不对，请重新填") }
                } else {
                    _state.update { it.copy(error = ev.message) }
                }
            }
            PairSocket.Event.Pong -> Unit
        }
    }

    /** 按 (ts, id) 插入并排序；重复 id 不重复加。 */
    private fun mergeOne(list: List<Message>, msg: Message): List<Message> {
        if (list.any { it.id.isNotEmpty() && it.id == msg.id }) return list
        return (list + msg).sortedWith(compareBy({ it.ts }, { it.id.toLongOrNull() ?: Long.MAX_VALUE }, { it.id }))
    }

    private fun addMessage(msg: Message) {
        _state.update { st ->
            if (msg.id.isNotEmpty() && st.messages.any { it.id == msg.id }) st
            else st.copy(messages = mergeOne(st.messages, msg))
        }
    }

    /* ---------- 发送 ---------- */

    fun setInput(text: String) {
        _state.update { it.withInput(text) }
        socket?.typing(text.isNotEmpty())
    }

    fun toggleAiMode() = _state.update { it.toggleAsk() }

    /** 与输入框的提示共用同一条呼叫规则。 */
    fun send() {
        val draft = _state.value
        val text = draft.input.trim()
        if (text.isEmpty() || socket == null) return
        val ask = draft.asksAi
        if (ask && state.value.smartAsk && !state.value.aiConfigured) {
            if (!lookup(text)) return
        } else if (ask && !askAi(text)) return
        _state.update { it.withInput("") }
        socket?.typing(false)
        if (!ask) enqueue(MsgKind.TEXT, text = text)
    }

    fun sendSticker(stickerId: String) = enqueue(MsgKind.STICKER, stickerId = stickerId)

    fun requestLocation() = enqueue(MsgKind.LOCATION_REQUEST)

    fun shareLocation(point: LocationPoint) {
        val id = UUID.randomUUID().toString()
        val msg = Message(from = store.seat.wire, kind = MsgKind.LOCATION, ts = System.currentTimeMillis(), location = point)
        // 定位不排队：断线后不能把旧位置当成当前位置补发。
        if (socket?.sendNow(Wire.send(id, msg)) != true) {
            _state.update { it.copy(error = "未连接，位置未发送，请重新定位") }
        }
    }

    fun sendUmbrella() {
        val now = System.currentTimeMillis()
        val report = _state.value.weather?.current(now) ?: return
        if (report.needsUmbrella(now)) enqueue(MsgKind.TEXT, text = "☔ 出门记得带伞呀，别淋湿了～")
    }

    fun sendHeart() = enqueue(MsgKind.HEART)

    fun sendRemind(kind: String) = enqueue(MsgKind.REMIND, remind = kind)

    /** 回执：ackOf 指回原提醒。 */
    fun answer(remind: Message, answer: String) = enqueue(MsgKind.ACK, ackOf = remind.id, answer = answer)

    private fun enqueue(
        kind: MsgKind,
        text: String? = null,
        stickerId: String? = null,
        remind: String? = null,
        ackOf: String? = null,
        answer: String? = null,
    ) {
        val connection = socket ?: return
        val msg = Message(
            id = UUID.randomUUID().toString(), from = store.seat.wire, kind = kind,
            ts = System.currentTimeMillis(), pending = kind != MsgKind.ACK,
            text = text, stickerId = stickerId, remind = remind, ackOf = ackOf, answer = answer,
        )
        if (msg.pending) _state.update { it.copy(messages = mergeOne(it.messages, msg)) }
        connection.send(msg.id, Wire.send(msg.id, msg))
    }

    fun askAi(text: String, sourceId: String? = null, memory: MemoryCard? = null): Boolean {
        state.value.askBlock?.let { reason ->
            _state.update { it.copy(error = reason) }
            return false
        }
        val mode = if (state.value.smartAsk && sourceId == null && memory == null) "auto" else null
        return nestCommand(Wire.ask("q-" + UUID.randomUUID(), text.trim(), sourceId, memory, mode, state.value.recentChat))
    }

    fun lookup(text: String): Boolean {
        val book = state.value.memory ?: return false
        if (!book.smart || !book.bound || text.isBlank() || state.value.aiStreaming != null) return false
        return nestCommand(Wire.ask("q-" + UUID.randomUUID(), text.trim(), null, smart = "lookup"))
    }

    fun nestCommand(frame: JsonObject): Boolean {
        if (state.value.nestSupported && socket?.sendNow(frame) == true) return true
        _state.update { it.copy(error = "未连接到新版服务器，操作未提交") }
        return false
    }

    fun clearMemoryDialog() = _state.update { it.copy(history = null, memoryError = null) }

    fun viewSource(id: String) {
        nestCommand(buildJsonObject { put("t", "nest.around"); put("id", id) })
    }

    fun findText(query: String) {
        nestCommand(buildJsonObject { put("t", "nest.find"); put("query", query.trim()) })
    }

    fun closeResults() = _state.update { it.copy(results = null) }

    /* ---------- 设置 ---------- */

    fun setAiEnabled(on: Boolean) {
        store.aiEnabled = on
        _state.update { it.copy(aiEnabled = on, aiMode = if (on) it.aiMode else null) }
        socket?.send("settings-" + UUID.randomUUID(), buildJsonObject {
            put("t", "settings"); put("settings", buildJsonObject { put("aiEnabled", on) })
        })
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun retry() {
        if (store.paired) connect()
    }

    override fun onCleared() {
        socket?.stop()
        super.onCleared()
    }
}
