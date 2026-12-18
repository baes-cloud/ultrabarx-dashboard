package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.EntityMap
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Severity { ALARM, WARNING, INFO }

/** A sound the bar may play when an alert first shows (only if "Alert sounds" is on). */
/**
 * Loudness order matters: the loudest fresh alert's sound wins. CHIME_SOFT = a chime in quiet hours.
 * DOORBELL = the intercom ring (your own clip, or the chime), DOORBELL_SOFT = the same in quiet hours.
 */
enum class AlertSound { NONE, CHIME_SOFT, CHIME, DOORBELL_SOFT, DOORBELL, ALARM }

/**
 * A button on an alert card. Calls a package [button] or a [service] on [entity].
 * [holdMs] > 0 means an on-screen hold, never a tap and never a hardware key (Let in).
 * [dismisses] hides the card once the action is sent.
 */
data class AlertAction(
    val label: String,
    val button: String? = null,
    val service: String? = null,
    val entity: String? = null,
    val holdMs: Long = 0,
    val dismisses: Boolean = false,
    /** Visually secondary (outlined/subtle) so it never competes with the primary action. */
    val secondary: Boolean = false,
)

/**
 * One card. [key] is id + when it started, so dismissing one doesn't hide the next occurrence.
 * [snoozeMs]: Dismiss hides it this long and it comes back if still true; null = hidden until
 * it happens again. [wakes] = it ends the screensaver when it appears. [cameras] are HA camera
 * entities the card can show (first = default).
 */
data class Alert(
    val id: String,
    val key: String,
    val severity: Severity,
    val title: String,
    val message: String,
    val actions: List<AlertAction> = emptyList(),
    val cameras: List<String> = emptyList(),
    val wakes: Boolean = true,
    val sound: AlertSound = AlertSound.NONE,
    val snoozeMs: Long? = null,
)

/**
 * Alert rules: pure functions of the entity map and the time, so they unit-test without HA.
 *
 *  Leak        binary_sensor.laundry_water_leak on. Alarm. Dismiss = 5 min snooze
 *              while still wet. Clears itself when the sensor reads dry.
 *  Intruder    input_boolean.intruder_alert_active on (HA clears it). "All clear" turns it off.
 *  Doorbell    event.comelit_intercom_doorbell_2 with event_type "ring" in the last 2 min
 *              (call_ended / internal_call replace it, so the card goes when the call ends).
 *              Shows the entrance camera (front door cam one tap away). "Let in" is an
 *              on-screen hold that runs script.intercom_let_in, only within 3 min of the ring
 *              (the same window HA's own notification action uses).
 *  Lock jammed lock.front_door jammed. "Lock it" retries via button.ultrabar_lock_door.
 *  Door        lock unlocked for 5 min, or the lock's own unlocked alarm, unless "keep unlocked",
 *              "unlock hold" or a tag grace is on. No Lock button while the door stands open
 *              (the bolt would jam); says "close it first" instead. Dismiss = 15 min snooze.
 *  Washer      input_boolean.washer_done on. Info only: no wake, no sound (HA already announces
 *              it on the Sonos); "Emptied" clears the flag the way HA's own Emptied button does.
 */
object Alerts {
    const val DOORBELL_SHOW_MS = 120_000L
    const val LET_IN_WINDOW_MS = 180_000L
    const val LEAK_SNOOZE_MS = 5 * 60_000L
    const val DOOR_SNOOZE_MS = 15 * 60_000L
    const val LET_IN_HOLD_MS = 1_200L

    private val hhmm = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
    fun localTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String = Instant.ofEpochMilli(ms).atZone(zone).format(hhmm)

