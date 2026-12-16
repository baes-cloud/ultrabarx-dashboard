package cloud.baes.ultrabar

import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.mqtt.BarStatusReporter
import cloud.baes.ultrabar.mqtt.MqttMsg
import cloud.baes.ultrabar.mqtt.MqttSink
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WifiKeeperTest {

    @Test fun watchdogEscalatesAfterRepeatedDisconnectsAndResetsOnRecovery() {
        val w = WifiWatchdog(escalateEvery = 3)
        // Normal connected state -> no-op.
        assertEquals(WifiAction.NONE, w.evaluate(wifiEnabled = true, hasWifiTransport = true))
        assertEquals(0, w.disconnectedChecks)

        // Wi-Fi turned off by user -> never fight the user.
        assertEquals(WifiAction.NONE, w.evaluate(wifiEnabled = false, hasWifiTransport = false))
        assertEquals(0, w.disconnectedChecks)

        // Disconnect sequence: 1st & 2nd reconnect, 3rd escalates to reassociate + scan.
        assertEquals(WifiAction.RECONNECT, w.evaluate(wifiEnabled = true, hasWifiTransport = false))
        assertEquals(WifiAction.RECONNECT, w.evaluate(wifiEnabled = true, hasWifiTransport = false))
        assertEquals(WifiAction.REASSOCIATE_AND_SCAN, w.evaluate(wifiEnabled = true, hasWifiTransport = false))
        assertEquals(3, w.disconnectedChecks)

        // Recovery resets counter cleanly.
        assertEquals(WifiAction.NONE, w.evaluate(wifiEnabled = true, hasWifiTransport = true))
        assertEquals(0, w.disconnectedChecks)
    }

    @Test fun mqttReporterForwardsNetworkAvailableToActiveSink() = runTest {
        var wakes = 0
        val fakeSink = object : MqttSink {
            override val status: StateFlow<String> = MutableStateFlow("offline")
            override fun start() {}
            override fun publish(m: MqttMsg) {}
            override fun onNetworkAvailable() { wakes++ }
            override fun stop() {}
        }
        val settings = MutableStateFlow(
            Settings(demo = false, mqttHost = "broker.local", mqttPort = 1883, mqttUser = "u", mqttPassword = "p")
        )
        val reporter = BarStatusReporter(
            scope = backgroundScope,
            settings = settings,
            pages = MutableStateFlow(Page.MEDIA),
            interactions = emptyFlow(),
            sense = emptyFlow(),
            sinkFactory = { fakeSink },
        )
        reporter.start()
        runCurrent()
        reporter.onNetworkAvailable()
        assertEquals(1, wakes)
    }
}
