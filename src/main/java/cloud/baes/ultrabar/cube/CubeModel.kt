package cloud.baes.ultrabar.cube

import cloud.baes.ultrabar.core.Alert
import cloud.baes.ultrabar.core.Alerts
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Severity
import cloud.baes.ultrabar.ha.EntityMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The VivoCube as an info cube (B9, Bae: "show next alarm and calendar info, hold to stop the
 * alarm in the morning, washing and intercom alerts, hold to unlock"). One card at a time, the
 * first that applies:
 *
 *   a. Door    the intercom rang in the last 60 s (latest event is a ring). Hold = let in.
 *   b. Alarm   the house work alarm is ringing or snoozed. Hold = stop for today, tap = snooze.
 *   c. Alert   leak, intruder, lock jammed, door left unlocked (Alerts.kt rules), then washing's done.
 *              Tap = dismiss on the cube only (HA's flags are untouched).
 *   d. Idle    next alarm + the next two calendar events today or tomorrow.
 *
 * Each card has a fixed VivoCube layer, so with :7431 pairing the cube holds all six at once and
 * a ring or an alarm is a property 9 switch, not an upload ([InfoCube]).
 */
enum class CardKind(val layer: Int, val id: String) {
    IDLE(1, "idle"), DOOR(2, "door"), ALARM(3, "alarm"), WASHER(4, "washer"), ALERT(5, "alert"), DONE(6, "done");
    /** Widget id in that layer (the vendor's layer*100+1 convention, as in B7). */
    val widget: Int get() = layer * 100 + 1
}

/** What the idle card shows, already as text (equal views = no re-upload). */
data class IdleView(
    val alarmTime: String?,
    val alarmLine: String,
    val phoneLine: String?,
    val events: List<EventLine>,
    val emptyEvents: String = "Nothing on today or tomorrow",
)

data class EventLine(val whenText: String, val title: String)

sealed interface CubeCard {
    val kind: CardKind
    data class Idle(val view: IdleView) : CubeCard { override val kind = CardKind.IDLE }
    data object Door : CubeCard { override val kind = CardKind.DOOR }
    data object Alarm : CubeCard { override val kind = CardKind.ALARM }
    data class Washer(val key: String) : CubeCard { override val kind = CardKind.WASHER }
    data class AlertCard(val key: String, val title: String, val message: String, val loud: Boolean) : CubeCard { override val kind = CardKind.ALERT }
    data object Done : CubeCard { override val kind = CardKind.DONE }
}

data class CalEvent(val startMs: Long, val endMs: Long, val allDay: Boolean, val title: String)

object CubeLogic {
    /** Hold-to-let-in only works this long after the ring (Bae, B9). HA's script checks it again. */
    const val DOOR_WINDOW_MS = 60_000L

    private val hhmm = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
    private val dow = DateTimeFormatter.ofPattern("EEE", Locale.UK)

    fun ringAt(e: EntityMap): Long? = Alerts.lastRing(e)

    /** Ring age in ms if the intercom is in its let-in window, else null. */
    fun doorWindow(e: EntityMap, now: Long): Long? = ringAt(e)?.let { now - it }?.takeIf { it in -5_000..DOOR_WINDOW_MS }

    fun alarmActive(e: EntityMap): Boolean =
        e[E.ALARM_RINGING]?.isOn == true || e[E.ALARM_SNOOZE_TIMER]?.state == "active"

    fun decide(e: EntityMap, events: List<CalEvent>, now: Long, zone: ZoneId, dismissed: Set<String>): CubeCard {
        if (doorWindow(e, now) != null) return CubeCard.Door
        if (alarmActive(e)) return CubeCard.Alarm
        val alerts = Alerts.active(e, now, zone).filter { it.id != "doorbell" && it.key !in dismissed }
        alerts.firstOrNull { it.id != "washer" }?.let { a -> return alertCard(a) }
        alerts.firstOrNull { it.id == "washer" }?.let { return CubeCard.Washer(it.key) }
        return CubeCard.Idle(idle(e, events, now, zone))
    }

    private fun alertCard(a: Alert) = CubeCard.AlertCard(a.key, a.title, a.message, a.severity == Severity.ALARM)

    fun dayLabel(t: Long, now: Long, zone: ZoneId): String {
        val d = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (ChronoUnit.DAYS.between(today, d)) {
            0L -> "Today"
            1L -> "Tomorrow"
            else -> d.format(dow)
        }
    }

    fun time(t: Long, zone: ZoneId): String = Instant.ofEpochMilli(t).atZone(zone).format(hhmm)

    /** The house's next work alarm (packages/work_alarms.yaml), honouring the master switch and "off for today". */
    fun houseAlarm(e: EntityMap, now: Long, zone: ZoneId): Long? {
        if (e[E.WORK_ALARMS_ENABLED]?.state == "off") return null
        val offToday = e[E.WORK_ALARMS_OFF_TODAY]?.isOn == true
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return E.WORK_ALARMS.mapNotNull { id -> Alerts.parseTime(e[id]?.state) }
            .filter { it > now }
            .filterNot { offToday && Instant.ofEpochMilli(it).atZone(zone).toLocalDate() == today }
            .minOrNull()
    }

    fun phoneAlarm(e: EntityMap, now: Long): Long? = Alerts.parseTime(e[E.PHONE_NEXT_ALARM]?.state)?.takeIf { it > now }

    fun idle(e: EntityMap, events: List<CalEvent>, now: Long, zone: ZoneId): IdleView {
        val house = houseAlarm(e, now, zone)
        val phone = phoneAlarm(e, now)
        // Big time = the earlier one; the other (if different) on a small line.
        val (main, mainWho, other, otherWho) = when {
            house != null && (phone == null || house <= phone) -> Quad(house, "house alarm", phone, "Phone")
            phone != null -> Quad(phone, "phone alarm", house, "House")
            else -> Quad(null, "", null, "")
        }
        val alarmLine = main?.let { "${dayLabel(it, now, zone)} · $mainWho" } ?: "No alarm set"
        val otherLine = other?.takeIf { it != main }?.let { "$otherWho · ${dayLabel(it, now, zone)} ${time(it, zone)}" }
        return IdleView(main?.let { time(it, zone) }, alarmLine, otherLine, nextEvents(events, now, zone).map { ev ->
            val day = dayLabel(ev.startMs.coerceAtLeast(now), now, zone)
            EventLine(if (ev.allDay) "$day · all day" else if (ev.startMs <= now) "Now · till ${time(ev.endMs, zone)}" else "$day ${time(ev.startMs, zone)}", ev.title)
        })
    }

    private data class Quad(val a: Long?, val b: String, val c: Long?, val d: String)

    /** The next two events that haven't ended and start before the end of tomorrow. */
    fun nextEvents(events: List<CalEvent>, now: Long, zone: ZoneId, max: Int = 2): List<CalEvent> {
        val end = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        return events.filter { it.endMs > now && it.startMs < end }
            .sortedWith(compareBy<CalEvent> { it.startMs }.thenBy { if (it.allDay) 1 else 0 })
            .distinctBy { it.startMs to it.title }
            .take(max)
    }

    /**
     * calendar.get_events response (`{"calendar.x": {"events": [{start, end, summary}]}}`) to
     * events. Dates without a time are all-day (end exclusive), times carry their offset.
     */
    fun parseEvents(resp: JsonObject?, zone: ZoneId): List<CalEvent> {
        if (resp == null) return emptyList()
        return resp.values.flatMap { cal ->
            ((cal as? JsonObject)?.get("events") as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
                val s = str("start") ?: return@mapNotNull null
                val en = str("end") ?: s
                val title = str("summary")?.trim()?.ifEmpty { null } ?: "Busy"
                if (s.contains('T')) {
                    val a = runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull() ?: return@mapNotNull null
                    val b = runCatching { OffsetDateTime.parse(en).toInstant().toEpochMilli() }.getOrNull() ?: a
                    CalEvent(a, b, false, title)
                } else {
                    val a = runCatching { LocalDate.parse(s).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull() ?: return@mapNotNull null
                    val b = runCatching { LocalDate.parse(en).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull() ?: (a + 86_400_000L)
                    CalEvent(a, b, true, title)
                }
            }
        }
    }
}
