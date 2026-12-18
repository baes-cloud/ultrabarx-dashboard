package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.DemoHa
import cloud.baes.ultrabar.ha.ServiceCall
import cloud.baes.ultrabar.input.DotKeys
import cloud.baes.ultrabar.input.Module
import cloud.baes.ultrabar.input.ModuleEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** B1 behaviour of the controller: sleep, voice keys, alerts, party mode, blinds, TV knob, PIN. */
@OptIn(ExperimentalCoroutinesApi::class)
class B1ControllerTest {
    private class FakeVoice : VoiceControl {
        val log = mutableListOf<String>()
        override var busy = false
        override fun pttStart() { log += "start"; busy = true }
        override fun pttStop() { log += "stop" }
        override fun cancel() { log += "cancel"; busy = false }
    }

    private class MapVault : PinVault { override var pinHash: String? = null; override var pinSalt: String? = null }

    private val base = System.currentTimeMillis()

    private fun TestScope.setup(s: Settings = Settings(demo = true)): Triple<Controller, DemoHa, MutableStateFlow<Settings>> {
        val ha = DemoHa()
        val flow = MutableStateFlow(s)
        val c = Controller(backgroundScope, ha, flow, clock = { base + testScheduler.currentTime })
        return Triple(c, ha, flow)
    }

    private fun Controller.down(m: Module, k: Int) = onModuleEvent(ModuleEvent.Key(m, k, true))
    private fun Controller.up(m: Module, k: Int) = onModuleEvent(ModuleEvent.Key(m, k, false))
    private fun DemoHa.last(domain: String, service: String): ServiceCall? = calls.lastOrNull { it.domain == domain && it.service == service }

    @Test fun dotKeyPressWakesTheScreensaverAndActsOnTheFirstPress() = runTest {
        val (c, ha, _) = setup()
        c.startScreensaver()
        c.down(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); c.up(Module.DOT_KEY, DotKeys.SMALL_BOTTOM)
        assertFalse(c.state.value.screensaver)
        advanceTimeBy(400); runCurrent()
        assertEquals(1, ha.calls.size) // next scene, once
        c.startScreensaver()
        c.down(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); advanceTimeBy(800); c.up(Module.DOT_KEY, DotKeys.SMALL_BOTTOM)
        assertEquals(E.LIGHTS_OFF, ha.last("button", "press")?.entityId) // a hold counts too
    }

    @Test fun dotKeyOnlyWakesAScreenTurnedOffOnPurpose() = runTest {
        val (c, ha, _) = setup()
        c.screenOff()
        c.down(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); advanceTimeBy(800); c.up(Module.DOT_KEY, DotKeys.SMALL_BOTTOM)
        advanceTimeBy(500)
        assertFalse(c.state.value.screenOff)
        assertTrue(ha.calls.isEmpty())
    }

    @Test fun wakingKnobPushIsNotActedOn() = runTest {
        val (c, ha, _) = setup()
        c.startScreensaver()
        c.down(Module.KNOB_KEY, 0); c.up(Module.KNOB_KEY, 0); advanceTimeBy(1_000)
        assertFalse(c.state.value.screensaver)
        assertTrue(ha.calls.isEmpty())
    }

    @Test fun wakingKnobTurnIsNotActedOn() = runTest {
        val (c, ha, _) = setup()
        c.startScreensaver()
        c.onModuleEvent(ModuleEvent.Rotate(+1)); advanceTimeBy(300)
        assertFalse(c.state.value.screensaver)
        assertTrue(ha.calls.none { it.service == "rotary_volume" })
    }

    @Test fun smallTopHoldIsPushToTalkAndReleaseStops() = runTest {
        val (c, ha, _) = setup()
        val v = FakeVoice().also { c.voice = it }
        c.down(Module.DOT_KEY, DotKeys.SMALL_TOP); advanceTimeBy(700)
        assertEquals(listOf("start"), v.log)
        c.up(Module.DOT_KEY, DotKeys.SMALL_TOP); advanceTimeBy(400)
        assertEquals(listOf("start", "stop"), v.log)
        assertTrue(ha.calls.none { it.entityId == E.TV_ON }) // the hold no longer also turns the TV on
    }

