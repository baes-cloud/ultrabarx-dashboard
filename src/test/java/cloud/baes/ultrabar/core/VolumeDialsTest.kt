package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.DemoHa
import cloud.baes.ultrabar.ha.ServiceCall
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

/** B5: the room volume popup (selection, join on tap, 4 s hide, group reset, debounce). */
@OptIn(ExperimentalCoroutinesApi::class)
class VolumeDialsTest {
    private class Rig(val c: Controller, val ha: DemoHa, val settings: MutableStateFlow<Settings>)

    private fun TestScope.setup(): Rig {
        val ha = DemoHa()
        val s = MutableStateFlow(Settings(demo = true))
        return Rig(Controller(backgroundScope, ha, s, clock = { testScheduler.currentTime }), ha, s)
    }

    private fun Controller.turn(n: Int) = onModuleEvent(ModuleEvent.Rotate(n))
    private fun DemoHa.all(domain: String, service: String): List<ServiceCall> = calls.filter { it.domain == domain && it.service == service }

    // Demo house: Club 0.32 grouped with Living Room (0.26); Bedroom 0.18, Bathroom 0.30, Office 0.12 not joined.
    private val LIVING = 0
    private val BEDROOM = 1

    @Test fun knobOnMediaShowsPopupWithGroupSelectedAndNoToast() = runTest {
        val r = setup()
        r.c.turn(+1)
        val st = r.c.state.value
        assertTrue(st.volumeShown)
        assertNull(st.volumeRoom)
        assertNull("the old Volume NN toast is gone here", st.toast)
        advanceTimeBy(250)
        val v = r.ha.all("script", E.VOLUME_SCRIPT).single()
        assertEquals(0.34, v.data["level"] as Double, 1e-9)
        assertEquals(34, r.c.clubVolumePct())
    }

    @Test fun groupStepMovesJoinedRoomsInTheDemoHouse() = runTest {
        val r = setup()
        repeat(2) { r.c.turn(+1) }
        advanceTimeBy(250)
        assertEquals(0.30, r.c.roomVolume(LIVING)!!, 1e-9) // 0.26 + 0.04, balance kept
        assertEquals(0.18, r.c.roomVolume(BEDROOM)!!, 1e-9) // not joined: untouched
    }

    @Test fun tapJoinedRoomSelectsItAndTheKnobMovesOnlyThatRoom() = runTest {
        val r = setup()
        r.c.turn(+1); advanceTimeBy(250)
        r.c.volumeRoomTap(LIVING)
        assertEquals(LIVING, r.c.state.value.volumeRoom)
        assertEquals(0.28, r.c.roomVolume(LIVING)!!, 1e-9) // the group turn moved it 0.26 -> 0.28
        repeat(3) { r.c.turn(+1) }
        assertEquals(0.34, r.c.roomVolume(LIVING)!!, 1e-9) // shown at once, before HA answers
        advanceTimeBy(250)
        val set = r.ha.all("media_player", "volume_set").single()
        assertEquals("media_player.unnamed_room_5", set.entityId)
        assertEquals(0.34, set.data["volume_level"] as Double, 1e-9)
        assertEquals(1, r.ha.all("script", E.VOLUME_SCRIPT).size) // only the first, group turn
    }

    @Test fun continuousRoomTurnStreamsEvery230MsAndLandsOnFinalLevel() = runTest {
        val r = setup()
        r.c.turn(+1); advanceTimeBy(250) // Club 0.34, Living 0.28
        r.c.volumeRoomTap(LIVING)
        // 10 clicks spaced 50 ms apart (450 ms total): must send mid-turn at 230 ms AND land on 0.08!
        repeat(10) { r.c.turn(-1); advanceTimeBy(50) }
        val midCalls = r.ha.all("media_player", "volume_set").size
        assertTrue("expected streaming updates during turn, got $midCalls", midCalls >= 2)
        advanceTimeBy(300)
        val sets = r.ha.all("media_player", "volume_set")
        assertEquals(0.08, sets.last().data["volume_level"] as Double, 1e-9)
    }

    @Test fun continuousGroupTurnStreamsEvery230MsWithIncrementalDeltas() = runTest {
        val r = setup()
        // 10 clicks spaced 50 ms apart (0.32 -> 0.52): must stream during turning, not wait for stop.
        repeat(10) { r.c.turn(+1); advanceTimeBy(50) }
        val midCalls = r.ha.all("script", E.VOLUME_SCRIPT)
        assertTrue("expected streaming group updates during turn, got ${midCalls.size}", midCalls.size >= 2)
        advanceTimeBy(300)
        val all = r.ha.all("script", E.VOLUME_SCRIPT)
        assertEquals(0.52, all.last().data["level"] as Double, 1e-9)
        val totalDelta = all.sumOf { it.data["delta"] as Double }
        assertEquals(0.20, totalDelta, 1e-9)
    }

    @Test fun roomVolumeClampsAt0And100() = runTest {
        val r = setup()
        r.c.turn(+1); advanceTimeBy(250); r.c.volumeRoomTap(LIVING)
        repeat(30) { r.c.turn(-1) }
        advanceTimeBy(250)
        assertEquals(0.0, r.ha.all("media_player", "volume_set").last().data["volume_level"] as Double, 1e-9)
    }

