package cloud.baes.ultrabar.mqtt

import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.input.BarLogEvent
import cloud.baes.ultrabar.input.ModuleEvent
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Where messages go: the real [MqttPublisher], or a list in tests. */
interface MqttSink {
    val status: StateFlow<String>
    fun start()
    fun publish(m: MqttMsg)
    fun onNetworkAvailable() {}
    fun stop()
}

/**
 * Feeds the bar's state to MQTT: the page on every change, last_used at most every
 * [lastUsedGapMs] (it changes on every knob detent), SenseCube readings through [SenseFilter]
 * (change thresholds + a per-topic gap). Swaps the connection when the broker settings change;
 * nothing in demo mode. Since B9 it also announces everything to HA with one retained
 * discovery message ([HaDiscovery]) on every (re)connect, and publishes what only the bar's
 * log shows ([log], from [cloud.baes.ultrabar.input.LogcatReader]): radar triggers (presence,
 * raw value, rate), SenseCube taps, and readings when the SDK has gone quiet. [extra] carries
 * the VivoCube's own messages (card, presses).
 */
class BarStatusReporter(
    private val scope: CoroutineScope,
    private val settings: StateFlow<Settings>,
    private val pages: Flow<Page>,
    private val interactions: Flow<Long>,
    private val sense: Flow<ModuleEvent.Sense>,
    private val log: Flow<BarLogEvent> = emptyFlow(),
    private val extra: Flow<MqttMsg> = emptyFlow(),
    private val swVersion: String = "",
    private val sinkFactory: (Settings) -> MqttSink = { s ->
        MqttPublisher(s.mqttHost.trim(), s.mqttPort, "ultrabar-club", s.mqttUser.trim(), s.mqttPassword)
    },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val lastUsedGapMs: Long = 10_000L,
    senseGapMs: Long = 10_000L,
) {
    companion object {
        /** Log readings only stand in when the SDK has sent none of that kind for this long. */
        const val SDK_QUIET_MS = 60_000L
        const val RATE_EVERY_MS = 60_000L
    }
    private var sink: MqttSink? = null
    private var sinkKey: List<Any>? = null
    private val filter = SenseFilter(senseGapMs)
    private val rawThrottle = TopicThrottle(senseGapMs)
    private val presence = PresenceTracker()
    private val lastSdk = HashMap<String, Long>()
    /** Retained messages from [extra] (the cube's card), replayed when the broker changes. */
    private val extraRetained = HashMap<String, MqttMsg>()
    private var lastRateAt = 0L
    private var lastRate: Int? = null
    private val usedThrottle = TopicThrottle(lastUsedGapMs)
    private var lastPage: Page? = null
    private val _status = MutableStateFlow("off")
    val status: StateFlow<String> = _status.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            settings.map { s -> if (s.mqttActive) listOf(s.mqttHost.trim(), s.mqttPort, s.mqttUser.trim(), s.mqttPassword) else null }
                .distinctUntilChanged().collect { key -> reconfigure(key) }
        }
        scope.launch { pages.distinctUntilChanged().collect { p -> lastPage = p; send(BarTopics.page(p)) } }
        // Throttles only see messages while a broker is configured, so nothing counts as "sent" into the void.
        scope.launch { interactions.collect { ms -> if (sink != null) usedThrottle.offer(BarTopics.lastUsed(ms, zone), clock())?.let(::send) } }
        scope.launch { sense.collect { e -> onSdk(e) } }
        scope.launch { log.collect { e -> onLog(e) } }
        scope.launch { extra.collect { m -> if (m.retain) extraRetained[m.topic] = m; if (sink != null) send(m) } }
        scope.launch {
            while (isActive) {
                delay(1_000)
                val now = clock()
                (filter.due(now) + usedThrottle.due(now) + rawThrottle.due(now)).forEach(::send)
                presence.tick(now)?.let { sendPresence(it) }
                if (now - lastRateAt >= RATE_EVERY_MS && sink != null && lastRateAt > 0) {
                    val r = presence.perMinute(now)
                    if (r != lastRate) { lastRate = r; send(MqttMsg(BarTopics.PROXIMITY_RATE, r.toString(), retain = true)) }
                    lastRateAt = now
                }
            }
        }
    }

    private fun onSdk(e: ModuleEvent.Sense) {
        val now = clock()
        lastSdk[e.kind] = now
        if (e.kind == "presence") { e.present?.let { p -> presence.sdk(now, p)?.let { sendPresence(it) } }; return }
        if (sink != null) BarTopics.sense(e)?.let { m -> filter.offer(m, now)?.let(::send) }
    }

    private fun onLog(e: BarLogEvent) {
        val now = clock()
        when (e) {
            is BarLogEvent.Reading -> {
                val quiet = now - (lastSdk[e.kind] ?: Long.MIN_VALUE / 2) > SDK_QUIET_MS
                if (quiet && sink != null) BarTopics.sense(ModuleEvent.Sense(e.kind, e.value, unit = e.unit))?.let { m -> filter.offer(m, now)?.let(::send) }
            }
            is BarLogEvent.ProximityTrigger -> {
                if (lastRateAt == 0L) lastRateAt = now
                presence.trigger(now, e.raw)?.let { sendPresence(it) }
                if (sink != null) e.raw?.let { raw -> rawThrottle.offer(MqttMsg(BarTopics.PROXIMITY_RAW, raw, retain = true), now)?.let(::send) }
            }
            is BarLogEvent.SenseTap -> send(BarTopics.event(BarTopics.TAP, BarTopics.tapType(e.code), "code" to e.code, "raw" to e.raw))
            is BarLogEvent.ShockWake -> if (e.awake) send(BarTopics.event(BarTopics.TAP, "wake", "raw" to e.raw))
            else -> {}
        }
    }

    private fun sendPresence(p: Boolean) = send(MqttMsg(BarTopics.PRESENCE, if (p) "ON" else "OFF", retain = true))

    private fun reconfigure(key: List<Any>?) {
        if (key == sinkKey) return
        sinkKey = key
        sink?.stop()
        sink = null
        if (key == null) { _status.value = "off"; return }
        val s = sinkFactory(settings.value).also { sink = it }
        filter.reset()
        rawThrottle.reset()
        usedThrottle.reset()
        // Retained, so the publisher replays it on every reconnect and HA (re)learns the device.
        s.publish(HaDiscovery.message(swVersion))
        extraRetained.values.forEach { s.publish(it) }
        s.start()
        lastPage?.let { s.publish(BarTopics.page(it)) }
        presence.present?.let { s.publish(MqttMsg(BarTopics.PRESENCE, if (it) "ON" else "OFF", retain = true)) }
        scope.launch { s.status.collect { if (sink === s) _status.value = it } }
    }

    private fun send(m: MqttMsg) { sink?.publish(m) }

    fun onNetworkAvailable() { sink?.onNetworkAvailable() }

    fun stop() { sink?.stop(); sink = null; sinkKey = null }
}
