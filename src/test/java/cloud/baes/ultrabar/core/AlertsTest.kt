package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.EntityMap
import cloud.baes.ultrabar.ha.EntityState
import cloud.baes.ultrabar.ha.toJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AlertsTest {
    private val zone = ZoneId.of("Australia/Melbourne")
    private val now = Instant.parse("2026-12-12T10:00:00Z").toEpochMilli()

    private fun st(id: String, state: String, changedAgoMs: Long = 0, stale: Boolean = false, vararg attrs: Pair<String, Any?>) =
        id to EntityState(id, state, JsonObject(attrs.associate { it.first to toJson(it.second) }), lastChangedMs = now - changedAgoMs, stale = stale)

    private fun quiet(): EntityMap = mapOf(
        st(E.LEAK, "off"), st(E.INTRUDER, "off"), st(E.WASHER_DONE, "off"), st(E.LOCK, "locked"),
        st(E.KEEP_UNLOCKED, "off"), st(E.UNLOCK_HOLD, "off"), st(E.TAG_GRACE, "off"), st(E.LOCK_UNLOCKED_ALARM, "off"),
        st(E.FRONT_DOOR_OPEN, "off"), st(E.DOORBELL, "2026-12-06T08:22:17.429+00:00", 0, false, "event_type" to "call_ended"),
    )

    private fun ring(agoMs: Long, type: String = "ring") =
        st(E.DOORBELL, Instant.ofEpochMilli(now - agoMs).toString(), 0, false, "event_type" to type)

    private fun active(e: EntityMap) = Alerts.active(e, now, zone)

    @Test fun quietHouseHasNoAlerts() = assertTrue(active(quiet()).isEmpty())

    @Test fun leakIsAnAlarmThatSnoozesAndChimes() {
        val a = active(quiet() + st(E.LEAK, "on", 1_000)).single()
        assertEquals("leak", a.id); assertEquals(Severity.ALARM, a.severity)
        assertEquals(AlertSound.ALARM, a.sound); assertTrue(a.wakes)
        assertEquals(Alerts.LEAK_SNOOZE_MS, a.snoozeMs)
    }

    @Test fun doorbellRingShowsCameraAndHoldToLetIn() {
        val a = active(quiet() + ring(30_000)).single()
        assertEquals("doorbell", a.id)
        assertEquals(listOf(E.DOORBELL_CAMERA, E.FRONT_DOOR_CAMERA), a.cameras)
        val letIn = a.actions.single()
        assertEquals("script.turn_on", letIn.service); assertEquals(E.LET_IN_SCRIPT, letIn.entity)
        assertTrue("Let in must be an on-screen hold", letIn.holdMs >= 1_000)
        assertTrue(letIn.dismisses)
        assertNull(a.snoozeMs) // dismissed until the next ring
        assertTrue(a.message.contains("20:59")) // 09:59:30 UTC = 20:59 in Melbourne (AEDT)
    }

    @Test fun doorbellGoesAfterTwoMinutesOrWhenTheCallEnds() {
        assertTrue(active(quiet() + ring(Alerts.DOORBELL_SHOW_MS + 1_000)).isEmpty())
        assertTrue(active(quiet() + ring(10_000, type = "call_ended")).isEmpty())
        assertTrue(active(quiet() + ring(10_000, type = "internal_call")).isEmpty())
    }

    @Test fun doorUnlockedOnlyAfterFiveMinutes() {
        assertTrue(active(quiet() + st(E.LOCK, "unlocked", 4 * 60_000)).isEmpty())
        val a = active(quiet() + st(E.LOCK, "unlocked", 6 * 60_000)).single()
        assertEquals("door", a.id)
        assertEquals(listOf("Lock it", "Keep unlocked"), a.actions.map { it.label })
        assertEquals(E.LOCK_BUTTON, a.actions[0].button)
        assertEquals(Alerts.DOOR_SNOOZE_MS, a.snoozeMs)
        assertTrue(a.message.contains("6 min"))
    }

    @Test fun keepUnlockedHoldOrTagGraceSuppressTheDoorAlert() {
        val late = quiet() + st(E.LOCK, "unlocked", 30 * 60_000)
        assertTrue(active(late + st(E.KEEP_UNLOCKED, "on")).isEmpty())
        assertTrue(active(late + st(E.UNLOCK_HOLD, "on")).isEmpty())
        assertTrue(active(late + st(E.TAG_GRACE, "on")).isEmpty())
    }

    @Test fun locksOwnUnlockedAlarmShowsAtOnceEvenWhenSuppressed() {
        val e = quiet() + st(E.LOCK, "unlocked", 60_000) + st(E.LOCK_UNLOCKED_ALARM, "on") + st(E.KEEP_UNLOCKED, "on")
        assertEquals("door", active(e).single().id)
    }

    @Test fun noLockButtonWhileTheDoorStandsOpen() {
        val a = active(quiet() + st(E.LOCK, "unlocked", 6 * 60_000) + st(E.FRONT_DOOR_OPEN, "on")).single()
        assertFalse(a.actions.any { it.label == "Lock it" })
        assertTrue(a.message.contains("close it first"))
    }

    @Test fun jammedLockOffersARetry() {
        val a = active(quiet() + st(E.LOCK, "jammed", 5_000)).single()
        assertEquals("jammed", a.id); assertEquals(E.LOCK_BUTTON, a.actions.single().button)
    }

    @Test fun washerIsQuietInfoWithEmptied() {
        val a = active(quiet() + st(E.WASHER_DONE, "on", 60_000)).single()
        assertEquals(Severity.INFO, a.severity)
        assertFalse(a.wakes); assertEquals(AlertSound.NONE, a.sound)
        assertEquals("input_boolean.turn_off", a.actions.single().service)
    }

    @Test fun alarmsSortFirst() {
        val e = quiet() + st(E.WASHER_DONE, "on") + ring(5_000) + st(E.LEAK, "on")
        assertEquals(listOf("leak", "doorbell", "washer"), active(e).map { it.id })
    }

    @Test fun cachedStatesBeforeHaAnswersRaiseNothing() {
        val e = quiet() + st(E.LEAK, "on", 1_000, stale = true) + st(E.LOCK, "unlocked", 60 * 60_000, stale = true)
        assertTrue(active(e).isEmpty())
    }

    @Test fun bookDismissForGoodSnoozeAndFreshOnce() {
        val book = AlertBook()
        val leak = active(quiet() + st(E.LEAK, "on", 1_000))
        val first = book.update(leak, now)
        assertEquals(1, first.fresh.size)
        assertTrue(book.update(leak, now + 1_000).fresh.isEmpty()) // fresh only once
        book.dismiss(leak.single(), now + 1_000)
        assertTrue(book.update(leak, now + 2_000).visible.isEmpty())
        val back = book.update(leak, now + 1_000 + Alerts.LEAK_SNOOZE_MS)
        assertEquals(1, back.visible.size); assertEquals(1, back.fresh.size) // resurfaces, chimes again

        val bell = active(quiet() + ring(1_000))
        book.update(bell, now)
        book.dismiss(bell.single(), now)
        assertTrue(book.update(bell, now + 60_000).visible.isEmpty()) // until the next ring
        val laterRing = ring(0).let { it.first to it.second.copy(state = Instant.ofEpochMilli(now + 90_000).toString()) }
        val next = Alerts.active(quiet() + laterRing, now + 90_000, zone)
        assertEquals(1, book.update(next, now + 90_000).fresh.size) // a new ring is a new card
    }
}
