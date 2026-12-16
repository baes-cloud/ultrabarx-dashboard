package cloud.baes.ultrabar.mqtt

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Publish-only MQTT 3.1.1 client for the bar's status topics. Plain TCP to the house broker
 * (the one HA uses), login entered on the device, last will `ultrabar/status = offline`.
 * Reconnects with backoff; on every (re)connect it sends `online` and the latest value of
 * every retained topic, so HA catches up. Non-retained messages sent while offline are dropped.
 */
class MqttPublisher(
    private val host: String,
    private val port: Int,
    private val clientId: String,
    private val user: String,
    private val password: String,
    private val keepAliveSec: Int = 60,
    private val socketFactory: () -> Socket = { Socket() },
) : MqttSink {
    companion object {
        private const val TAG = "UltraBarMqtt"
        private const val BACKOFF_MIN_MS = 2_000L
        private const val BACKOFF_MAX_MS = 60_000L
        /** Wrong login: retry rarely, the broker logs every attempt. */
        private const val AUTH_RETRY_MS = 5 * 60_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow("not started")
    override val status: StateFlow<String> = _status.asStateFlow()

    private val retained = ConcurrentHashMap<String, MqttMsg>()
    private val outbox = Channel<MqttMsg>(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val reconnectNow = Channel<Unit>(capacity = Channel.CONFLATED)
    @Volatile private var socket: Socket? = null
    @Volatile private var connected = false
    @Volatile private var hadSession = false
    private var loop: Job? = null

    override fun start() {
        if (loop != null) return
        loop = scope.launch { runLoop() }
    }

    override fun onNetworkAvailable() {
        if (!connected) reconnectNow.trySend(Unit)
    }

    override fun publish(m: MqttMsg) {
        if (m.retain) retained[m.topic] = m
        if (connected) outbox.trySend(m)
    }

    /** Clean goodbye: offline (retained), then DISCONNECT, then close. */
    override fun stop() {
        val s = socket
        val wasConnected = connected
        connected = false
        loop?.cancel()
        scope.launch {
            if (s != null && wasConnected) runCatching {
                val o = s.getOutputStream()
                val off = BarTopics.offline()
                o.write(MqttCodec.publish(off.topic, off.payload, off.retain))
                o.write(MqttCodec.DISCONNECT)
                o.flush()
            }
            runCatching { s?.close() }
            _status.value = "stopped"
            scope.cancel()
        }
    }

    private suspend fun runLoop() {
        var backoff = BACKOFF_MIN_MS
        while (scope.isActive) {
            val result = runCatching { session() }
            connected = false
            runCatching { socket?.close() }
            socket = null
            val err = result.exceptionOrNull()
            val wait = when {
                err is AuthRefused -> { _status.value = "refused: ${err.message}"; AUTH_RETRY_MS }
                else -> {
                    _status.value = "offline (${err?.javaClass?.simpleName ?: "closed"}), retrying in ${backoff / 1000} s"
                    backoff.also { backoff = (backoff * 2).coerceAtMost(BACKOFF_MAX_MS) }
                }
            }
            if (err != null && err !is AuthRefused) Log.w(TAG, "mqtt: ${err.javaClass.simpleName} ${err.message}")
            if (hadSession) { hadSession = false; backoff = BACKOFF_MIN_MS }
            val woken = withTimeoutOrNull(wait) { reconnectNow.receive(); true } == true
            if (woken) backoff = BACKOFF_MIN_MS
        }
    }

    private class AuthRefused(msg: String) : Exception(msg)

    /** One connection, until it drops. */
    private suspend fun session() {
        _status.value = "connecting to $host:$port"
        val s = socketFactory()
        socket = s
        s.connect(InetSocketAddress(host, port), 5_000)
        s.soTimeout = 5_000
        s.tcpNoDelay = true
        val out = s.getOutputStream()
        val inp = s.getInputStream()
        out.write(MqttCodec.connect(clientId, user, password, BarTopics.will, keepAliveSec))
        out.flush()
        val ack = ByteArray(4)
        readFully(inp, ack)
        val code = MqttCodec.connackCode(ack) ?: throw java.io.IOException("no CONNACK")
        if (code != 0) throw AuthRefused(MqttCodec.connackReason(code))
        s.soTimeout = 0
        connected = true
        hadSession = true
        _status.value = "connected to $host:$port"
        // Drain anything queued before connect: the retained replay below covers it.
        while (outbox.tryReceive().isSuccess) { /* drop */ }
        write(out, BarTopics.online())
        retained.values.filter { it.topic != BarTopics.STATUS }.forEach { write(out, it) }
        out.flush()

        // Reader: PINGRESP and anything else the broker sends; EOF means the link is gone.
        val reader = scope.launch {
            val buf = ByteArray(256)
            try { while (inp.read(buf) >= 0) { /* ignore */ } } catch (_: Exception) {}
            connected = false
            outbox.trySend(MqttMsg("", "", false)) // wake the writer
        }
        try {
            while (connected) {
                val m = withTimeoutOrNull(keepAliveSec * 1000L / 2) { outbox.receive() }
                if (!connected) break
                if (m == null) out.write(MqttCodec.PINGREQ) else if (m.topic.isNotEmpty()) write(out, m)
                out.flush()
            }
        } finally {
            reader.cancel()
        }
    }

    private fun write(out: OutputStream, m: MqttMsg) = out.write(MqttCodec.publish(m.topic, m.payload, m.retain))

    private fun readFully(inp: InputStream, b: ByteArray) {
        var n = 0
        while (n < b.size) {
            val r = inp.read(b, n, b.size - n)
            if (r < 0) throw java.io.EOFException("broker closed")
            n += r
        }
    }
}
