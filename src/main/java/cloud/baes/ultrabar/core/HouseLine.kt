package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.EntityMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class LineLevel { BAD, WARN, INFO, OK }

data class StatusItem(val level: LineLevel, val text: String)

/**
 * The quiet status line beside the BÆOHUB wordmark. Something on your side (a script, an automation, a template sensor; see ha/README.md)
 * posts sensor.house_status with what is wrong or wants doing (services, backups, disks, updates); the bar
 * adds what it can see first-hand, so those show at once: its own link to HA, the alert cards (which stay
 * here after being dismissed), and Zigbee2MQTT / the broker.
 */
object HouseLine {
    /** Repost at least every 5 min; past this the sender has died, and an old "ok" would be a lie. */
    const val AGENT_SILENT_MS = 20 * 60_000L
    /** An HA restart drops the bridge sensor for a moment. */
    const val BRIDGE_GRACE_MS = 2 * 60_000L
    val ALL_OK = StatusItem(LineLevel.OK, "all systems ok")

    fun items(e: EntityMap, conn: ConnState, now: Long): List<StatusItem> {
        when (conn) {
            ConnState.DISCONNECTED, ConnState.ERROR -> return listOf(StatusItem(LineLevel.BAD, "home assistant offline"))
            ConnState.AUTH_FAILED -> return listOf(StatusItem(LineLevel.BAD, "home assistant login failed"))
            ConnState.NOT_CONFIGURED -> return listOf(StatusItem(LineLevel.BAD, "home assistant not set up"))
            ConnState.CONNECTING, ConnState.AUTHENTICATING -> return listOf(StatusItem(LineLevel.INFO, "connecting to the house"))
            ConnState.CONNECTED, ConnState.DEMO -> Unit
        }
        val out = buildList {
            Alerts.active(e, now).forEach { a ->
                val level = when (a.severity) { Severity.ALARM -> LineLevel.BAD; Severity.WARNING -> LineLevel.WARN; Severity.INFO -> LineLevel.INFO }
                add(StatusItem(level, if (a.id == "washer") "washing done" else a.title.lowercase()))
            }
            e[E.ZIGBEE]?.takeIf { !it.stale && !it.isOn && now - (it.lastChangedMs ?: now) > BRIDGE_GRACE_MS }?.let {
                add(StatusItem(LineLevel.BAD, if (it.state == "off") "zigbee offline" else "mqtt offline"))
            }
            val house = e[E.HOUSE_STATUS]
            val checked = Alerts.parseTime(house?.attrString("checked"))
            if (house != null && (house.isUnavailable || (checked != null && now - checked > AGENT_SILENT_MS))) {
                add(StatusItem(LineLevel.INFO, "house status is stale"))
            } else {
                (house?.attributes?.get("items") as? JsonArray)?.forEach { i ->
                    val o = i as? JsonObject ?: return@forEach
                    val text = (o["text"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEach
                    val level = when ((o["level"] as? JsonPrimitive)?.contentOrNull) { "bad" -> LineLevel.BAD; "warn" -> LineLevel.WARN; else -> LineLevel.INFO }
                    add(StatusItem(level, text))
                }
            }
        }
        return out.distinctBy { it.text }.sortedBy { it.level.ordinal }.ifEmpty { listOf(ALL_OK) }
    }
}
