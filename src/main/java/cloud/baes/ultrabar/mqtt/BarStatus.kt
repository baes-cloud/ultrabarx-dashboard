package cloud.baes.ultrabar.mqtt

import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.input.ModuleEvent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/** One MQTT message. */
data class MqttMsg(val topic: String, val payload: String, val retain: Boolean)

/**
 * Topics and payloads, matching the MQTT entities in `ha/ultrabar.yaml`:
 *
 *   ultrabar/status                online / offline, retained, also the last will (offline)
 *   ultrabar/page                  Media, Climate, Blinds, Lights, TV, Apps (retained)
 *   ultrabar/last_used             ISO 8601 with offset (device_class timestamp), not retained
 *   ultrabar/sensecube/presence    ON / OFF (retained)
 *   ultrabar/sensecube/lux         whole lux (retained)
 *   ultrabar/sensecube/temperature °C, one decimal (the SenseCube reports °F; converted) (retained)
 *   ultrabar/sensecube/humidity    whole % (retained)
 *   ultrabar/sensecube/noise       dB, 10 s average (retained)                       B9
 *   ultrabar/sensecube/proximity_raw   last radar CAN data, hex, e.g. 0201 (retained, diagnostic)
 *   ultrabar/sensecube/proximity_rate  radar triggers in the last minute (retained, diagnostic)
 *   ultrabar/sensecube/tap         {"event_type": "pattern_0" | ... | "wake" | "other", "code", "raw"} (event)
 *   ultrabar/vivocube/press        {"event_type": "tap" | "double" | "hold" | "unknown", "card", "raw"} (event)
 *   ultrabar/vivocube/card         idle | door | alarm | washer | alert | done | off (retained, diagnostic)
 *
 * Since B9 Home Assistant learns all of them from one retained MQTT discovery message
 * ([HaDiscovery], device "UltraBar X (Club)"), with the same unique_ids the YAML had.
 */
object BarTopics {
    const val STATUS = "ultrabar/status"
    const val PAGE = "ultrabar/page"
    const val LAST_USED = "ultrabar/last_used"
    const val PRESENCE = "ultrabar/sensecube/presence"
    const val LUX = "ultrabar/sensecube/lux"
    const val TEMPERATURE = "ultrabar/sensecube/temperature"
    const val HUMIDITY = "ultrabar/sensecube/humidity"
    const val NOISE = "ultrabar/sensecube/noise"
    const val PROXIMITY_RAW = "ultrabar/sensecube/proximity_raw"
    const val PROXIMITY_RATE = "ultrabar/sensecube/proximity_rate"
    const val TAP = "ultrabar/sensecube/tap"
    const val CUBE_PRESS = "ultrabar/vivocube/press"
    const val CUBE_CARD = "ultrabar/vivocube/card"
    const val ONLINE = "online"
    const val OFFLINE = "offline"

    val will = MqttCodec.Will(STATUS, OFFLINE, retain = true, qos = 1)

    fun online() = MqttMsg(STATUS, ONLINE, retain = true)
    fun offline() = MqttMsg(STATUS, OFFLINE, retain = true)
    /** Lowercase, as ha/ultrabar.yaml documents: media | climate | blinds | lights | tv | apps. */
    fun page(p: Page) = MqttMsg(PAGE, p.name.lowercase(java.util.Locale.ROOT), retain = true)

    private val iso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withLocale(Locale.ROOT)
    fun lastUsed(ms: Long, zone: ZoneId = ZoneId.systemDefault()) =
        MqttMsg(LAST_USED, Instant.ofEpochMilli(ms).truncatedTo(ChronoUnit.SECONDS).atZone(zone).format(iso), retain = false)

    /** SenseCube reading to its message, or null if it carries no usable value. */
    fun sense(e: ModuleEvent.Sense): MqttMsg? = when (e.kind) {
        "presence" -> e.present?.let { MqttMsg(PRESENCE, if (it) "ON" else "OFF", retain = true) }
        "illuminance" -> e.value?.takeIf { it.isFinite() && it >= 0 }?.let { MqttMsg(LUX, it.roundToInt().toString(), retain = true) }
        "temperature" -> e.value?.takeIf { it.isFinite() }?.let { v ->
            val c = if (e.unit?.contains("F", ignoreCase = true) == true) (v - 32.0) * 5.0 / 9.0 else v
            MqttMsg(TEMPERATURE, String.format(Locale.ROOT, "%.1f", c), retain = true)
        }
        "humidity" -> e.value?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { MqttMsg(HUMIDITY, it.roundToInt().toString(), retain = true) }
        "noise" -> e.value?.takeIf { it.isFinite() && it in 0.0..200.0 }?.let { MqttMsg(NOISE, it.roundToInt().toString(), retain = true) }
        else -> null
    }

    /** HA event entity payload: event_type plus attributes. Never retained (an event, not a state). */
    fun event(topic: String, type: String, vararg attrs: Pair<String, Any?>): MqttMsg {
        val o = kotlinx.serialization.json.buildJsonObject {
            put("event_type", kotlinx.serialization.json.JsonPrimitive(type))
            attrs.forEach { (k, v) ->
                when (v) {
                    null -> {}
                    is Number -> put(k, kotlinx.serialization.json.JsonPrimitive(v))
                    is Boolean -> put(k, kotlinx.serialization.json.JsonPrimitive(v))
                    else -> put(k, kotlinx.serialization.json.JsonPrimitive(v.toString()))
                }
            }
        }
        return MqttMsg(topic, o.toString(), retain = false)
    }

    /** SenseCube tap pattern N (LineOS "event:N") as an HA event type; 0..5 named, the rest "other". */
    fun tapType(code: Int): String = if (code in 0..5) "pattern_$code" else "other"
}

/**
 * Keeps the broker quiet: a topic is only republished when its payload changes, and at most
 * once per [minGapMs] (the latest value wins and goes out when the gap is up, via [due]).
 */
class TopicThrottle(private val minGapMs: Long) {
    private val lastSent = HashMap<String, Pair<String, Long>>()
    private val pending = LinkedHashMap<String, MqttMsg>()

    /** Returns the message to send now, or null (unchanged, or held back until [due]). */
    fun offer(m: MqttMsg, now: Long): MqttMsg? {
        val last = lastSent[m.topic]
        if (last != null && last.first == m.payload) { pending.remove(m.topic); return null }
        if (last != null && now - last.second < minGapMs) { pending[m.topic] = m; return null }
        lastSent[m.topic] = m.payload to now
        pending.remove(m.topic)
        return m
    }

    /** Held-back messages whose gap is over. */
    fun due(now: Long): List<MqttMsg> {
        val out = pending.values.filter { m -> now - (lastSent[m.topic]?.second ?: 0L) >= minGapMs }
        out.forEach { m -> pending.remove(m.topic); lastSent[m.topic] = m.payload to now }
        return out
    }

    /** After a reconnect everything retained is resent, so forget what was sent. */
    fun reset() { lastSent.clear() }
}
