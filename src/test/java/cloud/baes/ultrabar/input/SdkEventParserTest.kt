package cloud.baes.ultrabar.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SdkEventParserTest {
    @Test fun readmeSampleIsADownEdge() {
        val p = SdkEventParser()
        val e = p.parse("DOT_KEY", "button", mapOf("action" to 1, "downTime" to 169360339L, "eventTime" to 169360339L, "keyCode" to 2, "repeatCount" to 0), "foreground")
        assertEquals(ModuleEvent.Key(Module.DOT_KEY, 2, down = true, repeat = 0, background = false), e)
        val up = p.parse("DOT_KEY", "button", mapOf("action" to 0, "downTime" to 169360339L, "eventTime" to 169360500L, "keyCode" to 2, "repeatCount" to 0), "foreground")
        assertEquals(false, (up as ModuleEvent.Key).down)
    }

    @Test fun androidStyleActionsAreLearnedFromTimestamps() {
        val p = SdkEventParser()
        // Android KeyEvent: ACTION_DOWN = 0, ACTION_UP = 1.
        val d = p.parse("KNOB_KEY", "button", mapOf("action" to 0, "downTime" to 10L, "eventTime" to 10L, "repeatCount" to 0), "background") as ModuleEvent.Key
        val u = p.parse("KNOB_KEY", "button", mapOf("action" to 1, "downTime" to 10L, "eventTime" to 90L, "repeatCount" to 0), "background") as ModuleEvent.Key
        assertTrue(d.down); assertTrue(!u.down); assertTrue(d.background)
        assertEquals(0, p.downAction)
    }

    @Test fun knobRotateAndSenseCube() {
        val p = SdkEventParser()
        assertEquals(ModuleEvent.Rotate(1), p.parse("KNOB_KEY", "rotate", mapOf("value" to 1), "foreground"))
        assertEquals(ModuleEvent.Rotate(-1), p.parse("KNOB_KEY", "rotate", mapOf("value" to -1), "foreground"))
        val pres = p.parse("SENSE_CUBE", "presence", true, "background") as ModuleEvent.Sense
        assertEquals(true, pres.present)
        val lux = p.parse("SENSE_CUBE", "illuminance", mapOf("level" to "BRIGHT", "unit" to "Lux", "value" to 122), "background") as ModuleEvent.Sense
        assertEquals(122.0, lux.value!!, 0.0)
        // Undocumented but sent on LineOS 1.0.10 (B9 capture): {"unit":"dB","value":37}.
        val noise = p.parse("SENSE_CUBE", "noise", mapOf("unit" to "dB", "value" to 37), "background") as ModuleEvent.Sense
        assertEquals("noise", noise.kind); assertEquals(37.0, noise.value!!, 0.0)
        // Presence wrapped in an object also counts.
        assertEquals(false, (p.parse("SENSE_CUBE", "presence", mapOf("value" to false), "background") as ModuleEvent.Sense).present)
    }

    @Test fun visibleActivityOverridesStaleBackgroundAppState() {
        val p = SdkEventParser()
        assertEquals("foreground", SdkEventParser.effectiveAppState("background", visible = true))
        assertEquals("foreground", SdkEventParser.effectiveAppState(null, visible = true))
        assertEquals("background", SdkEventParser.effectiveAppState("background", visible = false))
        val rot = p.parse("KNOB_KEY", "rotate", mapOf("value" to 1), SdkEventParser.effectiveAppState("background", visible = true))
        assertEquals(ModuleEvent.Rotate(1, background = false), rot)
    }
}
