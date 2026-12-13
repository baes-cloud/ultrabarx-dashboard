package cloud.baes.ultrabar.mqtt

import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.input.ModuleEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class MqttTest {
    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }

    @Test fun remainingLengthVarint() {
        assertArrayEquals(byteArrayOf(0), MqttCodec.remainingLength(0))
        assertArrayEquals(byteArrayOf(127), MqttCodec.remainingLength(127))
        assertArrayEquals(byteArrayOf(0x80.toByte(), 1), MqttCodec.remainingLength(128))
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0x7F), MqttCodec.remainingLength(16_383))
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x80.toByte(), 1), MqttCodec.remainingLength(16_384))
    }

    @Test fun publishRetainedStatus() {
        val m = BarTopics.online()
        // 0x31 = PUBLISH + retain, len 23 (2 + 15 + 6), topic "ultrabar/status" (15), payload "online"
        assertEquals("31 17 00 0f " + hex("ultrabar/status".toByteArray()) + " " + hex("online".toByteArray()),
            hex(MqttCodec.publish(m.topic, m.payload, m.retain)))
        assertEquals(0x30, MqttCodec.publish("a", "b", false)[0].toInt() and 0xFF)
    }

    @Test fun connectCarriesWillAndLogin() {
        val b = MqttCodec.connect("ultrabar-club", "bar", "pw", BarTopics.will, 60)
        assertEquals(0x10, b[0].toInt() and 0xFF)
        // variable header after fixed header (1 + 1 length byte here): 00 04 'MQTT' 04 flags 00 3c
        assertEquals("00 04 4d 51 54 54 04", hex(b.copyOfRange(2, 9)))
        val flags = b[9].toInt() and 0xFF
        assertEquals(0x80 or 0x40 or 0x20 or 0x08 or 0x04 or 0x02, flags) // user, pass, will retain, will QoS 1, will, clean
        assertEquals("00 3c", hex(b.copyOfRange(10, 12)))
        val s = String(b, Charsets.ISO_8859_1)
        assertTrue(s.contains("ultrabar-club") && s.contains("ultrabar/status") && s.contains("offline") && s.contains("bar") && s.contains("pw"))
        val anon = MqttCodec.connect("x", null, null, null)
        assertEquals(0x02, anon[9].toInt() and 0xFF)
    }

    @Test fun connack() {
        assertEquals(0, MqttCodec.connackCode(byteArrayOf(0x20, 2, 0, 0)))
        assertEquals(5, MqttCodec.connackCode(byteArrayOf(0x20, 2, 0, 5)))
        assertNull(MqttCodec.connackCode(byteArrayOf(0x30, 2, 0, 0)))
        assertEquals("bad user name or password", MqttCodec.connackReason(4))
    }

    @Test fun payloadsMatchHaUltrabarYaml() {
        assertEquals(MqttMsg("ultrabar/status", "offline", true), BarTopics.offline())
        assertEquals(MqttCodec.Will("ultrabar/status", "offline", true, 1), BarTopics.will)
        assertEquals(MqttMsg("ultrabar/page", "climate", true), BarTopics.page(Page.CLIMATE))
        val used = BarTopics.lastUsed(1_797_000_123_456L, ZoneId.of("Australia/Melbourne"))
        assertEquals("ultrabar/last_used", used.topic)
        assertEquals(false, used.retain)
        assertEquals(1_797_000_123_000L, OffsetDateTime.parse(used.payload).toInstant().toEpochMilli()) // timezone-aware, whole seconds
        assertTrue(used.payload.endsWith("+11:00"))
    }

    @Test fun senseCubePayloads() {
        assertEquals(MqttMsg("ultrabar/sensecube/presence", "ON", true), BarTopics.sense(ModuleEvent.Sense("presence", null, present = true)))
        assertEquals("OFF", BarTopics.sense(ModuleEvent.Sense("presence", null, present = false))!!.payload)
        assertEquals(MqttMsg("ultrabar/sensecube/lux", "122", true), BarTopics.sense(ModuleEvent.Sense("illuminance", 121.6, unit = "Lux")))
        // The SDK reports °F (README sample 74.66 °F); HA's sensor is °C.
        assertEquals(MqttMsg("ultrabar/sensecube/temperature", "23.7", true), BarTopics.sense(ModuleEvent.Sense("temperature", 74.66, unit = "°F")))
        assertEquals("21.5", BarTopics.sense(ModuleEvent.Sense("temperature", 21.5, unit = "°C"))!!.payload)
        assertEquals(MqttMsg("ultrabar/sensecube/humidity", "39", true), BarTopics.sense(ModuleEvent.Sense("humidity", 38.9, unit = "%")))
        assertNull(BarTopics.sense(ModuleEvent.Sense("presence", null, present = null)))
        assertNull(BarTopics.sense(ModuleEvent.Sense("humidity", 140.0)))
        assertNull(BarTopics.sense(ModuleEvent.Sense("wobble", 1.0)))
    }

    @Test fun throttleSendsChangesAtMostEveryGap() {
        val t = TopicThrottle(5_000)
        val a = MqttMsg("x", "1", true)
        assertEquals(a, t.offer(a, 0))
        assertNull(t.offer(a, 100)) // unchanged
        assertNull(t.offer(MqttMsg("x", "2", true), 1_000)) // too soon: held
        assertNull(t.offer(MqttMsg("x", "3", true), 2_000)) // latest wins
        assertTrue(t.due(4_000).isEmpty())
        assertEquals(listOf(MqttMsg("x", "3", true)), t.due(5_000))
        assertTrue(t.due(20_000).isEmpty())
    }

    private class ListSink : MqttSink {
        val sent = mutableListOf<MqttMsg>()
        var started = false
        var stopped = false
        override val status: StateFlow<String> = MutableStateFlow("fake")
        override fun start() { started = true }
        override fun publish(m: MqttMsg) { sent += m }
        override fun stop() { stopped = true }
    }

    @Test fun reporterPublishesOnlyOutsideDemoWithALogin() = runTest {
        val settings = MutableStateFlow(Settings(demo = true, mqttHost = "mqtt.local", mqttUser = "bar", mqttPassword = "pw"))
        val pages = MutableStateFlow(Page.MEDIA)
        val used = MutableStateFlow(0L)
        val sense = MutableSharedFlow<ModuleEvent.Sense>(extraBufferCapacity = 8)
        val sinks = mutableListOf<ListSink>()
        val r = BarStatusReporter(backgroundScope, settings, pages, used, sense, sinkFactory = { ListSink().also { sinks += it } },
            clock = { testScheduler.currentTime }, zone = ZoneId.of("UTC"))
        r.start(); runCurrent()
        assertTrue("never in demo mode", sinks.isEmpty())

        settings.value = settings.value.copy(demo = false); runCurrent()
        val s = sinks.single()
        assertTrue(s.started)
        assertTrue(s.sent.contains(BarTopics.page(Page.MEDIA)))
        pages.value = Page.BLINDS; runCurrent()
        assertEquals(BarTopics.page(Page.BLINDS), s.sent.last())
        sense.tryEmit(ModuleEvent.Sense("presence", null, present = true)); runCurrent()
        assertEquals(MqttMsg("ultrabar/sensecube/presence", "ON", true), s.sent.last())
        used.value = 1_000L; runCurrent()
        used.value = 2_000L; runCurrent()
        assertEquals(1, s.sent.count { it.topic == BarTopics.LAST_USED }) // throttled
        advanceTimeBy(11_000); runCurrent()
        assertEquals(2, s.sent.count { it.topic == BarTopics.LAST_USED }) // the latest goes out after the gap

        settings.value = settings.value.copy(mqttPassword = ""); runCurrent()
        assertTrue(s.stopped)
    }
}
