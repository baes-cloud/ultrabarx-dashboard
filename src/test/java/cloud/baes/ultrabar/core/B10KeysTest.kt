package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.browser.FakeSets
import cloud.baes.ultrabar.browser.FixtureHa
import cloud.baes.ultrabar.browser.Level
import cloud.baes.ultrabar.browser.MediaBrowser
import cloud.baes.ultrabar.input.DotKeys
import cloud.baes.ultrabar.input.Gesture
import cloud.baes.ultrabar.input.KeyId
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
import org.junit.Assert.assertTrue
import org.junit.Test

/** B10 step 3: the knob and DotKey while the media browser is open. */
@OptIn(ExperimentalCoroutinesApi::class)
class B10KeysTest {
    private val knob = KeyId(Module.KNOB_KEY, 0)
    private val smallTop = KeyId(Module.DOT_KEY, DotKeys.SMALL_TOP)
    private val open = KeyContext(browserOpen = true, browserRecent = true)

    @Test fun knobWhileBrowsing() {
        assertEquals(BarAction.BrowserPush, KeyMap.map(knob, Gesture.Tap(1), open))
        assertEquals(BarAction.BrowserBack, KeyMap.map(knob, Gesture.Tap(2), open))
        assertEquals(BarAction.None, KeyMap.map(knob, Gesture.Tap(3), open)) // previous stays on the buttons
        assertEquals(BarAction.BrowserClose, KeyMap.map(knob, Gesture.Hold, open))
        // Another app in front, or another page: unchanged.
        assertEquals(BarAction.PlayPause, KeyMap.map(knob, Gesture.Tap(1), open.copy(background = true)))
        assertEquals(BarAction.PlayPause, KeyMap.map(knob, Gesture.Tap(1), open.copy(page = Page.LIGHTS, browserOpen = false)))
        // The alarm still wins.
        assertEquals(BarAction.AlarmSnooze, KeyMap.map(knob, Gesture.Tap(1), open.copy(alarmRinging = true)))
    }

    @Test fun holdReopensOnlyWithinTwoMinutesAndOnlyOnMedia() {
        val recent = KeyContext(browserRecent = true)
        assertEquals(BarAction.BrowserReopen, KeyMap.map(knob, Gesture.Hold, recent))
        assertEquals(BarAction.OpenPlaylists, KeyMap.map(knob, Gesture.Hold, KeyContext()))
        assertEquals(BarAction.BlindsHold, KeyMap.map(knob, Gesture.Hold, recent.copy(page = Page.BLINDS)))
        assertEquals(BarAction.PlayPause, KeyMap.map(knob, Gesture.Tap(1), recent)) // only hold changes
    }

    @Test fun smallTopHoldIsVoiceSearchWhileBrowsing() {
        assertEquals(BarAction.VoiceSearchStart, KeyMap.map(smallTop, Gesture.Hold, open))
        assertEquals(BarAction.VoiceStart, KeyMap.map(smallTop, Gesture.Hold, KeyContext()))
        assertEquals(BarAction.TvOn, KeyMap.map(smallTop, Gesture.Hold, open.copy(voicePtt = false)))
        assertEquals(BarAction.TvOn, KeyMap.map(smallTop, Gesture.Tap(1), open))
        assertEquals(BarAction.VoiceStop, KeyMap.map(smallTop, Gesture.HoldEnd, open.copy(voiceHeld = true)))
    }

    private class Rig(val c: Controller, val b: MediaBrowser, val ha: FixtureHa)

    private fun TestScope.rig(): Rig {
        val ha = FixtureHa()
        val c = Controller(backgroundScope, ha, MutableStateFlow(Settings(demo = true)), clock = { testScheduler.currentTime })
        val b = MediaBrowser(backgroundScope, ha, FakeSets(), clock = { testScheduler.currentTime + 1_000_000 })
        c.browser = b
        runCurrent()
        return Rig(c, b, ha)
    }

    private fun TestScope.press(c: Controller, n: Int = 1) {
        repeat(n) { c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, true)); advanceTimeBy(60); c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, false)); advanceTimeBy(60) }
        advanceTimeBy(1_000); runCurrent()
    }

    private fun TestScope.hold(c: Controller) {
        c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, true)); advanceTimeBy(700)
        c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, false)); runCurrent()
    }

    @Test fun turnScrollsTheBrowserNotTheVolume() = runTest {
        val r = rig()
        r.c.openBrowser(Level.Sets()); runCurrent()
        r.c.onModuleEvent(ModuleEvent.Rotate(1)); runCurrent()
        assertEquals(1, r.b.state.value.focus)
        assertFalse(r.c.state.value.volumeShown)
        assertTrue(r.ha.calls.none { it.service.startsWith("volume") })
    }

    @Test fun volumeLineTapHandsTheKnobToVolumeFor4s() = runTest {
        val r = rig()
        r.c.openBrowser(Level.Sets()); runCurrent()
        r.c.volumeGroupTap()
        r.c.onModuleEvent(ModuleEvent.Rotate(1)); runCurrent()
        assertEquals(0, r.b.state.value.focus)
        assertTrue(r.c.state.value.volumeShown)
        advanceTimeBy(5_000); runCurrent()
        assertFalse(r.c.state.value.volumeShown)
        r.c.onModuleEvent(ModuleEvent.Rotate(1)); runCurrent()
        assertEquals(1, r.b.state.value.focus)
    }

    @Test fun pushOpensDoubleGoesBackHoldClosesAndHoldReopens() = runTest {
        val r = rig()
        r.c.openBrowser(Level.Sets()); runCurrent()
        press(r.c)
        assertTrue(r.b.state.value.level is Level.SetPage)
        assertTrue(r.ha.calls.none { it.service == "play_media" || it.service == "media_play_pause" })
        press(r.c, 2)
        assertTrue(r.b.state.value.level is Level.Sets)
        hold(r.c)
        assertFalse(r.b.isOpen)
        advanceTimeBy(1_000)
        hold(r.c)
        assertTrue(r.b.isOpen)
        assertTrue(r.b.state.value.level is Level.Sets)
        assertEquals(null, r.c.state.value.pickIndex)
    }

    @Test fun mediaTabClosesAndOtherPagesHide() = runTest {
        val r = rig()
        r.c.openBrowser(Level.Sets()); runCurrent()
        r.c.selectPage(Page.LIGHTS)
        assertFalse(r.b.isOpen)
        r.c.selectPage(Page.MEDIA)
        assertTrue(r.b.isOpen) // back where it was
        r.c.selectPage(Page.MEDIA)
        assertFalse(r.b.isOpen)
    }
}
