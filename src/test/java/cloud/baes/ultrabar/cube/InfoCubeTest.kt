package cloud.baes.ultrabar.cube

import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.ha.DemoHa
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class InfoCubeTest {
    private val zone = ZoneId.of("Australia/Sydney")
    private var now = LocalDateTime.of(2026, 12, 14, 6, 50).atZone(zone).toInstant().toEpochMilli()

    private class FakeTransport(override var paired: Boolean = false) : CubeTransport {
        val uploads = mutableListOf<ByteArray>()
        val layers = mutableListOf<Int>()
        var reply = UploadReply(200, "ok")
        override suspend fun upload(serial: String, pkg: ByteArray): UploadReply { uploads += pkg; return reply }
        override suspend fun showLayer(serial: String, layer: Int, widget: Int): Boolean { layers += layer; return true }
    }

    private val blank = CubeFace(CubeImage(1, 1, IntArray(1)), CubeImage(1, 1, IntArray(1)))
    private val audit = mutableListOf<String>()

    private fun setup(paired: Boolean, scope: kotlinx.coroutines.CoroutineScope): Triple<DemoHa, FakeTransport, InfoCube> {
        val ha = DemoHa(emptyMap()).apply {
            set(E.ALARM_RINGING, "off"); set(E.ALARM_SNOOZE_TIMER, "idle"); set(E.WASHER_DONE, "off")
            set(E.CUBE_LET_IN, "off"); set(E.CUBE_ALARM_STOP, "off")
        }
        val t = FakeTransport(paired)
        val cube = InfoCube(scope, ha, MutableStateFlow(Settings(demo = false, cubeSerial = "0000000000000001")), t, LeakGuard(budget = 40), render = { blank },
            clock = { now }, zone = { zone }, audit = { audit += it }, live = { true })
        return Triple(ha, t, cube)
    }

    private fun ring(ha: DemoHa, agoMs: Long) = ha.set(E.DOORBELL, Instant.ofEpochMilli(now - agoMs).toString(), "event_type" to "ring")

    @Test fun holdLetsInOnlyWithinTheWindowAndEveryRequestIsLogged() = runTest {
        val (ha, _, cube) = setup(false, backgroundScope)
        ring(ha, 10_000)
        cube.reconcile()
        assertEquals(CardKind.DOOR, cube.shown?.kind)
        now += 3_000 // past the upload settle time
        cube.onGesture(CubeGesture.TAP)
        assertTrue("a tap never lets in", ha.calls.none { it.service == "ultrabar_cube_let_in" })
        cube.onGesture(CubeGesture.HOLD)
        val call = ha.calls.single { it.service == "ultrabar_cube_let_in" }
        assertEquals("script", call.domain)
        assertEquals(13, call.data["ring_age_s"])
        assertTrue(audit.last().startsWith("let-in REQUESTED"))

        // 61 s after the ring the cube may still show Door (not re-rendered yet): refused anyway.
        ha.calls.clear()
        now += 60_000
        cube.onGesture(CubeGesture.HOLD)
        assertTrue(ha.calls.isEmpty())
        assertTrue(audit.last().startsWith("let-in REFUSED"))
    }

    @Test fun letInRefusedWithoutTheGatedScript() = runTest {
        val ha = DemoHa(emptyMap()) // ha/ultrabar_cube.yaml not deployed: no script.ultrabar_cube_let_in
        val cube = InfoCube(backgroundScope, ha, MutableStateFlow(Settings(demo = false, cubeSerial = "0000000000000001")), FakeTransport(), LeakGuard(), render = { blank },
            clock = { now }, zone = { zone }, audit = { audit += it }, live = { true })
        ring(ha, 5_000)
        cube.reconcile(); now += 3_000
        assertEquals(CardKind.DOOR, cube.shown?.kind)
        cube.onGesture(CubeGesture.HOLD)
        assertTrue(ha.calls.isEmpty())
        assertTrue(audit.last().contains("not in HA"))
    }

    @Test fun settingCanTurnHoldToLetInOff() = runTest {
        val ha = DemoHa(emptyMap()).apply { set(E.CUBE_LET_IN, "off") }
        val cube = InfoCube(backgroundScope, ha, MutableStateFlow(Settings(demo = false, cubeSerial = "0000000000000001", cubeLetIn = false)), FakeTransport(), LeakGuard(), render = { blank },
            clock = { now }, zone = { zone }, audit = { audit += it }, live = { true })
        ring(ha, 5_000)
        cube.reconcile(); now += 3_000
        cube.onGesture(CubeGesture.HOLD)
        assertTrue(ha.calls.isEmpty())
        assertTrue(audit.last().contains("off in Settings"))
    }

    @Test fun demoModeLeavesTheCubeAlone() = runTest {
        val ha = DemoHa(emptyMap())
        val t = FakeTransport()
        val cube = InfoCube(backgroundScope, ha, MutableStateFlow(Settings(demo = true)), t, LeakGuard(), render = { blank },
            clock = { now }, zone = { zone }, live = { true })
        cube.reconcile()
        assertTrue(t.uploads.isEmpty())
    }

    @Test fun alarmHoldStopsTapSnoozes() = runTest {
        val (ha, _, cube) = setup(false, backgroundScope)
        ha.set(E.ALARM_RINGING, "on")
        cube.reconcile(); now += 3_000
        assertEquals(CardKind.ALARM, cube.shown?.kind)
        cube.onGesture(CubeGesture.TAP)
        assertEquals("press", ha.calls.last().service); assertEquals(E.ALARM_SNOOZE, ha.calls.last().entityId)
        cube.onGesture(CubeGesture.HOLD)
        assertEquals("ultrabar_cube_alarm_stop", ha.calls.last().service)
        // A hold on the idle card does nothing.
        ha.calls.clear(); ha.set(E.ALARM_RINGING, "off"); ha.set(E.ALARM_SNOOZE_TIMER, "idle")
        now += 10_000; cube.reconcile(); now += 3_000
        assertEquals(CardKind.IDLE, cube.shown?.kind)
        cube.onGesture(CubeGesture.HOLD)
        assertTrue(ha.calls.isEmpty())
    }

    @Test fun unpairedUploadsOncePerCardChange() = runTest {
        val (ha, t, cube) = setup(false, backgroundScope)
        cube.reconcile(); now += 3_000; cube.reconcile()
        assertEquals(1, t.uploads.size) // idle, unchanged
        ha.set(E.WASHER_DONE, "on"); cube.reconcile()
        assertEquals(2, t.uploads.size)
        assertEquals(CardKind.WASHER, cube.shown?.kind)
        now += 3_000
        cube.onGesture(CubeGesture.TAP) // dismiss on the cube
        cube.reconcile()
        assertEquals(CardKind.IDLE, cube.shown?.kind)
        assertTrue(ha.calls.isEmpty()) // HA's washer flag untouched
    }

    @Test fun pairedSwitchesLayersInsteadOfUploading() = runTest {
        val (ha, t, cube) = setup(true, backgroundScope)
        cube.reconcile()
        assertEquals(1, t.uploads.size) // all six cards
        ring(ha, 1_000); now += 3_000; cube.reconcile()
        assertEquals(1, t.uploads.size)
        assertEquals(CardKind.DOOR.layer, t.layers.last())
        ha.set(E.DOORBELL, Instant.ofEpochMilli(now).toString(), "event_type" to "call_ended"); now += 1_000; cube.reconcile()
        assertEquals(CardKind.IDLE.layer, t.layers.last())
        assertEquals(1, t.uploads.size)
    }

    @Test fun failedUploadsBackOff() = runTest {
        val (_, t, cube) = setup(false, backgroundScope)
        t.reply = UploadReply(4, "")
        cube.reconcile(); now += 2_500; cube.reconcile()
        assertEquals(1, t.uploads.size) // waits 5 s
        now += 3_000; cube.reconcile()
        assertEquals(2, t.uploads.size)
        assertTrue(cube.status.value.line.contains("not on Wi-Fi"))
    }

    @Test fun pairedOverBudgetStillSwitchesStaticLayers() = runTest {
        val ha = DemoHa(emptyMap()).apply {
            set(E.ALARM_RINGING, "off"); set(E.ALARM_SNOOZE_TIMER, "idle"); set(E.WASHER_DONE, "off")
            set(E.CUBE_LET_IN, "off"); set(E.CUBE_ALARM_STOP, "off")
        }
        val t = FakeTransport(paired = true)
        val guard = LeakGuard(budget = 1)
        val cube = InfoCube(backgroundScope, ha, MutableStateFlow(Settings(demo = false, cubeSerial = "0000000000000001")), t, guard, render = { blank },
            clock = { now }, zone = { zone }, audit = { audit += it }, live = { true })
        cube.reconcile()
        assertEquals(1, t.uploads.size)
        cube.setEventsForTest(listOf(CalEvent(now + 60_000, now + 120_000, false, "Standup")))
        ring(ha, 1_000); now += 3_000
        cube.reconcile()
        assertEquals(1, t.uploads.size)
        assertEquals(CardKind.DOOR.layer, t.layers.last())
        assertEquals(CardKind.DOOR, cube.shown?.kind)
    }

    @Test fun unrenderedSecondCalendarEventDoesNotUpload() = runTest {
        val (_, t, cube) = setup(true, backgroundScope)
        val e1 = CalEvent(now + 3_600_000, now + 7_200_000, false, "First meeting")
        val e2 = CalEvent(now + 10_000_000, now + 13_600_000, false, "Second meeting")
        cube.setEventsForTest(listOf(e1, e2))
        cube.reconcile()
        assertEquals(1, t.uploads.size)
        now += 5_000
        cube.setEventsForTest(listOf(e1, e2.copy(title = "Changed second meeting")))
        cube.reconcile()
        assertEquals(1, t.uploads.size)
    }

    @Test fun reservesLastFiveUploadsForAlerts() = runTest {
        val ha = DemoHa(emptyMap()).apply {
            set(E.ALARM_RINGING, "off"); set(E.ALARM_SNOOZE_TIMER, "idle"); set(E.WASHER_DONE, "off")
        }
        val t = FakeTransport(paired = true)
        val guard = LeakGuard(budget = 10)
        repeat(5) { guard.counted() }
        val cube = InfoCube(backgroundScope, ha, MutableStateFlow(Settings(demo = false, cubeSerial = "0000000000000001")), t, guard, render = { blank },
            clock = { now }, zone = { zone }, live = { true })
        cube.reconcile()
        assertEquals(1, t.uploads.size)
        now += 5_000
        cube.setEventsForTest(listOf(CalEvent(now + 60_000, now + 120_000, false, "Routine")))
        cube.reconcile()
        assertEquals(1, t.uploads.size)
        now += 5_000
        ha.setAt(E.LEAK, "on", now)
        cube.reconcile()
        assertEquals(2, t.uploads.size)
        assertEquals(CardKind.ALERT, cube.shown?.kind)
    }
}
