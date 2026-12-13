package cloud.baes.ultrabar.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lines from the real bar (logcat -v epoch, LineOS 1.0.10, 2026-12-11). */
class BarLogTest {
    private val radarFrame = "         1796980397.384  4988  5057 D QLinkCanGateway+++++++++: msg decoded[13544]:[cmd:0x22, tp:cmd, if:0, subnet:0, canId:0x012->0xFFF, devId:13->0, seq:0x02, crc1:0x2D, crc2:0xC5, data:0x0201]"
    private val radarLine = "   1796980397.384  4988  5054 I QLinkSenseCube++++++++++: onProximityTriggerSignalReport"
    private val spl = "  1796980397.384  4988  5054 I QLinkSenseCube++++++++++: onSplReport, value:32dB"
    private val temp = "   1796980398.580  4988  5054 I QLinkSenseCube++++++++++: onTemperatureReport, value:29.6℃"
    private val lux = "         1796980397.557  4988  5054 I QLinkSenseCube++++++++++: onIlluminanceReport, value:0Lux"

    @Test fun parsesEpochAndTimeFormats() {
        val l = LogLineParser.parse(spl)!!
        assertEquals(1_796_980_397_384L, l.timeMs)
        assertEquals(4988, l.pid); assertEquals('I', l.level)
        assertEquals("QLinkSenseCube", l.tag)
        assertEquals("onSplReport, value:32dB", l.msg)
        val t = LogLineParser.parse("12-11 19:51:05.280 I/QLinkSenseCube++++++++++( 4988): onShockWakeStateReport, event:0")!!
        assertEquals("QLinkSenseCube", t.tag); assertEquals(4988, t.pid)
        assertNull(LogLineParser.parse("--------- beginning of main"))
    }

    @Test fun readingsFromTheLog() {
        val d = BarLogDecoder()
        val r = (d.decode(spl) + d.decode(temp) + d.decode(lux)).filterIsInstance<BarLogEvent.Reading>()
        assertEquals(listOf("noise" to 32.0, "temperature" to 29.6, "illuminance" to 0.0), r.map { it.kind to it.value })
    }

    @Test fun radarTriggerCarriesItsCanValue() {
        val d = BarLogDecoder()
        val first = d.decode(radarFrame)
        assertTrue(first.any { it is BarLogEvent.LauncherPid && it.pid == 4988 })
        val p = d.decode(radarLine).filterIsInstance<BarLogEvent.ProximityTrigger>().single()
        assertEquals("0201", p.raw)
        assertEquals(2, p.report!!.prop); assertEquals(1L, p.report!!.value)
        // No frame just before: still a trigger, raw unknown.
        val later = d.decode("   1796980499.000  4988  5054 I QLinkSenseCube++++++++++: onProximityTriggerSignalReport")
        assertNull(later.filterIsInstance<BarLogEvent.ProximityTrigger>().single().raw)
    }

    @Test fun shockWakeAndTaps() {
        val d = BarLogDecoder()
        d.decode("  1796980500.000  4988  5057 D QLinkCanGateway+++++++++: msg decoded[1]:[cmd:0x22, tp:cmd, if:0, subnet:0, canId:0x012->0xFFF, devId:15->0, seq:0x02, crc1:0x00, crc2:0x00, data:0x0301]")
        val tap = d.decode("  1796980500.010  4988  5054 I QLinkSenseCube++++++++++: onShockWakeStateReport, event:1").filterIsInstance<BarLogEvent.SenseTap>().single()
        assertEquals(1, tap.code); assertEquals("0301", tap.raw)
        val wake = d.decode("  1796980501.000  4988  5054 I QLinkSenseCube++++++++++: onShockWakeStateReport, isWake:true").filterIsInstance<BarLogEvent.ShockWake>().single()
        assertTrue(wake.awake)
    }

    @Test fun cubeFramesAndLauncherRestarts() {
        val d = BarLogDecoder()
        val ack = d.decode("         1796980399.729  4988  5057 D QLinkCanGateway+++++++++: msg decoded[13563]:[cmd:0x22, tp:cmd, if:0, subnet:0, canId:0x005->0xFFF, devId:3->0, seq:0x0C, crc1:0xF9, crc2:0x1C, data:0x00FF310018F99800436F6E66696720646F776E6C6F61642073746172746564]")
        val f = ack.filterIsInstance<BarLogEvent.CubeCan>().single().frame
        assertEquals(0x005, f.canId); assertEquals(3, f.devId); assertEquals(0x22, f.cmd)
        assertTrue(f.data.startsWith("00FF31"))
        // Other modules' frames are not cube frames.
        assertTrue(d.decode(radarFrame).none { it is BarLogEvent.CubeCan })
        // A new launcher pid is reported once.
        val again = d.decode("   1796990000.000  5120  5130 I QLinkSenseCube++++++++++: onSplReport, value:40dB")
        assertEquals(5120, again.filterIsInstance<BarLogEvent.LauncherPid>().single().pid)
        assertTrue(d.decode("   1796990001.000  5120  5130 I QLinkSenseCube++++++++++: onSplReport, value:41dB").none { it is BarLogEvent.LauncherPid })
        // Unrelated tags are dropped.
        assertTrue(d.decode("   1796990002.000  777  778 I ActivityManager: Start proc").isEmpty())
    }
}
