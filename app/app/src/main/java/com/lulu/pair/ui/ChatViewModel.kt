package com.lulu.pair.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lulu.pair.data.ConnState
import com.lulu.pair.data.Message
import com.lulu.pair.data.MsgKind
import com.lulu.pair.data.PartnerState
import com.lulu.pair.data.Seat
import com.lulu.pair.data.Store
import com.lulu.pair.data.Wire
import com.lulu.pair.net.PairSocket
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/** 一屏界面需要的全部状态。 */
data class ChatUiState(
    val paired: Boolean = false,
    val seat: Seat = Seat.LULU,
    val messages: List<Message> = emptyList(),
    val conn: ConnState = ConnState.Idle,
    val partner: PartnerState = PartnerState(),
    val aiEnabled: Boolean = true,
    val input: String = "",
    val aiMode: Boolean = false,
    val aiStreaming: String? = null,      // 流式中的小橘文本
    val aiStreamingModel: String? = null,
    val error: String? = null,
) {
    val partnerName: String get() = seat.other.label
    val meName: String get() = seat.label
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private var socket: PairSocket? = null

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
        store.clearPairing()
        _state.value = ChatUiState(paired = false)
    }

    private fun connect() {
        socket?.stop()
        val s = PairSocket(store.serverUrl, store.pairCode, store.seat.wire)
        socket = s
        viewModelScope.launch {
            s.state.collect { conn -> _state.update { it.copy(conn = conn) } }
        }
        viewModelScope.launch {
            s.events.collect { ev -> onEvent(ev) }
        }
        s.start()
    }

    private fun onEvent(ev: PairSocket.Event) {
        when (ev) {
            is PairSocket.Event.Ready -> {
                _state.update { it.copy(partner = it.partner.copy(online = ev.partnerOnline)) }
                ev.settings?.let { st ->
                    val enabled = st["aiEnabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
                    if (enabled != null) _state.update { it.copy(aiEnabled = enabled) }
                }
            }
            is PairSocket.Event.Msg -> {
                val msg = Wire.message(ev.json) ?: return
                addMessage(msg)
                // 记游标，断线时补收
                socket?.let { s -> s.cursorTs = msg.ts; s.cursorId = msg.id }
                if (msg.from != "ai" && store.readReceipt) socket?.markRead(msg.ts)
            }
            is PairSocket.Event.Presence ->
                _state.update { it.copy(partner = PartnerState(ev.online, ev.typing)) }
            is PairSocket.Event.Ack -> {
                if (ev.clientId?.startsWith("q-") == true) return   // 问小橘的 ack 不用管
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
                if (msg != null) addMessage(msg)
            }
            is PairSocket.Event.AiError -> _state.update {
                it.copy(aiStreaming = null, aiStreamingModel = null, error = "小橘：${ev.message}")
            }
            is PairSocket.Event.ServerError -> {
                if (ev.code == "bad-code") {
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
        return (list + msg).sortedWith(compareBy({ it.ts }, { it.id }))
    }

    private fun addMessage(msg: Message) {
        _state.update { st ->
            if (msg.id.isNotEmpty() && st.messages.any { it.id == msg.id }) st
            else st.copy(messages = mergeOne(st.messages, msg))
        }
    }

    /* ---------- 发送 ---------- */

    fun setInput(text: String) {
        _state.update { it.copy(input = text.take(500)) }
        socket?.typing(text.isNotEmpty())
    }

    fun toggleAiMode() = _state.update { it.copy(aiMode = !it.aiMode) }
    fun clearAiMode() = _state.update { it.copy(aiMode = false) }

    /** 发送输入框里的内容；问小橘还是普通消息由 aiMode 或 @小橘 决定。 */
    fun send() {
        val text = _state.value.input.trim()
        if (text.isEmpty() || socket == null) return
        val ask = _state.value.aiMode || asksAi(text)
        _state.update { it.copy(input = "", aiMode = false) }
        socket?.typing(false)
        if (ask) askAi(text) else sendText(text)
    }

    private fun asksAi(text: String): Boolean =
        Regex("@(小橘|ai)(\\s|$)").containsMatchIn(text)

    private fun sendText(text: String) {
        if (_state.value.aiEnabled && asksAi(text)) return askAi(text)
        val clientId = UUID.randomUUID().toString()
        val msg = Message(id = clientId, from = store.seat.wire, kind = MsgKind.TEXT, ts = System.currentTimeMillis(),
            text = text, pending = true)
        _state.update { it.copy(messages = mergeOne(it.messages, msg)) }
        socket?.send(clientId, buildJsonObject {
            put("t", "send"); put("clientId", clientId); put("kind", "text"); put("text", text)
        })
    }

    fun sendSticker(stickerId: String) {
        val clientId = UUID.randomUUID().toString()
        val msg = Message(id = clientId, from = store.seat.wire, kind = MsgKind.STICKER,
            ts = System.currentTimeMillis(), stickerId = stickerId, pending = true)
        _state.update { it.copy(messages = mergeOne(it.messages, msg)) }
        socket?.send(clientId, buildJsonObject {
            put("t", "send"); put("clientId", clientId); put("kind", "sticker"); put("stickerId", stickerId)
        })
    }

    fun sendHeart() {
        val clientId = UUID.randomUUID().toString()
        val msg = Message(id = clientId, from = store.seat.wire, kind = MsgKind.HEART,
            ts = System.currentTimeMillis(), pending = true)
        _state.update { it.copy(messages = mergeOne(it.messages, msg)) }
        socket?.send(clientId, buildJsonObject {
            put("t", "send"); put("clientId", clientId); put("kind", "heart")
        })
    }

    fun sendRemind(kind: String) {
        val clientId = UUID.randomUUID().toString()
        val msg = Message(id = clientId, from = store.seat.wire, kind = MsgKind.REMIND,
            ts = System.currentTimeMillis(), remind = kind, pending = true)
        _state.update { it.copy(messages = mergeOne(it.messages, msg)) }
        socket?.send(clientId, buildJsonObject {
            put("t", "send"); put("clientId", clientId); put("kind", "remind"); put("remind", kind)
        })
    }

    /** 回执：ackOf 指回原提醒。 */
    fun answer(remind: Message, answer: String) {
        val clientId = UUID.randomUUID().toString()
        socket?.send(clientId, buildJsonObject {
            put("t", "send"); put("clientId", clientId); put("kind", "ack")
            put("ackOf", remind.id); put("answer", answer)
        })
    }

    private fun askAi(text: String) {
        val clientId = "q-" + UUID.randomUUID()
        socket?.ask(clientId, text)
    }

    /* ---------- 设置 ---------- */

    fun setAiEnabled(on: Boolean) {
        store.aiEnabled = on
        _state.update { it.copy(aiEnabled = on) }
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
