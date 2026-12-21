package com.lulu.pair.net

import com.lulu.pair.data.ConnState
import com.lulu.pair.data.MemoryBook
import com.lulu.pair.data.MemoryHistory
import com.lulu.pair.data.Nest
import com.lulu.pair.data.TextResults
import com.lulu.pair.data.WeatherUpdate
import com.lulu.pair.data.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.time.OffsetDateTime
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
    private val openMemory: (() -> JsonObject)? = null,
) {
    sealed interface Event {
        data class Ready(val partnerOnline: Boolean, val settings: JsonObject?, val nest: Boolean, val aiConfigured: Boolean, val memory: Boolean) : Event
        data class Memory(val book: MemoryBook) : Event
        data class History(val versions: MemoryHistory) : Event
        data class Snapshot(val nest: Nest) : Event
        data class Results(val results: TextResults) : Event
        data class Settings(val enabled: Boolean) : Event
        data class Msg(val json: JsonObject) : Event
        data class Presence(val online: Boolean, val typing: Boolean, val offsetMinutes: Int?) : Event
        data class Weather(val update: WeatherUpdate) : Event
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

    // 单一 ViewModel 消费，补收和模型分片不能挤掉 ready 或清单快照。
    private val _events = Channel<Event>(Channel.UNLIMITED)
    val events = _events.receiveAsFlow()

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
        pingJob?.cancel()
        ws?.close(1000, "bye")
        ws = null
        _events.close()
        _state.value = ConnState.Idle
    }

    fun send(clientId: String, frame: JsonObject) {
        synchronized(outbox) { outbox.addLast(Out(clientId, frame)) }
        flush()
    }

    fun sendNow(frame: JsonObject): Boolean =
        _state.value is ConnState.Online && ws?.send(frame.toString()) == true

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
                webSocket.send(buildJsonObject {
                    put("t", "hello")
                    put("seat", seat)
                    put("weather", true)
                    put("nest", true)
                    put("offsetMinutes", offsetMinutes())
                    if (cursorTs > 0) {
                        put("since", buildJsonObject {
                            put("ts", cursorTs)
                            put("id", cursorId.toLongOrNull() ?: 0L)
                        })
                    }
                }.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = runCatching {
                    Wire.json.parseToJsonElement(text).jsonObject
                }.getOrNull() ?: return
                if (ws !== webSocket) return
                if (obj["t"]?.jsonPrimitive?.contentOrNull == "ready") {
                    // 先验证设备再补发排队消息，避免把重连后的第一条当成未绑定来源。
                    if (openMemory != null && obj["memory"]?.jsonPrimitive?.contentOrNull == "true") {
                        runCatching { openMemory.invoke() }.onSuccess { webSocket.send(it.toString()) }
                            .onFailure { _events.trySend(Event.ServerError("device", "无法读取本机记忆凭据")) }
                    }
                    _state.value = ConnState.Online
                    flush()
                    startPing()
                }
                handle(obj)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (ws === webSocket) scheduleReconnect()
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (ws === webSocket) scheduleReconnect()
            }
        })
    }

    private fun handle(obj: JsonObject) {
        fun str(k: String) = obj[k]?.jsonPrimitive?.contentOrNull
        when (str("t")) {
            "ready" -> {
                val partner = obj["partner"]?.let { runCatching { it.jsonObject }.getOrNull() }
                val online = partner?.get("online")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                _events.trySend(Event.Ready(online, obj["settings"]?.let {
                    runCatching { it.jsonObject }.getOrNull()
                }, str("nest") == "true", str("aiConfigured") == "true", str("memory") == "true"))
            }
            "settings" -> obj["settings"]?.jsonObject?.get("aiEnabled")?.jsonPrimitive?.contentOrNull
                ?.toBooleanStrictOrNull()?.let { _events.trySend(Event.Settings(it)) }
            "memory" -> runCatching { Wire.json.decodeFromJsonElement<MemoryBook>(obj) }
                .onSuccess { _events.trySend(Event.Memory(it)) }
                .onFailure { _events.trySend(Event.ServerError("memory", "长期记忆数据格式不兼容")) }
            "memory.history" -> runCatching { Wire.json.decodeFromJsonElement<MemoryHistory>(obj) }
                .onSuccess { _events.trySend(Event.History(it)) }
            "nest" -> runCatching { Wire.json.decodeFromJsonElement<Nest>(obj) }
                .onSuccess { _events.trySend(Event.Snapshot(it)) }
                .onFailure { _events.trySend(Event.ServerError("nest", "小窝数据格式不兼容")) }
            "nest.results" -> runCatching { Wire.json.decodeFromJsonElement<TextResults>(obj) }
                .onSuccess { _events.trySend(Event.Results(it)) }
            "msg" -> obj["msg"]?.let { runCatching { it.jsonObject }.getOrNull() }?.let {
                _events.trySend(Event.Msg(it))
            }
            "weather" -> {
                val update = runCatching { Wire.json.decodeFromJsonElement<WeatherUpdate>(obj) }
                    .getOrElse { WeatherUpdate("unavailable") }
                _events.trySend(Event.Weather(update))
            }
            "presence" -> {
                val onlineMap = obj["online"]?.let { runCatching { it.jsonObject }.getOrNull() }
                val other = if (seat == "lulu") "lumei" else "lulu"
                val me = onlineMap?.get(other)?.let { runCatching { it.jsonObject }.getOrNull() }
                _events.trySend(Event.Presence(
                    online = me != null,
                    typing = me?.get("typing")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
                    offsetMinutes = me?.get("offsetMinutes")?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
                ))
            }
            "ack" -> obj["msg"]?.let { runCatching { it.jsonObject }.getOrNull() }
                ?.let { _events.trySend(Event.Ack(str("clientId"), it)) }
            "ai.start" -> _events.trySend(Event.AiStart(str("clientId") ?: "", str("model") ?: "", str("by") ?: ""))
            "ai.delta" -> _events.trySend(Event.AiDelta(str("clientId") ?: "", str("text") ?: ""))
            "ai.done" -> obj["msg"]?.let { runCatching { it.jsonObject }.getOrNull() }
                ?.let { _events.trySend(Event.AiDone(str("clientId") ?: "", it)) }
            "ai.error" -> _events.trySend(Event.AiError(str("clientId") ?: "", str("error") ?: "小橘出错了"))
            "error" -> _events.trySend(Event.ServerError(str("code") ?: "", str("message") ?: ""))
            "pong" -> _events.trySend(Event.Pong)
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

    private fun offsetMinutes() = OffsetDateTime.now().offset.totalSeconds / 60

    private var pingJob: Job? = null

    private fun startPing() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive && _state.value is ConnState.Online) {
                delay(25_000)
                ws?.send("""{"t":"ping","offsetMinutes":${offsetMinutes()}}""")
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
