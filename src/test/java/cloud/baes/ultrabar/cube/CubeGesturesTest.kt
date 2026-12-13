package cloud.baes.ultrabar.cube

import cloud.baes.ultrabar.input.BarLogDecoder
import cloud.baes.ultrabar.input.BarLogEvent
import cloud.baes.ultrabar.input.CanFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CubeGesturesTest {
    private fun text(t: Long, msg: String) = BarLogEvent.CubeText(t, msg)
    private fun key(t: Long, act: Int) = BarLogEvent.CubeCan(t, CanFrame(t, 0x005, 4, 0x22, false, "00000%d0%d".format(1, act)))
    private fun gestures(out: List<CubeInput>) = out.filterIsInstance<CubeInput.Gesture>().map { it.gesture }

    @Test fun explicitWordsWin() {
        val d = CubeGestureDecoder()
        assertEquals(listOf(CubeGesture.HOLD), gestures(d.onEvent(text(1_000, "onKeyEvent widgetId:101 LONG_PRESS"))))
        assertEquals(listOf(CubeGesture.DOUBLE), gestures(d.onEvent(text(5_000, "gesture DOUBLE_CLICK on 101"))))
        assertEquals(listOf(CubeGesture.TAP), gestures(d.onEvent(text(9_000, "widget 101 click"))))
    }

    @Test fun keyFramesTimeTapHoldAndDouble() {
        val d = CubeGestureDecoder()
        // hold: down, heartbeats, fires once at 600 ms, nothing on release
        assertTrue(d.onEvent(key(0, 1)).isEmpty())
        assertTrue(gestures(d.onEvent(key(300, 2))).isEmpty())
        assertEquals(listOf(CubeGesture.HOLD), gestures(d.onEvent(key(650, 2))))
        assertTrue(gestures(d.onEvent(key(900, 0))).isEmpty())
        // tap: down/up 100 ms, settles as a single after the double gap
        d.onEvent(key(10_000, 1)); assertTrue(d.onEvent(key(10_100, 0)).isEmpty())
        assertEquals(listOf(CubeGesture.TAP), gestures(d.poll(10_500)))
        // double: two quick taps
        d.onEvent(key(20_000, 1)); d.onEvent(key(20_080, 0))
        d.onEvent(key(20_200, 1))
        assertEquals(listOf(CubeGesture.DOUBLE), gestures(d.onEvent(key(20_280, 0))))
        assertTrue(gestures(d.poll(21_000)).isEmpty())
    }

    @Test fun pressBurstsWithoutAFormat() {
        val d = CubeGestureDecoder()
        // "widget not found" lines every 100 ms for 800 ms = a hold
        var out = emptyList<CubeGesture>()
        for (t in 0L..800L step 100) out = out + gestures(d.onEvent(text(t, "widget not found, widgetId:101")))
        assertEquals(listOf(CubeGesture.HOLD), out)
        assertTrue(gestures(d.poll(2_000)).isEmpty())
        // one short burst = a tap
        d.onEvent(text(10_000, "widget not found, widgetId:101")); d.onEvent(text(10_050, "widget not found, widgetId:101"))
        assertTrue(gestures(d.poll(10_200)).isEmpty())
        assertEquals(listOf(CubeGesture.TAP), gestures(d.poll(10_400) + d.poll(10_700)))
    }

    @Test fun ownTrafficIsNotAPress() {
        val d = CubeGestureDecoder()
        val dec = BarLogDecoder()
        // The cube's "Config download started" ack and a poll reply, from the real 2026-12-11 capture.
        val ack = dec.decode("         1796980399.729  4988  5057 D QLinkCanGateway+++++++++: msg decoded[13563]:[cmd:0x22, tp:cmd, if:0, subnet:0, canId:0x005->0xFFF, devId:3->0, seq:0x0C, crc1:0xF9, crc2:0x1C, data:0x00FF310018F99800436F6E66696720646F776E6C6F61642073746172746564]")
        val poll = dec.decode("         1796980403.256  4988  5057 D QLinkCanGateway+++++++++: msg decoded[13583]:[cmd:0x0A, tp:reply, if:0, subnet:0, canId:0x005->0xFFF, devId:0->0, seq:0x0C, crc1:0x00, crc2:0xFC, data:NONE]")
        assertTrue((ack + poll).filterIsInstance<BarLogEvent.CubeCan>().size == 2)
        val out = (ack + poll).flatMap { d.onEvent(it) } + d.poll(1_796_980_410_000)
        assertTrue(gestures(out).isEmpty())
        // Anything right after our own push is muted.
        d.mute(50_000)
        assertTrue(d.onEvent(text(51_000, "widget not found, widgetId:101")).isEmpty())
        assertTrue(d.onEvent(text(52_000, "long press")).isEmpty())
    }

    @Test fun unknownLinesAreReported() {
        val d = CubeGestureDecoder()
        val out = d.onEvent(text(1_000, "VivoCube battery level 87"))
        assertTrue(out.single() is CubeInput.Unknown)
    }
}
