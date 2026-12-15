package com.lulu.pair.net

import com.lulu.pair.data.ConnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * 和服务器的 WebSocket 连接：自动重连 + 断线补收 + 发件箱。
 *
 * 重连退避沿用原项目 PairChannel 的思路：1 → 2 → 4 … 最多 30 秒；
 * 配对码错这类「重试没用」的失败直接停下并报给界面。
 *
 * 所有回调都发到 [events]，由 ViewModel 统一处理（连接状态、消息、AI 分片）。
 */
class PairSocket(
    private val serverUrl: String,
    private val pairCode: String,
    private val seat: String,
) {
    sealed interface Event {
        data class Ready(val partnerOnline: Boolean, val settings: JsonObject?) : Event
        data class Msg(val json: JsonObject) : Event
        data class Presence(val online: Boolean, val typing: Boolean) : Event
        data class Ack(val clientId: String?, val json: JsonObject) : Event
        data class AiStart(val clientId: String, val model: String, val by: String) : Event
        data class AiDelta(val clientId: String, val text: String) : Event
        data class AiDone(val clientId: String, val json: JsonObject) : Event
        data class AiError(val clientId: String, val message: String) : Event
        data class ServerError(val code: String, val message: String) : Event
        object Pong : Event
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .pingInterval(0, TimeUnit.SECONDS)   // 自己发应用层 ping，行为和服务器对得上
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val _events = MutableSharedFlow<Event>(
        replay = 0, extraBufferCapacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<Event> = _events

    private val _state = MutableStateFlow<ConnState>(ConnState.Idle)
    val state: StateFlow<ConnState> = _state

    @Volatile private var ws: WebSocket? = null
    @Volatile private var stopped = false
    @Volatile private var connectJob: Job? = null

    /** 已经收到的最后一条消息游标，断线重连时带给服务器补收。 */
    @Volatile var cursorTs: Long = 0
    @Volatile var cursorId: String = ""

    /** 待发消息：断线时排队，连上后按顺序补发。 */
    private data class Out(val clientId: String, val frame: JsonObject)
    private val outbox = ArrayDeque<Out>()

    fun start() {
        stopped = false
        connect()
    }

    fun stop() {
        stopped = true
        connectJob?.cancel()
        ws?.close(1000, "bye")
        ws = null
        _state.value = ConnState.Idle
    }

    fun send(clientId: String, frame: JsonObject) {
        synchronized(outbox) { outbox.addLast(Out(clientId, frame)) }
        flush()
    }

    fun sendNow(frame: JsonObject): Boolean =
        _state.value is ConnState.Online && ws?.send(frame.toString()) == true

    fun ask(clientId: String, text: String) {
        send(clientId, buildJsonObject { put("t", "ask"); put("text", text) })
    }

    fun markRead(ts: Long) {
        ws?.send(buildJsonObject { put("t", "read"); put("ts", ts) }.toString())
    }

    fun typing(on: Boolean) {
        ws?.send(buildJsonObject { put("t", "typing"); put("on", on) }.toString())
    }

    private fun connect() {
        if (stopped) return
        _state.value = ConnState.Connecting
        val wsUrl = serverUrl
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
            .trimEnd('/') + "/ws?code=$pairCode"
        val req = Request.Builder().url(wsUrl).build()

        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connectJob?.cancel()   // 连上了，退避循环可以停了
                _state.value = ConnState.Online
                webSocket.send(buildJsonObject {
                    put("t", "hello")
                    put("seat", seat)
                    if (cursorTs > 0) {
                        put("since", buildJsonObject {
                            put("ts", cursorTs)
                            put("id", cursorId.toLongOrNull() ?: 0L)
                        })
                    }
                }.toString())
                flush()
                startPing()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = runCatching {
                    com.lulu.pair.data.Wire.json.parseToJsonElement(text).jsonObject
                }.getOrNull() ?: return
                handle(obj)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (ws === webSocket) scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (ws === webSocket && code != 1000) scheduleReconnect()
            }
        })
    }

    private fun handle(obj: JsonObject) {
        fun str(k: String) = obj[k]?.jsonPrimitive?.contentOrNull
        when (str("t")) {
            "ready" -> {
                val partner = obj["partner"]?.let { runCatching { it.jsonObject }.getOrNull() }
                val online = partner?.get("online")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                _events.tryEmit(Event.Ready(online, obj["settings"]?.let {
                    runCatching { it.jsonObject }.getOrNull()
                }))
            }
            "msg" -> obj["msg"]?.let { runCatching { it.jsonObject }.getOrNull() }?.let {
                _events.tryEmit(Event.Msg(it))
            }
            "presence" -> {
                val onlineMap = obj["online"]?.let { runCatching { it.jsonObject }.getOrNull() }
                val other = if (seat == "lulu") "lumei" else "lulu"
                val me = onlineMap?.get(other)?.let { runCatching { it.jsonObject }.getOrNull() }
                _events.tryEmit(Event.Presence(
                    online = me != null,
                    typing = me?.get("typing")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
                ))
            }
            "ack" -> obj["msg"]?.let { runCatching { it.jsonObject }.getOrNull() }
                ?.let { _events.tryEmit(Event.Ack(str("clientId"), it)) }
            "ai.start" -> _events.tryEmit(Event.AiStart(str("clientId") ?: "", str("model") ?: "", str("by") ?: ""))
            "ai.delta" -> _events.tryEmit(Event.AiDelta(str("clientId") ?: "", str("text") ?: ""))
            "ai.done" -> obj["msg"]?.let { runCatching { it.jsonObject }.getOrNull() }
                ?.let { _events.tryEmit(Event.AiDone(str("clientId") ?: "", it)) }
            "ai.error" -> _events.tryEmit(Event.AiError(str("clientId") ?: "", str("error") ?: "小橘出错了"))
            "error" -> _events.tryEmit(Event.ServerError(str("code") ?: "", str("message") ?: ""))
            "pong" -> _events.tryEmit(Event.Pong)
        }
    }

    private fun flush() {
        val socket = ws ?: return
        if (_state.value !is ConnState.Online) return
        synchronized(outbox) {
            while (outbox.isNotEmpty()) {
                val next = outbox.first()
                if (socket.send(next.frame.toString())) outbox.removeFirst() else break
            }
        }
    }

    private fun startPing() {
        scope.launch {
            while (isActive && _state.value is ConnState.Online) {
                delay(25_000)
                ws?.send("""{"t":"ping"}""")
            }
        }
    }

    /** 重连只在一条协程里跑：失败 → 退避 → 再试，连上就退出。 */
    private fun scheduleReconnect() {
        if (stopped) return
        if (connectJob?.isActive == true) return
        ws = null
        connectJob = scope.launch {
            var backoff = 1
            while (isActive && !stopped) {
                for (s in backoff downTo 1) {
                    if (stopped) return@launch
                    _state.value = ConnState.Retrying(s)
                    delay(1000)
                }
                if (stopped) return@launch
                connect()
                // 等 onOpen / onFailure 决定下一步
                var waited = 0
                while (waited < 10_000 && _state.value !is ConnState.Online && !stopped) {
                    delay(250); waited += 250
                }
                if (_state.value is ConnState.Online) return@launch
                backoff = (backoff * 2).coerceAtMost(30)
            }
        }
    }

    /** 配对码错之类的失败，不再重连（避免把服务器刷爆）。 */
    fun failPermanently(reason: String) {
        stopped = true
        ws?.close(4003, "bad-code")
        ws = null
        _state.value = ConnState.Failed(reason)
    }
}
