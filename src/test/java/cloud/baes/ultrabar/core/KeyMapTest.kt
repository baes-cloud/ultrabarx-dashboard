package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.input.DotKeys
import cloud.baes.ultrabar.input.Gesture
import cloud.baes.ultrabar.input.KeyId
import cloud.baes.ultrabar.input.Module
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class KeyMapTest {
    private val knob = KeyId(Module.KNOB_KEY, 0)
    private fun dot(k: Int) = KeyId(Module.DOT_KEY, k)
    private val tap = Gesture.Tap(1)
    private val ctx = KeyContext()

    @Test fun knob() {
        assertEquals(BarAction.PlayPause, KeyMap.map(knob, tap, ctx))
        assertEquals(BarAction.Next, KeyMap.map(knob, Gesture.Tap(2), ctx))
        assertEquals(BarAction.Previous, KeyMap.map(knob, Gesture.Tap(3), ctx))
        assertEquals(BarAction.SonosTvUngroup, KeyMap.map(knob, Gesture.Hold, ctx))
        assertEquals(BarAction.SonosTvUngroup, KeyMap.map(knob, Gesture.Hold, ctx.copy(page = Page.BLINDS)))
        assertEquals(BarAction.SonosTvUngroup, KeyMap.map(knob, Gesture.Hold, ctx.copy(page = Page.BLINDS, background = true)))
        assertEquals(BarAction.None, KeyMap.map(knob, Gesture.HoldEnd, ctx))
    }

    @Test fun knobInPickerAndDuringTheAlarm() {
        val picker = ctx.copy(pickerOpen = true)
        assertEquals(BarAction.PlayMix(-1), KeyMap.map(knob, tap, picker))
        assertEquals(BarAction.ClosePlaylists, KeyMap.map(knob, Gesture.Hold, picker))
        val alarm = ctx.copy(alarmRinging = true, pickerOpen = true)
        assertEquals(BarAction.AlarmSnooze, KeyMap.map(knob, tap, alarm))
        assertEquals(BarAction.AlarmStop, KeyMap.map(knob, Gesture.Hold, alarm))
        assertEquals(1, KeyMap.maxTaps(knob, alarmRinging = true))
        assertEquals(3, KeyMap.maxTaps(knob, alarmRinging = false))
    }

    @Test fun keyCodesArePositions() {
        // Bae's CAN capture on the real bar, 2026-12-11.
        assertEquals(0, DotKeys.BIG); assertEquals(1, DotKeys.SMALL_BOTTOM); assertEquals(2, DotKeys.SMALL_TOP)
    }

    @Test fun bigPillIsBlinds() {
        val big = dot(DotKeys.BIG)
        assertEquals(BarAction.ToggleSheerBlinds, KeyMap.map(big, tap, ctx))
        assertEquals(BarAction.StopBlinds, KeyMap.map(big, Gesture.Tap(2), ctx))
        assertEquals(BarAction.ToggleSofaBlinds, KeyMap.map(big, Gesture.Hold, ctx))
        assertEquals(BarAction.ToggleSheerBlinds, KeyMap.map(big, tap, ctx.copy(background = true)))
        assertEquals(2, KeyMap.maxTaps(big, false))
    }

    @Test fun smallTopIsAirconDiscoBallAndVoice() {
        val top = dot(DotKeys.SMALL_TOP)
        assertEquals(BarAction.ToggleAircon, KeyMap.map(top, tap, ctx))
        assertEquals(BarAction.ToggleMirrorBall, KeyMap.map(top, Gesture.Tap(2), ctx))
        assertEquals(BarAction.VoiceStart, KeyMap.map(top, Gesture.Hold, ctx))
        assertEquals(BarAction.VoiceStop, KeyMap.map(top, Gesture.HoldEnd, ctx.copy(voiceHeld = true)))
        assertEquals(BarAction.None, KeyMap.map(top, Gesture.HoldEnd, ctx))
        assertEquals(2, KeyMap.maxTaps(top, false))
    }

    @Test fun pushToTalkOffGivesTheSmallTopHoldBackToAircon() {
        assertEquals(BarAction.ToggleAircon, KeyMap.map(dot(DotKeys.SMALL_TOP), Gesture.Hold, ctx.copy(voicePtt = false)))
    }

    @Test fun smallBottomIsScenesAndLightsOff() {
        val bottom = dot(DotKeys.SMALL_BOTTOM)
        assertEquals(BarAction.NextScene, KeyMap.map(bottom, tap, ctx))
        assertEquals(BarAction.LightsOffOutsideClub, KeyMap.map(bottom, Gesture.Tap(2), ctx))
        assertEquals(BarAction.LightsOff, KeyMap.map(bottom, Gesture.Hold, ctx))
        assertEquals(2, KeyMap.maxTaps(bottom, false))
    }

    @Test fun noGestureMapsToAnUnlockOrLetIn() {
        // BarAction has no unlock or let-in at all; check every combination maps to a known action.
        val gestures = listOf(Gesture.Tap(1), Gesture.Tap(2), Gesture.Tap(3), Gesture.Hold, Gesture.HoldEnd)
        for (m in Module.entries) for (k in 0..3) for (g in gestures) for (page in Page.entries)
            for (alarm in listOf(false, true)) for (bg in listOf(false, true)) for (pick in listOf(false, true)) {
                val a = KeyMap.map(KeyId(m, k), g, KeyContext(page, pick, alarm, bg))
                assertFalse(a.toString().contains("unlock", ignoreCase = true) || a.toString().contains("letin", ignoreCase = true))
            }
    }
}
