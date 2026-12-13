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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ControllerTest {
    private fun TestScope.setup(s: Settings = Settings(demo = true)): Pair<Controller, DemoHa> {
        val ha = DemoHa()
        val c = Controller(backgroundScope, ha, MutableStateFlow(s), clock = { testScheduler.currentTime })
        return c to ha
    }

    private fun Controller.tap(m: Module, k: Int) {
        onModuleEvent(ModuleEvent.Key(m, k, true)); onModuleEvent(ModuleEvent.Key(m, k, false))
    }

    private fun DemoHa.last(domain: String, service: String): ServiceCall? = calls.lastOrNull { it.domain == domain && it.service == service }

    @Test fun senseCubeTapsScreenOffAndWake() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.LIGHTS)
        c.screenOff()
        assertTrue(c.state.value.screenOff); assertTrue(c.state.value.screensaver)
        // The first key press only wakes it (nothing moves).
        c.tap(Module.DOT_KEY, DotKeys.SMALL_BOTTOM); advanceTimeBy(100)
        assertFalse(c.state.value.screenOff)
        assertTrue(ha.calls.isEmpty())
        // A single tap wakes and goes back to Media.
        c.screenOff(); c.tapWake()
        assertFalse(c.state.value.screenOff); assertFalse(c.state.value.screensaver)
        assertEquals(Page.MEDIA, c.state.value.page)
    }

    @Test fun partyModeDoesNotUndoAScreenOff() = runTest {
        val (c, ha) = setup()
        ha.set(E.AUTO_STAY, "on")
        c.screenOff(); c.tick()
        assertTrue(c.state.value.screenOff)
    }

    @Test fun bigPillCyclesPagesAndHoldGoesToMedia() = runTest {
        val (c, _) = setup()
        c.tap(Module.DOT_KEY, 0); assertEquals(Page.CLIMATE, c.state.value.page)
        c.tap(Module.DOT_KEY, 0); assertEquals(Page.BLINDS, c.state.value.page)
        c.onModuleEvent(ModuleEvent.Key(Module.DOT_KEY, 0, true)); advanceTimeBy(700)
        c.onModuleEvent(ModuleEvent.Key(Module.DOT_KEY, 0, false))
        assertEquals(Page.MEDIA, c.state.value.page)
    }

    @Test fun knobOnMediaSendsGroupVolumeThroughRotaryVolume() = runTest {
        val (c, ha) = setup()
        repeat(3) { c.onModuleEvent(ModuleEvent.Rotate(+1)) }
        advanceTimeBy(200)
        val v = ha.last("script", "rotary_volume")
        assertNotNull(v)
        assertEquals(0.38, v!!.data["level"] as Double, 1e-9) // 0.32 + 3 x 0.02
        assertEquals(0.06, v.data["delta"] as Double, 1e-9)
        assertEquals("media_player.club", v.data["entity"])
    }

    @Test fun knobOnBlindsStepsTheInvertedSofaBlind() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.BLINDS)
        // Demo Sofa: HA position 25 = 75% open (inverted). One detent right = Open (100%).
        c.onModuleEvent(ModuleEvent.Rotate(+1))
        advanceTimeBy(800)
        val call = ha.last("cover", "set_cover_position")!!
        assertEquals("cover.blinds", call.entityId)
        assertEquals(0, call.data["position"]) // 100% open -> HA position 0
    }

    @Test fun knobOnClimateSendsSetpointWhenTurningStops() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.CLIMATE)
        c.onModuleEvent(ModuleEvent.Rotate(+1)); advanceTimeBy(300)
        c.onModuleEvent(ModuleEvent.Rotate(+1)); advanceTimeBy(300)
        assertEquals(null, ha.last("climate", "set_temperature"))
        advanceTimeBy(400)
        assertEquals(24.0, ha.last("climate", "set_temperature")!!.data["temperature"] as Double, 1e-9)
    }

    @Test fun staysOnThePageUntilTheScreensaverThenWakesOnMedia() = runTest {
        val (c, _) = setup()
        c.selectPage(Page.LIGHTS)
        advanceTimeBy(170_000); runCurrent()
        assertEquals(Page.LIGHTS, c.state.value.page) // no 20 s jump back any more
        assertFalse(c.state.value.screensaver)
        advanceTimeBy(12_000); runCurrent()
        assertTrue(c.state.value.screensaver) // 3 min by default, day or night
        c.touch()
        assertFalse(c.state.value.screensaver)
        assertEquals(Page.MEDIA, c.state.value.page)
    }

    @Test fun screenOffAlsoWakesOnMedia() = runTest {
        val (c, _) = setup()
        c.selectPage(Page.CLIMATE)
        c.screenOff(); c.touch()
        assertEquals(Page.MEDIA, c.state.value.page)
    }

    @Test fun alarmPopupKnobPressSnoozesHoldStops() = runTest {
        val (c, ha) = setup()
        ha.set("input_boolean.work_alarm_ringing", "on")
        c.tap(Module.KNOB_KEY, 0)
        assertEquals(E.ALARM_SNOOZE, ha.last("button", "press")!!.entityId)
        ha.set("input_boolean.work_alarm_ringing", "on")
        c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, true)); advanceTimeBy(700)
        c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, false))
        assertEquals(E.ALARM_STOP, ha.last("button", "press")!!.entityId)
    }

    @Test fun dotKeysTvAndScenes() = runTest {
        val (c, ha) = setup()
        c.tap(Module.DOT_KEY, DotKeys.SMALL_TOP); advanceTimeBy(400)
        assertEquals(E.TV_ON, ha.last("button", "press")!!.entityId)
        c.tap(Module.DOT_KEY, DotKeys.SMALL_TOP); advanceTimeBy(100); c.tap(Module.DOT_KEY, DotKeys.SMALL_TOP)
        assertEquals(E.TV_PLEX, ha.last("button", "press")!!.entityId)
        c.tap(Module.DOT_KEY, DotKeys.SMALL_BOTTOM)
        assertEquals("button.ultrabar_scene_bae", ha.last("button", "press")!!.entityId)
        assertEquals(Page.LIGHTS, c.state.value.page)
        c.onModuleEvent(ModuleEvent.Key(Module.DOT_KEY, DotKeys.SMALL_BOTTOM, true)); advanceTimeBy(700)
        c.onModuleEvent(ModuleEvent.Key(Module.DOT_KEY, DotKeys.SMALL_BOTTOM, false))
        assertEquals(E.LIGHTS_OFF, ha.last("button", "press")!!.entityId)
    }

    @Test fun noHardwareGestureEverUnlocksTheDoor() = runTest {
        val (c, ha) = setup()
        for (page in Page.entries) {
            c.selectPage(page)
            for (m in listOf(Module.DOT_KEY, Module.KNOB_KEY)) for (k in 0..2) {
                c.tap(m, k); advanceTimeBy(400)
                c.tap(m, k); advanceTimeBy(50); c.tap(m, k); advanceTimeBy(400)
                c.onModuleEvent(ModuleEvent.Key(m, k, true)); advanceTimeBy(2_000); c.onModuleEvent(ModuleEvent.Key(m, k, false))
                repeat(5) { c.onModuleEvent(ModuleEvent.Rotate(if (it % 2 == 0) 1 else -1)) }
                advanceTimeBy(1_000)
            }
        }
        assertFalse(ha.calls.any { it.domain == "lock" && it.service == "unlock" })
        c.unlockDoorFromScreenHold()
        assertTrue(ha.calls.any { it.domain == "lock" && it.service == "unlock" })
    }

    @Test fun knobHoldOpensPlaylistsTurnPicksPressPlays() = runTest {
        val (c, ha) = setup()
        c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, true)); advanceTimeBy(700)
        c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, false))
        assertEquals(0, c.state.value.pickIndex)
        c.onModuleEvent(ModuleEvent.Rotate(+1)); c.onModuleEvent(ModuleEvent.Rotate(+1))
        assertEquals(2, c.state.value.pickIndex)
        c.tap(Module.KNOB_KEY, 0); advanceTimeBy(400)
        assertEquals(E.MIXES[2].button, ha.last("button", "press")!!.entityId)
        assertEquals(null, c.state.value.pickIndex)
        assertTrue(ha.calls.none { it.service == "rotary_volume" }) // turning in the picker never changed volume
    }

    @Test fun backgroundKeysCanBeTurnedOff() = runTest {
        val (c, ha) = setup(Settings(demo = true, keysInBackground = false))
        c.onModuleEvent(ModuleEvent.Rotate(+1, background = true)); advanceTimeBy(300)
        assertTrue(ha.calls.isEmpty())
    }
}
