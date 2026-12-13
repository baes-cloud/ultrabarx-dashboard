package cloud.baes.ultrabar.cube

import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.ha.DemoHa
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class CubeLogicTest {
    private val zone = ZoneId.of("Australia/Sydney")
    /** Saturday 12 Dec 2026, 21:00 in Sydney. */
    private val now = LocalDateTime.of(2026, 12, 12, 21, 0).atZone(zone).toInstant().toEpochMilli()
    private fun local(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toOffsetDateTime().toString()

    private fun house(): DemoHa = DemoHa(emptyMap()).apply {
        set("sensor.work_alarm_1", local(14, 6, 50)); set("sensor.work_alarm_2", local(14, 7, 0)); set("sensor.work_alarm_wfh", "unknown")
        set(E.WORK_ALARMS_ENABLED, "on"); set(E.WORK_ALARMS_OFF_TODAY, "off")
        set(E.PHONE_NEXT_ALARM, "2026-12-13T20:10:00+00:00") // Mon 07:10 in Sydney
        set(E.ALARM_RINGING, "off"); set(E.ALARM_SNOOZE_TIMER, "idle"); set(E.WASHER_DONE, "off")
    }

    private fun ring(ha: DemoHa, agoMs: Long) = ha.set(E.DOORBELL, Instant.ofEpochMilli(now - agoMs).toString(), "event_type" to "ring")

    @Test fun idleShowsTheEarlierAlarmBigAndTheOtherSmall() {
        val v = CubeLogic.idle(house().entities.value, emptyList(), now, zone)
        assertEquals("06:50", v.alarmTime)
        assertEquals("Mon · house alarm", v.alarmLine)
        assertEquals("Phone · Mon 07:10", v.phoneLine)
        assertTrue(v.events.isEmpty())
    }

    @Test fun houseAlarmHonoursMasterSwitchAndOffToday() {
        val ha = house()
        ha.set(E.WORK_ALARMS_ENABLED, "off")
        assertNull(CubeLogic.houseAlarm(ha.entities.value, now, zone))
        val v = CubeLogic.idle(ha.entities.value, emptyList(), now, zone)
        assertEquals("07:10", v.alarmTime) // phone takes over
        assertEquals("Mon · phone alarm", v.alarmLine)
        // Off for today skips only today's alarm.
        val morning = LocalDateTime.of(2026, 12, 14, 6, 0).atZone(zone).toInstant().toEpochMilli()
        val h2 = house().apply { set(E.WORK_ALARMS_OFF_TODAY, "on") }
        assertNull(CubeLogic.houseAlarm(h2.entities.value, morning, zone))
    }

    @Test fun noAlarmAtAll() {
        val ha = DemoHa(emptyMap())
        val v = CubeLogic.idle(ha.entities.value, emptyList(), now, zone)
        assertNull(v.alarmTime); assertEquals("No alarm set", v.alarmLine); assertNull(v.phoneLine)
    }

    @Test fun doorCardOnlyWithinSixtySecondsOfARing() {
        val ha = house()
        ring(ha, 20_000)
        assertEquals(CubeCard.Door, CubeLogic.decide(ha.entities.value, emptyList(), now, zone, emptySet()))
        ring(ha, 61_000)
        assertTrue(CubeLogic.decide(ha.entities.value, emptyList(), now, zone, emptySet()) is CubeCard.Idle)
        // A call that ended is not a ring.
        ha.set(E.DOORBELL, Instant.ofEpochMilli(now - 5_000).toString(), "event_type" to "call_ended")
        assertNull(CubeLogic.doorWindow(ha.entities.value, now))
    }

    @Test fun priorityDoorThenAlarmThenAlertsThenWasherThenIdle() {
        val ha = house()
        ha.set(E.WASHER_DONE, "on")
        assertTrue(CubeLogic.decide(ha.entities.value, emptyList(), now, zone, emptySet()) is CubeCard.Washer)
        ha.set(E.LEAK, "on")
        val leak = CubeLogic.decide(ha.entities.value, emptyList(), now, zone, emptySet())
        assertTrue(leak is CubeCard.AlertCard && leak.loud && leak.title == "Water leak")
        ha.set(E.ALARM_SNOOZE_TIMER, "active")
        assertEquals(CubeCard.Alarm, CubeLogic.decide(ha.entities.value, emptyList(), now, zone, emptySet()))
        ring(ha, 1_000)
        assertEquals(CubeCard.Door, CubeLogic.decide(ha.entities.value, emptyList(), now, zone, emptySet()))
    }

    @Test fun dismissedAlertsFallThrough() {
        val ha = house()
        ha.set(E.WASHER_DONE, "on")
        val w = CubeLogic.decide(ha.entities.value, emptyList(), now, zone, emptySet()) as CubeCard.Washer
        assertTrue(CubeLogic.decide(ha.entities.value, emptyList(), now, zone, setOf(w.key)) is CubeCard.Idle)
    }

    @Test fun calendarResponseParsesAndPicksTheNextTwo() {
        val resp = Json.parseToJsonElement("""
            {"calendar.work":{"events":[
               {"start":"${local(14, 8, 0)}","end":"${local(14, 16, 30)}","summary":"Office"},
               {"start":"${local(12, 20, 0)}","end":"${local(12, 22, 0)}","summary":"Dinner"}]},
             "calendar.birthdays":{"events":[{"start":"2026-12-13","end":"2026-12-14","summary":"Sam's birthday"}]},
             "calendar.family":{"events":[{"start":"${local(12, 18, 0)}","end":"${local(12, 19, 0)}","summary":"Over"}]}}
        """).jsonObject
        val ev = CubeLogic.parseEvents(resp, zone)
        assertEquals(4, ev.size)
        val next = CubeLogic.nextEvents(ev, now, zone)
        assertEquals(listOf("Dinner", "Sam's birthday"), next.map { it.title }) // "Over" ended, Monday is past tomorrow
        val v = CubeLogic.idle(house().entities.value, ev, now, zone)
        assertEquals(EventLine("Now · till 22:00", "Dinner"), v.events[0])
        assertEquals(EventLine("Tomorrow · all day", "Sam's birthday"), v.events[1])
    }

    @Test fun layersAndWidgets() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6), CardKind.entries.map { it.layer })
        assertEquals(201, CardKind.DOOR.widget)
    }
}
