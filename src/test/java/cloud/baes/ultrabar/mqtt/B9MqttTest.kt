package cloud.baes.ultrabar.mqtt

import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.input.BarLogEvent
import cloud.baes.ultrabar.input.ModuleEvent
import cloud.baes.ultrabar.input.QLinkReport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class B9MqttTest {
    @Test fun discoveryKeepsTheYamlIdsUnderOneDevice() {
        val m = HaDiscovery.message("1.9.0")
        assertEquals("homeassistant/device/ultrabar_x_club/config", m.topic)
        assertTrue(m.retain)
        val o = Json.parseToJsonElement(m.payload).jsonObject
        assertEquals("UltraBar X (Club)", o["device"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("ultrabar_x_club", o["device"]!!.jsonObject["identifiers"]!!.jsonArray[0].jsonPrimitive.content)
        val comps = o["components"]!!.jsonObject
        for (id in listOf("ultrabar_online", "ultrabar_sensecube_presence", "ultrabar_page", "ultrabar_last_used",
                "ultrabar_sensecube_lux", "ultrabar_sensecube_temperature", "ultrabar_sensecube_humidity",
                "ultrabar_sensecube_noise", "ultrabar_sensecube_proximity_raw", "ultrabar_sensecube_tap", "ultrabar_vivocube_press")) {
            val c = comps.values.map { it.jsonObject }.firstOrNull { it["unique_id"]?.jsonPrimitive?.content == id }
            assertTrue("missing $id", c != null)
        }
        val presence = comps.values.map { it.jsonObject }.first { it["unique_id"]!!.jsonPrimitive.content == "ultrabar_sensecube_presence" }
        assertEquals("occupancy", presence["device_class"]!!.jsonPrimitive.content)
        assertEquals("binary_sensor", presence["p"]!!.jsonPrimitive.content)
        val tap = comps.values.map { it.jsonObject }.first { it["unique_id"]!!.jsonPrimitive.content == "ultrabar_sensecube_tap" }
        assertTrue(tap["event_types"]!!.jsonArray.map { it.jsonPrimitive.content }.containsAll(listOf("wake", "pattern_0", "pattern_1")))
        assertTrue("no secrets in discovery", !m.payload.contains("password", ignoreCase = true))
    }

    @Test fun senseFilterSendsOnlyMeaningfulChanges() {
        val f = SenseFilter(minGapMs = 10_000, noiseWindowMs = 10_000)
        val t = { v: String -> MqttMsg(BarTopics.TEMPERATURE, v, true) }
        assertEquals("23.0", f.offer(t("23.0"), 0)!!.payload)
        assertNull(f.offer(t("23.1"), 20_000)) // under 0.2
        val f2 = SenseFilter()
        f2.offer(t("23.0"), 0)
        assertNull(f2.offer(t("23.5"), 1_000)) // moved, but inside the gap: held
        assertEquals(listOf("23.5"), f2.due(10_000).map { it.payload })
        // Noise: averaged over the window, then only a 3 dB move counts.
        listOf(30, 32, 34).forEachIndexed { i, v -> assertNull(f2.offer(MqttMsg(BarTopics.NOISE, "$v", true), 20_000L + i)) }
        assertEquals(listOf("32"), f2.due(30_000).filter { it.topic == BarTopics.NOISE }.map { it.payload })
        f2.offer(MqttMsg(BarTopics.NOISE, "33", true), 31_000)
        assertTrue(f2.due(45_000).none { it.topic == BarTopics.NOISE })
    }

    @Test fun presenceHoldsFifteenSecondsAfterTheLastTrigger() {
        val p = PresenceTracker()
        assertNull(p.tick(0)) // nothing heard: no invented OFF
        assertEquals(true, p.trigger(1_000, "0201"))
        assertNull(p.trigger(2_000, "0201"))
        assertNull(p.tick(16_000))
        assertEquals(false, p.tick(17_001))
        assertEquals("0201", p.lastRaw)
        assertEquals(2, p.perMinute(30_000))
        assertEquals(true, p.sdk(40_000, true)) // the SDK's own event also counts
    }

    private class ListSink : MqttSink {
        val sent = mutableListOf<MqttMsg>()
        override val status: StateFlow<String> = MutableStateFlow("fake")
        override fun start() {}
        override fun publish(m: MqttMsg) { sent += m }
        override fun stop() {}
    }

    @Test fun reporterPublishesDiscoveryRadarTapsAndCubeMessages() = runTest {
        val settings = MutableStateFlow(Settings(demo = false, mqttHost = "mqtt.local", mqttUser = "bar", mqttPassword = "pw"))
        val log = MutableSharedFlow<BarLogEvent>(extraBufferCapacity = 16)
        val extra = MutableSharedFlow<MqttMsg>(extraBufferCapacity = 16)
        val sink = ListSink()
        val r = BarStatusReporter(backgroundScope, settings, MutableStateFlow(Page.MEDIA), MutableStateFlow(0L),
            MutableSharedFlow<ModuleEvent.Sense>(), log = log, extra = extra, swVersion = "1.9.0",
            sinkFactory = { sink }, clock = { testScheduler.currentTime }, zone = ZoneId.of("UTC"))
        r.start(); runCurrent()
        assertEquals(HaDiscovery.TOPIC, sink.sent.first().topic)

        log.tryEmit(BarLogEvent.ProximityTrigger(testScheduler.currentTime, "0201", QLinkReport.of("0201"))); runCurrent()
        assertTrue(sink.sent.contains(MqttMsg(BarTopics.PRESENCE, "ON", true)))
        assertTrue(sink.sent.contains(MqttMsg(BarTopics.PROXIMITY_RAW, "0201", true)))
        advanceTimeBy(17_000); runCurrent()
        assertEquals(MqttMsg(BarTopics.PRESENCE, "OFF", true), sink.sent.last { it.topic == BarTopics.PRESENCE })

        log.tryEmit(BarLogEvent.SenseTap(testScheduler.currentTime, 1, "0301")); runCurrent()
        val tap = sink.sent.last { it.topic == BarTopics.TAP }
        assertEquals(false, tap.retain)
        assertEquals("pattern_1", Json.parseToJsonElement(tap.payload).jsonObject["event_type"]!!.jsonPrimitive.content)

        // Log readings stand in for the SDK (noise only ever came from the SDK as "noise").
        log.tryEmit(BarLogEvent.Reading(testScheduler.currentTime, "humidity", 41.0, "%")); runCurrent()
        assertTrue(sink.sent.contains(MqttMsg(BarTopics.HUMIDITY, "41", true)))

        extra.tryEmit(MqttMsg(BarTopics.CUBE_CARD, "door", true)); runCurrent()
        assertEquals(MqttMsg(BarTopics.CUBE_CARD, "door", true), sink.sent.last())
    }
}
