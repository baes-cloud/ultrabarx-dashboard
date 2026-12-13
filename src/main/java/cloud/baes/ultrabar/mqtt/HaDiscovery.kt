package cloud.baes.ultrabar.mqtt

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Home Assistant MQTT discovery for the bar: ONE retained device message
 * (`homeassistant/device/ultrabar_x_club/config`, HA 2024.11+; HA here is 2026.12) with every
 * entity under the device "UltraBar X (Club)".
 *
 * The first seven entities keep the unique_ids and entity ids of the YAML in ha/ultrabar.yaml
 * (W2), so when that `mqtt:` block is removed HA hands the same registry entries (and history)
 * to the discovered ones. While the YAML block is still loaded HA logs "unique_id already
 * exists" for those seven and keeps the YAML ones; the new ones work either way.
 *
 * Everything but "online" is unavailable while `ultrabar/status` is offline (the will).
 */
object HaDiscovery {
    const val TOPIC = "homeassistant/device/ultrabar_x_club/config"
    const val DEVICE_ID = "ultrabar_x_club"

    /** SenseCube tap event types: LineOS reports pattern 0..3 so far (Tap Rhythm modes 1..5 exist). */
    val TAP_TYPES = listOf("wake") + (0..5).map { "pattern_$it" } + "other"
    val PRESS_TYPES = listOf("tap", "double", "hold", "unknown")

    private fun s(v: String) = JsonPrimitive(v)

    private fun comp(platform: String, key: String, name: String, topic: String, vararg extra: Pair<String, Any>, avail: Boolean = true): Pair<String, JsonObject> =
        key to buildJsonObject {
            put("p", s(platform))
            put("name", s(name))
            put("unique_id", s(key))
            put("default_entity_id", s("$platform.$key"))
            put("state_topic", s(topic))
            if (avail) {
                put("availability_topic", s(BarTopics.STATUS))
                put("payload_available", s(BarTopics.ONLINE))
                put("payload_not_available", s(BarTopics.OFFLINE))
            }
            extra.forEach { (k, v) -> put(k, toJson(v)) }
        }

    private fun toJson(v: Any): JsonElement = when (v) {
        is JsonElement -> v
        is String -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is List<*> -> JsonArray(v.map { toJson(it!!) })
        else -> JsonPrimitive(v.toString())
    }

    fun config(swVersion: String): JsonObject {
        val diag = "entity_category" to "diagnostic"
        val comps = listOf(
            // Same ids as ha/ultrabar.yaml's mqtt: block (W2), so nothing gets renamed.
            comp("binary_sensor", "ultrabar_online", "online", BarTopics.STATUS,
                "payload_on" to BarTopics.ONLINE, "payload_off" to BarTopics.OFFLINE, "device_class" to "connectivity", avail = false),
            comp("binary_sensor", "ultrabar_sensecube_presence", "SenseCube presence", BarTopics.PRESENCE,
                "payload_on" to "ON", "payload_off" to "OFF", "device_class" to "occupancy"),
            comp("sensor", "ultrabar_page", "page", BarTopics.PAGE, "icon" to "mdi:page-layout-body"),
            comp("sensor", "ultrabar_last_used", "last used", BarTopics.LAST_USED,
                "device_class" to "timestamp", "icon" to "mdi:gesture-tap", avail = false),
            comp("sensor", "ultrabar_sensecube_lux", "SenseCube illuminance", BarTopics.LUX,
                "device_class" to "illuminance", "unit_of_measurement" to "lx", "state_class" to "measurement"),
            comp("sensor", "ultrabar_sensecube_temperature", "SenseCube temperature", BarTopics.TEMPERATURE,
                "device_class" to "temperature", "unit_of_measurement" to "°C", "state_class" to "measurement", "suggested_display_precision" to 1),
            comp("sensor", "ultrabar_sensecube_humidity", "SenseCube humidity", BarTopics.HUMIDITY,
                "device_class" to "humidity", "unit_of_measurement" to "%", "state_class" to "measurement"),
            // New in B9.
            comp("sensor", "ultrabar_sensecube_noise", "SenseCube noise", BarTopics.NOISE,
                "device_class" to "sound_pressure", "unit_of_measurement" to "dB", "state_class" to "measurement"),
            comp("sensor", "ultrabar_sensecube_proximity_raw", "SenseCube radar raw", BarTopics.PROXIMITY_RAW,
                "icon" to "mdi:radar", diag),
            comp("sensor", "ultrabar_sensecube_proximity_rate", "SenseCube radar triggers", BarTopics.PROXIMITY_RATE,
                "icon" to "mdi:radar", "unit_of_measurement" to "/min", "state_class" to "measurement", diag),
            comp("event", "ultrabar_sensecube_tap", "SenseCube tap", BarTopics.TAP,
                "event_types" to TAP_TYPES, "icon" to "mdi:gesture-tap-button"),
            comp("event", "ultrabar_vivocube_press", "VivoCube press", BarTopics.CUBE_PRESS,
                "event_types" to PRESS_TYPES, "icon" to "mdi:gesture-tap-hold"),
            comp("sensor", "ultrabar_vivocube_card", "VivoCube card", BarTopics.CUBE_CARD,
                "icon" to "mdi:cube-outline", diag),
        )
        return buildJsonObject {
            put("device", buildJsonObject {
                put("identifiers", JsonArray(listOf(s(DEVICE_ID))))
                put("name", s("UltraBar X (Club)"))
                put("manufacturer", s("Sanytron"))
                put("model", s("UltraBar X"))
                if (swVersion.isNotBlank()) put("sw_version", s("BÆO Bar $swVersion"))
            })
            put("origin", buildJsonObject { put("name", s("BÆO Bar")); if (swVersion.isNotBlank()) put("sw_version", s(swVersion)) })
            put("components", JsonObject(comps.toMap()))
        }
    }

    fun message(swVersion: String) = MqttMsg(TOPIC, config(swVersion).toString(), retain = true)
}
