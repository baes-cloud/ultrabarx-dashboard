package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.DemoHa
import cloud.baes.ultrabar.ha.ServiceCall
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

/** B8: the long-press light popup (opening sends nothing, debounced light.turn_on, caps from supported_color_modes). */
@OptIn(ExperimentalCoroutinesApi::class)
class LightPopupTest {
    private fun TestScope.setup(): Pair<Controller, DemoHa> {
        val ha = DemoHa()
        return Controller(backgroundScope, ha, MutableStateFlow(Settings(demo = true)), clock = { testScheduler.currentTime }) to ha
    }
    private fun DemoHa.turnOns(): List<ServiceCall> = calls.filter { it.domain == "light" && it.service == "turn_on" }
    private val HUE_PLAY = 0
    private val COUCH = 4

    @Test fun openingAndClosingSendNothing() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.LIGHTS)
        c.openLight(HUE_PLAY); advanceTimeBy(5_000); runCurrent()
        assertEquals(HUE_PLAY, c.state.value.lightPopup)
        c.closeLight(); advanceTimeBy(1_000)
        assertNull(c.state.value.lightPopup)
        assertTrue("calls: ${ha.calls}", ha.calls.isEmpty())
    }

    @Test fun aDragIsOneDebouncedBrightnessCall() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.LIGHTS); c.openLight(HUE_PLAY)
        listOf(10, 20, 35, 50, 64).forEach { c.setLightBrightness(it); advanceTimeBy(50) }
        assertEquals(64, c.lightBrightnessPct(HUE_PLAY)) // shown at once
        advanceTimeBy(300); runCurrent()
        val sent = ha.turnOns().single()
        assertEquals("light.hue_play", sent.entityId)
        assertEquals(64, sent.data["brightness_pct"])
    }

    @Test fun swatchSendsHsColourAndTheStripSendsKelvin() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.LIGHTS); c.openLight(COUCH)
        c.setLightHue(225); runCurrent(); advanceTimeBy(10); runCurrent()
        assertEquals(listOf(225, 100), ha.turnOns().last().data["hs_color"])
        c.setLightKelvin(2700); advanceTimeBy(300); runCurrent()
        assertEquals(2700, ha.turnOns().last().data["color_temp_kelvin"])
        assertNull(c.state.value.lightEdit.hue) // white replaces the colour
    }

    @Test fun knobMovesThePopupLightNotTheArea() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.LIGHTS); c.openLight(HUE_PLAY) // demo 153/255 = 60%
        c.onModuleEvent(ModuleEvent.Rotate(+2)); advanceTimeBy(300); runCurrent()
        assertEquals(70, ha.turnOns().single().data["brightness_pct"])
        assertTrue(ha.calls.none { it.service == E.LIGHT_STEP_SCRIPT })
    }

    @Test fun anotherPageOrTheScreensaverClosesIt() = runTest {
        val (c, _) = setup()
        c.selectPage(Page.LIGHTS); c.openLight(HUE_PLAY)
        c.selectPage(Page.TV)
        assertNull(c.state.value.lightPopup)
        c.selectPage(Page.LIGHTS); c.openLight(HUE_PLAY); c.startScreensaver()
        assertNull(c.state.value.lightPopup)
    }

    @Test fun capsComeFromSupportedColorModes() = runTest {
        val (c, _) = setup()
        val play = c.lightCaps(0) // color_temp + xy
        assertTrue(play.brightness && play.color && play.temp)
        val art = c.lightCaps(1) // brightness only
        assertTrue(art.brightness); assertFalse(art.color); assertFalse(art.temp)
        val tvArt = c.lightCaps(2) // onoff
        assertFalse(tvArt.any)
        val couch = c.lightCaps(COUCH) // reports min 15 K
        assertEquals(LightCaps.FLOOR_K, couch.minK)
        assertEquals(6500, couch.maxK)
    }

    @Test fun knobPushTogglesOpenLampAndHoldClosesPopup() = runTest {
        val (c, ha) = setup()
        c.selectPage(Page.LIGHTS); c.openLight(HUE_PLAY)
        c.onModuleEvent(ModuleEvent.Key(cloud.baes.ultrabar.input.Module.KNOB_KEY, 0, true))
        advanceTimeBy(50)
        c.onModuleEvent(ModuleEvent.Key(cloud.baes.ultrabar.input.Module.KNOB_KEY, 0, false))
        advanceTimeBy(50); runCurrent()
        assertEquals("toggle", ha.calls.last().service)
        assertEquals("light.hue_play", ha.calls.last().entityId)
        assertEquals(HUE_PLAY, c.state.value.lightPopup)

        // Hold closes popup.
        c.onModuleEvent(ModuleEvent.Key(cloud.baes.ultrabar.input.Module.KNOB_KEY, 0, true))
        advanceTimeBy(700)
        c.onModuleEvent(ModuleEvent.Key(cloud.baes.ultrabar.input.Module.KNOB_KEY, 0, false))
        runCurrent()
        assertNull(c.state.value.lightPopup)
    }
}