    @Test fun voiceKeepsTheScreenAwake() = runTest {
        val (c, ha, _) = setup()
        ha.set(E.NIGHT, "on")
        val v = FakeVoice().also { c.voice = it }
        v.busy = true
        advanceTimeBy(200_000); runCurrent()
        assertFalse(c.state.value.screensaver)
    }

    @Test fun partyModeNeverSleeps() = runTest {
        val (c, ha, _) = setup()
        ha.set(E.NIGHT, "on"); ha.set(E.AUTO_STAY, "on")
        advanceTimeBy(200_000); runCurrent()
        assertFalse(c.state.value.screensaver)
        ha.set(E.AUTO_STAY, "off")
        advanceTimeBy(181_000); runCurrent()
        assertTrue(c.state.value.screensaver)
    }

    @Test fun doorbellAlwaysRingsOtherSoundsOnlyWhenSoundsAreOn() = runTest {
        val (c, ha, settings) = setup()
        val played = mutableListOf<AlertSound>()
        c.sounds = AlertSounds { played += it }
        ha.set(E.NIGHT, "on"); c.startScreensaver()
        ha.set(E.DOORBELL, Instant.ofEpochMilli(base).toString(), "event_type" to "ring"); runCurrent()
        assertFalse(c.state.value.screensaver)
        assertEquals("doorbell", c.state.value.alerts.single().id)
        // The doorbell rings even with alert sounds off (default); Bæo night = quiet, so soft.
        assertEquals(listOf(AlertSound.DOORBELL_SOFT), played)
        ha.set(E.WASHER_DONE, "on"); runCurrent()
        assertEquals(1, played.size) // other alerts stay silent while sounds are off
        settings.value = settings.value.copy(alertSounds = true)
        ha.set(E.LEAK, "on"); runCurrent()
        assertEquals(listOf(AlertSound.DOORBELL_SOFT, AlertSound.ALARM), played)
        advanceTimeBy(5_000); runCurrent()
        assertEquals(2, played.size) // once each, not every tick
    }

    @Test fun washerDoesNotWakeTheScreensaver() = runTest {
        val (c, ha, _) = setup()
        c.startScreensaver()
        ha.set(E.WASHER_DONE, "on"); runCurrent()
        assertTrue(c.state.value.screensaver)
        assertEquals("washer", c.state.value.alerts.single().id)
    }

    @Test fun letInRunsTheScriptAndClearsTheCard() = runTest {
        val (c, ha, _) = setup()
        ha.set(E.DOORBELL, Instant.ofEpochMilli(base).toString(), "event_type" to "ring"); runCurrent()
        val a = c.state.value.alerts.single()
        c.runAlertAction(a, a.actions.single { it.label == "Let in" })
        val call = ha.last("script", "turn_on")!!
        assertEquals(E.LET_IN_SCRIPT, call.entityId)
        assertTrue(c.state.value.alerts.isEmpty())
    }

    @Test fun dismissedDoorbellStaysGone() = runTest {
        val (c, ha, _) = setup()
        ha.set(E.DOORBELL, Instant.ofEpochMilli(base).toString(), "event_type" to "ring"); runCurrent()
        c.dismissAlert(c.state.value.alerts.single())
        advanceTimeBy(10_000); runCurrent()
        assertTrue(c.state.value.alerts.isEmpty())
    }

    @Test fun blindsHoldSendsADirection() = runTest {
        val (c, ha, _) = setup()
        c.selectPage(Page.BLINDS)
        // Demo Sofa is 75% open: with no recent turn a hold goes down.
        c.blindsHold()
        assertEquals(mapOf("direction" to "down"), ha.last("script", "turn_on")!!.data["variables"])
        assertEquals("script.blinds_hold", ha.last("script", "turn_on")!!.entityId)
        c.onModuleEvent(ModuleEvent.Rotate(-1)); c.onModuleEvent(ModuleEvent.Rotate(+1)); advanceTimeBy(100)
        c.blindsHold()
        assertEquals(mapOf("direction" to "up"), ha.last("script", "turn_on")!!.data["variables"]) // follows the last turn
    }