    @Test fun touchOrDragUnjoinedRoomAdjustsVolumeWithoutGroupingIt() = runTest {
        val r = setup()
        r.c.turn(+1); advanceTimeBy(250)
        // Tapping unjoined Bedroom selects it for the knob and NEVER joins it.
        r.c.volumeRoomTap(BEDROOM)
        assertTrue(r.ha.all("switch", "turn_on").isEmpty())
        assertFalse(r.c.roomJoined(BEDROOM))
        assertEquals(BEDROOM, r.c.state.value.volumeRoom)
        // Dragging unjoined Bedroom directly sets its volume via 230 ms stream and NEVER joins it.
        r.c.setRoomVolume(BEDROOM, 0.45)
        advanceTimeBy(100)
        r.c.setRoomVolume(BEDROOM, 0.55)
        advanceTimeBy(150) // 250 ms since first drag: sends 0.55
        assertTrue(r.ha.all("switch", "turn_on").isEmpty())
        assertFalse(r.c.roomJoined(BEDROOM))
        val set = r.ha.all("media_player", "volume_set").single()
        assertEquals(E.ROOMS[BEDROOM].player, set.entityId)
        assertEquals(0.55, set.data["volume_level"] as Double, 1e-9)
    }

    @Test fun tapSelectedRoomAgainOrTheClubDialGoesBackToTheGroup() = runTest {
        val r = setup()
        r.c.turn(+1); advanceTimeBy(250)
        r.c.volumeRoomTap(LIVING); r.c.volumeRoomTap(LIVING)
        assertNull(r.c.state.value.volumeRoom)
        r.c.volumeRoomTap(LIVING)
        r.c.volumeGroupTap()
        assertNull(r.c.state.value.volumeRoom)
        assertTrue(r.c.state.value.volumeShown)
        r.c.turn(+1); advanceTimeBy(250)
        assertEquals(2, r.ha.all("script", E.VOLUME_SCRIPT).size)
        assertTrue(r.ha.all("media_player", "volume_set").isEmpty())
    }

    @Test fun hides4sAfterTheLastTurnOrTapThenResetsToTheGroup() = runTest {
        val r = setup()
        r.c.turn(+1)
        advanceTimeBy(3_000); r.c.volumeRoomTap(LIVING) // a tap restarts the 4 s
        advanceTimeBy(3_000); r.c.turn(+1) // so does a turn
        advanceTimeBy(3_900); runCurrent()
        assertTrue(r.c.state.value.volumeShown)
        assertEquals(LIVING, r.c.state.value.volumeRoom)
        advanceTimeBy(200); runCurrent()
        assertFalse(r.c.state.value.volumeShown)
        assertNull(r.c.state.value.volumeRoom)
        // Next turn opens it again on the group.
        val before = r.ha.all("script", E.VOLUME_SCRIPT).size
        r.c.turn(+1); advanceTimeBy(250)
        assertNull(r.c.state.value.volumeRoom)
        assertEquals(before + 1, r.ha.all("script", E.VOLUME_SCRIPT).size)
    }

    @Test fun clubDialTapFromAnotherPageGoesToMediaWithTheGroup() = runTest {
        val r = setup()
        r.c.selectPage(Page.CLIMATE)
        r.c.volumeGroupTap()
        assertEquals(Page.MEDIA, r.c.state.value.page)
        assertTrue(r.c.state.value.volumeShown)
        assertNull(r.c.state.value.volumeRoom)
    }

    @Test fun tvPageKnobOnSonosShowsThePopupSerifDoesNot() = runTest {
        val r = setup()
        r.c.selectPage(Page.TV)
        r.c.turn(+1)
        assertTrue(r.c.state.value.volumeShown)
        assertEquals(Page.TV, r.c.state.value.page)
        r.c.volumeGroupTap() // stays on TV: the knob is Sonos here
        assertEquals(Page.TV, r.c.state.value.page)
        r.c.hideVolume()
        r.settings.value = r.settings.value.copy(tvVolumeTarget = TvVolumeTarget.SERIF_TV)
        r.c.turn(+1)
        assertFalse(r.c.state.value.volumeShown)
        assertEquals("TV volume +1", r.c.state.value.toast)
    }

    @Test fun appsPageAndBackgroundKeepTheToast() = runTest {
        val r = setup()
        r.c.selectPage(Page.APPS)
        r.c.turn(+1)
        assertFalse(r.c.state.value.volumeShown)
        assertEquals("Volume 34", r.c.state.value.toast)
    }

    @Test fun changingPageOrOpeningPlaylistsHidesIt() = runTest {
        val r = setup()
        r.c.turn(+1); r.c.volumeRoomTap(LIVING)
        r.c.selectPage(Page.LIGHTS)
        assertFalse(r.c.state.value.volumeShown)
        assertNull(r.c.state.value.volumeRoom)
        r.c.selectPage(Page.MEDIA); r.c.turn(+1)
        r.c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, true)); advanceTimeBy(700) // hold = Playlists
        r.c.onModuleEvent(ModuleEvent.Key(Module.KNOB_KEY, 0, false))
        assertFalse(r.c.state.value.volumeShown)
    }

    @Test fun alarmRingingKnobDoesNotOpenIt() = runTest {
        val r = setup()
        r.ha.set(E.ALARM_RINGING, "on")
        r.c.turn(+1)
        assertFalse(r.c.state.value.volumeShown)
    }
}