    fun parseTime(s: String?): Long? = s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }

    /** When the intercom last rang (null if its latest event is not a ring). */
    fun lastRing(e: EntityMap): Long? {
        val bell = e[E.DOORBELL] ?: return null
        if (bell.attrString("event_type") != "ring") return null
        return parseTime(bell.state)
    }

    fun active(all: EntityMap, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Alert> {
        // Cached states from before HA answered must not raise a leak or door alert at boot.
        val e = if (all.values.any { it.stale }) all.filterValues { !it.stale } else all
        return rules(e, now, zone)
    }

    private fun rules(e: EntityMap, now: Long, zone: ZoneId): List<Alert> = buildList {
        e[E.LEAK]?.takeIf { it.isOn }?.let {
            add(Alert("leak", "leak@${it.lastChangedMs}", Severity.ALARM, "Water leak", "Leak sensor by the washing machine is wet",
                sound = AlertSound.ALARM, snoozeMs = LEAK_SNOOZE_MS))
        }
        e[E.INTRUDER]?.takeIf { it.isOn }?.let {
            add(Alert("intruder", "intruder@${it.lastChangedMs}", Severity.ALARM, "Intruder alert", "Radar saw someone while away mode was on",
                listOf(AlertAction("All clear", service = "input_boolean.turn_off", entity = E.INTRUDER, dismisses = true)),
                sound = AlertSound.ALARM, snoozeMs = LEAK_SNOOZE_MS))
        }
        lastRing(e)?.let { rang ->
            val age = now - rang
            if (age in -5_000..DOORBELL_SHOW_MS) {
                val actions = if (age <= LET_IN_WINDOW_MS) {
                    listOf(AlertAction("Let in", service = "script.turn_on", entity = E.LET_IN_SCRIPT, holdMs = LET_IN_HOLD_MS, dismisses = true))
                } else emptyList()
                add(Alert("doorbell", "doorbell@$rang", Severity.WARNING, "Someone's at the door",
                    "Building entrance rang at ${localTime(rang, zone)}", actions,
                    cameras = listOf(E.DOORBELL_CAMERA, E.FRONT_DOOR_CAMERA), sound = AlertSound.DOORBELL))
            }
        }
        val lock = e[E.LOCK]
        if (lock?.state == "jammed") {
            add(Alert("jammed", "jammed@${lock.lastChangedMs}", Severity.WARNING, "Front door lock jammed", "The bolt didn't finish moving",
                listOf(AlertAction("Lock it", button = E.LOCK_BUTTON)), sound = AlertSound.CHIME, snoozeMs = DOOR_SNOOZE_MS))
        }
        if (lock?.state == "unlocked") {
            val since = lock.lastChangedMs ?: now
            val lockAlarm = e[E.LOCK_UNLOCKED_ALARM]?.isOn == true
            val suppressed = e[E.KEEP_UNLOCKED]?.isOn == true || e[E.UNLOCK_HOLD]?.isOn == true || e[E.TAG_GRACE]?.isOn == true
            if (lockAlarm || (!suppressed && now - since >= E.DOOR_UNLOCKED_ALERT_MS)) {
                val min = ((now - since) / 60_000).toInt().coerceAtLeast(0)
                val open = e[E.FRONT_DOOR_OPEN]?.isOn == true
                val actions = buildList {
                    if (!open) add(AlertAction("Lock it", button = E.LOCK_BUTTON, dismisses = true))
                    add(AlertAction("Keep unlocked", service = "input_boolean.turn_on", entity = E.KEEP_UNLOCKED, dismisses = true, secondary = true))
                }
                add(Alert("door", "door@$since", Severity.WARNING, "Front door unlocked",
                    "Unlocked for $min min" + if (open) " · door is open, close it first" else "",
                    actions, sound = AlertSound.CHIME, snoozeMs = DOOR_SNOOZE_MS))
            }
        }
        e[E.WASHER_DONE]?.takeIf { it.isOn }?.let {
            val at = it.lastChangedMs?.let { ms -> " at ${localTime(ms, zone)}" } ?: ""
            add(Alert("washer", "washer@${it.lastChangedMs}", Severity.INFO, "Washing's done", "Finished$at, ready to hang out",
                listOf(AlertAction("Emptied", service = "input_boolean.turn_off", entity = E.WASHER_DONE, dismisses = true)),
                wakes = false, sound = AlertSound.NONE))
        }
    }.sortedBy { it.severity.ordinal } // alarm first; stable within a severity
}

/**
 * What the user has done with alerts: dismissals (snoozed or for good) and which ones are new,
 * so a newly shown (or resurfaced) alert can wake the screen and chime exactly once.
 */
class AlertBook {
    private val dismissedUntil = HashMap<String, Long>()
    private var shown: Set<String> = emptySet()

    data class Update(val visible: List<Alert>, val fresh: List<Alert>)

    fun dismiss(a: Alert, now: Long) {
        dismissedUntil[a.key] = a.snoozeMs?.let { now + it } ?: Long.MAX_VALUE
    }

    fun update(active: List<Alert>, now: Long): Update {
        val activeKeys = active.mapTo(HashSet()) { it.key }
        dismissedUntil.keys.retainAll(activeKeys) // a cleared alert forgets its dismissal
        val visible = active.filter { (dismissedUntil[it.key] ?: 0L) <= now }
        val fresh = visible.filter { it.key !in shown }
        shown = visible.mapTo(HashSet()) { it.key }
        return Update(visible, fresh)
    }
}