    @Test fun openAllMovesBothPanes() = runTest {
        val (c, ha, _) = setup()
        c.openBlinds()
        assertEquals(E.BLINDS_OPEN, ha.last("button", "press")!!.entityId)
        assertEquals("cover.sheer_blinds", ha.last("cover", "open_cover")!!.entityId)
        assertTrue(ha.calls.none { it.domain == "cover" && it.entityId == "cover.blinds" }) // the inverted Sofa only via its script
        c.closeBlinds()
        assertEquals(E.BLINDS_CLOSE, ha.last("button", "press")!!.entityId)
        assertEquals("cover.sheer_blinds", ha.last("cover", "close_cover")!!.entityId)
    }

    @Test fun tvKnobDefaultsToTheSonosClubGroup() = runTest {
        val (c, ha, settings) = setup()
        c.selectPage(Page.TV)
        c.onModuleEvent(ModuleEvent.Rotate(+1)); advanceTimeBy(300)
        assertEquals(E.PLAYER, ha.last("script", "rotary_volume")!!.data["entity"])
        assertNull(ha.last("media_player", "volume_up"))
        settings.value = settings.value.copy(tvVolumeTarget = TvVolumeTarget.SERIF_TV)
        c.onModuleEvent(ModuleEvent.Rotate(+1)); advanceTimeBy(300)
        assertEquals(E.TV, ha.last("media_player", "volume_up")!!.entityId)
    }

    @Test fun settingsNeedThePinAndFirstUseSetsIt() = runTest {
        val (c, _, _) = setup()
        val vault = MapVault()
        c.pinLock = PinLock(vault, clock = { base + testScheduler.currentTime })
        c.requestSettings()
        assertEquals(PinMode.SET, c.state.value.pin!!.mode)
        "2468".forEach { c.pinDigit(it) }; c.pinSubmit()
        assertEquals(PinMode.CONFIRM, c.state.value.pin!!.mode)
        "2468".forEach { c.pinDigit(it) }; c.pinSubmit()
        assertTrue(c.state.value.settingsOpen)
        c.openSettings(false)
        c.requestSettings()
        assertEquals(PinMode.ENTER, c.state.value.pin!!.mode)
        "1111".forEach { c.pinDigit(it) }; c.pinSubmit()
        assertFalse(c.state.value.settingsOpen)
        assertEquals("Wrong PIN", c.state.value.pin!!.message)
        "2468".forEach { c.pinDigit(it) }; c.pinSubmit()
        assertTrue(c.state.value.settingsOpen)
    }

    @Test fun lostKeyUpDoesNotKillTheKey() = runTest {
        val (c, ha, _) = setup()
        c.down(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); c.up(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); advanceTimeBy(400) // scene 1 (Bae)
        c.down(Module.DOT_KEY, DotKeys.SMALL_BOTTOM) // its up is lost (and the hold fires: lights off)
        advanceTimeBy(5_000)
        val before = ha.calls.size
        c.down(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); c.up(Module.DOT_KEY, DotKeys.SMALL_BOTTOM) // a fresh press still works
        advanceTimeBy(400)
        assertTrue(ha.calls.size > before)
        assertEquals("button.ultrabar_scene_tokyo", ha.last("button", "press")!!.entityId)
    }

    @Test fun hardwareKeysAndKnobAreLockedOutBehindSettingsAndPin() = runTest {
        val (c, ha, _) = setup()
        val vault = MapVault()
        c.pinLock = PinLock(vault, clock = { base + testScheduler.currentTime })
        c.requestSettings()
        assertTrue(c.state.value.pin != null)
        c.onModuleEvent(ModuleEvent.Rotate(+2))
        c.down(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); advanceTimeBy(800); c.up(Module.DOT_KEY, DotKeys.SMALL_BOTTOM)
        advanceTimeBy(500); runCurrent()
        assertTrue("PIN pad must block HA calls: ${ha.calls}", ha.calls.isEmpty())

        c.openSettings(true)
        c.onModuleEvent(ModuleEvent.Rotate(+2))
        c.down(Module.KNOB_KEY, 0); advanceTimeBy(50); c.up(Module.KNOB_KEY, 0)
        advanceTimeBy(500); runCurrent()
        assertTrue("Settings must block HA calls: ${ha.calls}", ha.calls.isEmpty())
    }
}
