package cloud.baes.ultrabar.ha

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Small Home Assistant WebSocket client for the bar. Ideas borrowed from the Astrion
 * dashboard's HaClient (read only, not shared code), with its two known bugs designed out:
 *
 *  1. OkHttp can call onFailure before newWebSocket() even returns (no network). The old
 *     client matched callbacks against the `socket` field, which was still the previous
 *     value, so the failure was dropped and the state sat at CONNECTING forever. Here every
 *     listener carries the connection [epoch] it was made for, the state is set to
 *     CONNECTING before the socket exists (never after), and a watchdog reconnects anything
 *     stuck in a handshake.
 *  2. The disk cache loads asynchronously and could land after HA's fresh seed, overwriting
 *     it with stale states (which were then saved again). Here the cache only fills gaps
 *     (putIfAbsent) and is ignored entirely once any seed has arrived.
 *
 * Subscribes with `subscribe_entities` limited to [watchIds], so the bar only hears about
 * the ~40 entities it shows (no radar or Bermuda chatter). Works with a non-admin user.
 * Calls made while offline are refused with a toast, never queued and replayed later
 * (ten queued volume steps landing at once would be wrong, and an unlock never replays).
 */
class HaClient(
    val baseUrl: String,
    private val token: String,
    private val watchIds: Set<String>,
    private val cache: EntityCache? = null,
    private val wsFactory: WebSocket.Factory = defaultHttp,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : HaApi {

    companion object {
        private const val TAG = "HaClient"
        private const val PUBLISH_MS = 100L
        private const val RECONNECT_MIN_MS = 2_000L
        private const val RECONNECT_MAX_MS = 60_000L
        private const val WATCHDOG_TICK_MS = 5_000L
        internal const val STUCK_HANDSHAKE_MS = 30_000L
        internal const val STUCK_SEED_MS = 60_000L
        internal const val STUCK_ERROR_MS = RECONNECT_MAX_MS + 20_000L
        private const val CACHE_SAVE_MIN_GAP_MS = 10 * 60_000L

        val defaultHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .pingInterval(30, TimeUnit.SECONDS) // a missing pong fails the socket
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .connectTimeout(10, TimeUnit.SECONDS)
                .build()
        }
        private val imageHttp: OkHttpClient by lazy {
            defaultHttp.newBuilder().pingInterval(0, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
        }

        /** Whether [state], held for [forMs], means the attempt died without telling us. */
        internal fun isStuck(state: ConnState, awaitingSeed: Boolean, forMs: Long): Boolean = when (state) {
            ConnState.CONNECTING, ConnState.AUTHENTICATING -> forMs >= STUCK_HANDSHAKE_MS
            ConnState.CONNECTED -> awaitingSeed && forMs >= STUCK_SEED_MS
            ConnState.ERROR -> forMs >= STUCK_ERROR_MS
            else -> false
        }

        fun toWebSocketUrl(base: String): String {
            val t = base.trim().trimEnd('/')
            val ws = when {
                t.startsWith("https://") -> "wss://" + t.removePrefix("https://")
                t.startsWith("http://") -> "ws://" + t.removePrefix("http://")
                else -> "ws://$t"
            }
            return "$ws/api/websocket"
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val ids = AtomicInteger(1)

    private val _connection = MutableStateFlow(ConnState.DISCONNECTED)
    override val connection: StateFlow<ConnState> = _connection.asStateFlow()
    private val _entities = MutableStateFlow<EntityMap>(emptyMap())
    override val entities: StateFlow<EntityMap> = _entities.asStateFlow()
    private val _outcomes = MutableSharedFlow<CallOutcome>(extraBufferCapacity = 16)
    override val outcomes: SharedFlow<CallOutcome> = _outcomes.asSharedFlow()

    /** Bumped on every connect/disconnect; callbacks from an older epoch are ignored. */
    @Volatile internal var epoch = 0
        private set
    @Volatile private var socket: WebSocket? = null
    @Volatile private var started = false

    private val store = ConcurrentHashMap<String, EntityState>()
    private val publishScheduled = AtomicBoolean(false)
    private val resultHandlers = ConcurrentHashMap<Int, (JsonObject) -> Unit>()
    /** Streaming commands (assist_pipeline/run): their `event` messages, by request id. */
    private val eventHandlers = ConcurrentHashMap<Int, (JsonObject) -> Unit>()

    @Volatile private var entitiesSubId = -1
    @Volatile internal var awaitingSeed = false
        private set
    @Volatile internal var everSeeded = false
        private set
    @Volatile private var lastCacheSave = 0L
    @Volatile private var reconnectAttempts = 0
    private var reconnectJob: Job? = null
    private var watchdogJob: Job? = null

    override fun start() {
        if (started) return
        started = true
        cache?.let { c -> scope.launch { c.load()?.let(::applyCached) } }
        watchdogJob = scope.launch { watchdog() }
        connect()
    }

    override fun stop() = synchronized(connectLock) {
        started = false
        epoch++
        reconnectJob?.cancel()
        watchdogJob?.cancel()
        _connection.value = ConnState.DISCONNECTED
        socket?.close(1000, "client stopping")
        socket = null
        scope.cancel()
    }

    /** connect()/stop() run from the watchdog, the reconnect job and the main thread. */
    private val connectLock = Any()

    /** Fresh connection. State goes to CONNECTING first: a synchronous onFailure then wins. */
    internal fun connect() = synchronized(connectLock) { connectLocked() }

    private fun connectLocked() {
        val conn = ++epoch
        reconnectJob?.cancel()
        socket?.cancel()
        socket = null
        _connection.value = ConnState.CONNECTING
        val url = try {
            toWebSocketUrl(baseUrl)
        } catch (e: Exception) {
            _connection.value = ConnState.ERROR; return
        }
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Bad HA URL")
            _connection.value = ConnState.ERROR
            scheduleReconnect()
            return
        }
        val ws = wsFactory.newWebSocket(request, Listener(conn))
        // Only keep it if no newer connect happened during the call.
        if (conn == epoch) socket = ws else ws.cancel()
    }

    override fun onNetworkAvailable() {
        if (!started) return
        when (_connection.value) {
            ConnState.ERROR, ConnState.AUTH_FAILED -> { reconnectAttempts = 0; connect() }
            else -> {}
        }
    }

    /** Applies the disk cache only where nothing fresher is known, and never after a seed. */
    internal fun applyCached(cached: EntityMap) {
        if (cached.isEmpty() || everSeeded) return
        var any = false
        for ((id, st) in cached) if (id in watchIds && store.putIfAbsent(id, st) == null) any = true
        if (any) publishNow()
    }

    override fun call(call: ServiceCall) {
        val ws = socket
        if (_connection.value != ConnState.CONNECTED || ws == null) {
            _outcomes.tryEmit(CallOutcome(call, false, "HA offline"))
            return
        }
        val id = ids.getAndIncrement()
        resultHandlers[id] = { reply ->
            val ok = reply["success"]?.jsonPrimitive?.booleanOrNull ?: false
            if (!ok) {
                val err = (reply["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                _outcomes.tryEmit(CallOutcome(call, false, err ?: "refused"))
            }
        }
        val msg = buildJsonObject {
            put("id", id)
            put("type", "call_service")
            put("domain", call.domain)
            put("service", call.service)
            if (call.data.isNotEmpty()) put("service_data", toJson(call.data))
            if (call.entityId != null) put("target", buildJsonObject { put("entity_id", call.entityId) })
        }
        ws.send(msg.toString())
    }

    // ---- Assist (voice) -----------------------------------------------------------------------

    override fun startAssist(request: JsonObject, onEvent: (JsonObject) -> Unit): AssistRun? {
        val ws = socket
        if (_connection.value != ConnState.CONNECTED || ws == null) return null
        val id = ids.getAndIncrement()
        val runEpoch = epoch
        eventHandlers[id] = onEvent
        // A refused run (bad pipeline, not allowed) only answers with a failed result.
        resultHandlers[id] = { reply ->
            if (reply["success"]?.jsonPrimitive?.booleanOrNull == false) {
                val err = reply["error"] as? JsonObject
                eventHandlers.remove(id)
                onEvent(buildJsonObject {
                    put("type", "error")
                    put("data", buildJsonObject {
                        put("code", (err?.get("code") as? JsonPrimitive)?.contentOrNull ?: "refused")
                        put("message", (err?.get("message") as? JsonPrimitive)?.contentOrNull ?: "HA refused the voice request")
                    })
                })
            }
        }
        ws.send(JsonObject(request + ("id" to JsonPrimitive(id))).toString())
        return object : AssistRun {
            override fun sendFrame(frame: ByteArray, length: Int): Boolean {
                if (runEpoch != epoch) return false
                val sock = socket ?: return false
                return sock.send(frame.toByteString(0, length))
            }
            override fun close() {
                eventHandlers.remove(id)
                resultHandlers.remove(id)
            }
        }
    }

    override suspend fun listPipelines(): List<PipelineInfo>? {
        val ws = socket
        if (_connection.value != ConnState.CONNECTED || ws == null) return null
        val id = ids.getAndIncrement()
        val reply = CompletableDeferred<JsonObject>()
        resultHandlers[id] = { reply.complete(it) }
        ws.send(buildJsonObject { put("id", id); put("type", "assist_pipeline/pipeline/list") }.toString())
        val r = withTimeoutOrNull(4_000) { reply.await() }
        resultHandlers.remove(id)
        if (r?.get("success")?.jsonPrimitive?.booleanOrNull != true) return null
        val list = ((r["result"] as? JsonObject)?.get("pipelines") as? JsonArray) ?: return null
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val pid = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            PipelineInfo(pid, (o["name"] as? JsonPrimitive)?.contentOrNull ?: pid)
        }
    }

    override suspend fun callWithResponse(domain: String, service: String, entityIds: List<String>, data: Map<String, Any?>): JsonObject? {
        val ws = socket
        if (_connection.value != ConnState.CONNECTED || ws == null) return null
        val id = ids.getAndIncrement()
        val reply = CompletableDeferred<JsonObject>()
        resultHandlers[id] = { reply.complete(it) }
        ws.send(buildJsonObject {
            put("id", id)
            put("type", "call_service")
            put("domain", domain)
            put("service", service)
            if (data.isNotEmpty()) put("service_data", toJson(data))
            put("target", buildJsonObject { put("entity_id", JsonArray(entityIds.map { JsonPrimitive(it) })) })
            put("return_response", true)
        }.toString())
        val r = withTimeoutOrNull(8_000) { reply.await() }
        resultHandlers.remove(id)
        if (r?.get("success")?.jsonPrimitive?.booleanOrNull != true) return null
        return (r["result"] as? JsonObject)?.get("response") as? JsonObject
    }

    override suspend fun command(msg: JsonObject, timeoutMs: Long): JsonElement? {
        val ws = socket
        if (_connection.value != ConnState.CONNECTED || ws == null) return null
        val id = ids.getAndIncrement()
        val reply = CompletableDeferred<JsonObject>()
        resultHandlers[id] = { reply.complete(it) }
        ws.send(JsonObject(msg + ("id" to JsonPrimitive(id))).toString())
        val r = withTimeoutOrNull(timeoutMs) { reply.await() }
        resultHandlers.remove(id)
        if (r?.get("success")?.jsonPrimitive?.booleanOrNull != true) return null
        return r["result"]
    }

    override suspend fun fetchBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val url = if (path.startsWith("http")) path else baseUrl.trimEnd('/') + path
            val req = Request.Builder().url(url).apply {
                // The token only ever goes to HA itself, never to a CDN in an absolute art URL.
                if (sameHost(url, baseUrl)) header("Authorization", "Bearer $token")
            }.build()
            imageHttp.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
        } catch (e: Exception) {
            null
        }
    }

    private fun sameHost(a: String, b: String): Boolean = runCatching {
        val x = java.net.URI(a); val y = java.net.URI(b)
        x.host.equals(y.host, ignoreCase = true) && x.port == y.port && x.scheme == y.scheme
    }.getOrDefault(false)

    // ---- socket -----------------------------------------------------------------------------

    private inner class Listener(private val conn: Int) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (conn != epoch) return
            _connection.value = ConnState.AUTHENTICATING
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (conn != epoch) return
            handleMessage(webSocket, text)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (conn != epoch) return
            Log.w(TAG, "socket failure: ${t.javaClass.simpleName} ${t.message}")
            _connection.value = ConnState.ERROR
            scheduleReconnect()
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (conn != epoch) return
            if (_connection.value != ConnState.DISCONNECTED && _connection.value != ConnState.AUTH_FAILED) {
                _connection.value = ConnState.ERROR
                scheduleReconnect()
            }
        }
    }

    internal fun handleMessage(ws: WebSocket, text: String) {
        val obj = try { json.parseToJsonElement(text).jsonObject } catch (e: Exception) { return }
        when (obj["type"]?.jsonPrimitive?.contentOrNull) {
            "auth_required" -> ws.send(buildJsonObject { put("type", "auth"); put("access_token", token) }.toString())
            "auth_ok" -> onAuthOk(ws)
            "auth_invalid" -> {
                Log.w(TAG, "auth_invalid")
                _connection.value = ConnState.AUTH_FAILED
                ws.close(1000, "auth invalid")
            }
            "result" -> obj["id"]?.jsonPrimitive?.intOrNull?.let { resultHandlers.remove(it) }?.invoke(obj)
            "event" -> {
                val id = obj["id"]?.jsonPrimitive?.intOrNull
                val ev = obj["event"] as? JsonObject ?: return
                if (id == entitiesSubId) onEntitiesEvent(ev)
                else if (id != null) eventHandlers[id]?.invoke(ev)
            }
        }
    }

    private fun onAuthOk(ws: WebSocket) {
        reconnectAttempts = 0
        resultHandlers.clear() // replies for the old socket will never come
        // Voice runs died with the old socket: tell their owners rather than leave them waiting.
        val orphans = eventHandlers.values.toList()
        eventHandlers.clear()
        orphans.forEach { h ->
            runCatching { h(buildJsonObject { put("type", "error"); put("data", buildJsonObject { put("code", "reconnected"); put("message", "Lost the HA connection") }) }) }
        }
        _connection.value = ConnState.CONNECTED
        val id = ids.getAndIncrement()
        entitiesSubId = id
        awaitingSeed = true
        val subEpoch = epoch
        // A refused subscription would otherwise sit until the 60 s watchdog, then repeat forever.
        resultHandlers[id] = { reply ->
            if (reply["success"]?.jsonPrimitive?.booleanOrNull == false && subEpoch == epoch) {
                Log.w(TAG, "subscribe_entities refused")
                _connection.value = ConnState.ERROR
                scheduleReconnect()
            }
        }
        ws.send(buildJsonObject {
            put("id", id)
            put("type", "subscribe_entities")
            put("entity_ids", JsonArray(watchIds.ifEmpty { setOf("sensor.ultrabar_none") }.map { JsonPrimitive(it) }))
        }.toString())
    }

    /**
     * subscribe_entities' compressed events:
     *   "a": { id: {s, a, c, lc, lu?} } added (full state; the first event is the seed)
     *   "c": { id: {"+": {...}, "-": {"a": [..]}} } changed
     *   "r": [ id, ... ] removed
     */
    internal fun onEntitiesEvent(ev: JsonObject) {
        val added = ev["a"] as? JsonObject
        val seed = awaitingSeed && added != null
        if (seed) {
            awaitingSeed = false
            everSeeded = true
            // The seed is the full set for our filter: anything else is gone from HA.
            for (gone in store.keys - added!!.keys) store.remove(gone)
        }
        added?.forEach { (id, el) ->
            val c = el as? JsonObject ?: return@forEach
            val lc = epochMs(c["lc"])
            store[id] = EntityState(
                entityId = id,
                state = (c["s"] as? JsonPrimitive)?.contentOrNull ?: "unknown",
                attributes = c["a"] as? JsonObject ?: JsonObject(emptyMap()),
                lastChangedMs = lc,
                lastUpdatedMs = epochMs(c["lu"]) ?: lc,
            )
        }
        (ev["c"] as? JsonObject)?.forEach { (id, el) ->
            val diff = el as? JsonObject ?: return@forEach
            val old = store[id] ?: return@forEach
            val plus = diff["+"] as? JsonObject
            val minus = ((diff["-"] as? JsonObject)?.get("a") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty()
            var attrs: Map<String, JsonElement> = old.attributes
            if (minus.isNotEmpty()) attrs = attrs - minus
            (plus?.get("a") as? JsonObject)?.let { attrs = attrs + it }
            val lc = epochMs(plus?.get("lc"))
            store[id] = old.copy(
                state = (plus?.get("s") as? JsonPrimitive)?.contentOrNull ?: old.state,
                attributes = if (attrs === old.attributes) old.attributes else JsonObject(attrs),
                lastChangedMs = lc ?: old.lastChangedMs,
                lastUpdatedMs = epochMs(plus?.get("lu")) ?: lc ?: old.lastUpdatedMs,
            )
        }
        (ev["r"] as? JsonArray)?.forEach { el -> (el as? JsonPrimitive)?.contentOrNull?.let { store.remove(it) } }

        if (seed) {
            publishNow()
            val now = clock()
            if (cache != null && (lastCacheSave == 0L || now - lastCacheSave > CACHE_SAVE_MIN_GAP_MS)) {
                lastCacheSave = now
                val snap = HashMap(store)
                scope.launch { cache.save(snap) }
            }
        } else schedulePublish()
    }

    private fun epochMs(el: JsonElement?): Long? = (el as? JsonPrimitive)?.doubleOrNull?.let { (it * 1000).toLong() }

    private fun publishNow() {
        _entities.value = HashMap(store)
    }

    private fun schedulePublish() {
        if (publishScheduled.getAndSet(true)) return
        scope.launch {
            delay(PUBLISH_MS)
            publishScheduled.set(false)
            publishNow()
        }
    }

    private fun scheduleReconnect() {
        if (!started) return
        val wait = (RECONNECT_MIN_MS shl reconnectAttempts.coerceAtMost(5)).coerceAtMost(RECONNECT_MAX_MS)
        reconnectAttempts++
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(wait)
            if (_connection.value == ConnState.ERROR) connect()
        }
    }

    /** Last line of defence: anything sat in a handshake (or lost its retry) reconnects. */
    private suspend fun watchdog() {
        var key: List<Any>? = null
        var since = 0L
        while (true) {
            delay(WATCHDOG_TICK_MS)
            val now = clock()
            val st = _connection.value
            val seedWait = awaitingSeed && st == ConnState.CONNECTED
            val cur = listOf(st, epoch, entitiesSubId, seedWait)
            if (cur != key) { key = cur; since = now; continue }
            if (isStuck(st, seedWait, now - since)) {
                Log.w(TAG, "watchdog: $st for ${(now - since) / 1000}s, reconnecting")
                key = null
                connect()
            }
        }
    }
}
