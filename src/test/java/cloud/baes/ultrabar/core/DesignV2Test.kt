package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.DemoHa
import cloud.baes.ultrabar.ha.ServiceCall
import cloud.baes.ultrabar.voice.Chime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.0 design round: one Climate page, edge-swipe back, BÆOLINK / Unjoin all, quiet chimes. */
@OptIn(ExperimentalCoroutinesApi::class)
class DesignV2Test {
    private fun TestScope.setup(s: Settings = Settings(demo = true)): Pair<Controller, DemoHa> {
        val ha = DemoHa()
        val c = Controller(backgroundScope, ha, MutableStateFlow(s), clock = { testScheduler.currentTime })
        return c to ha
    }

    private fun DemoHa.last(domain: String, service: String): ServiceCall? = calls.lastOrNull { it.domain == domain && it.service == service }

    @Test fun bigPillCyclesFourPagesWithoutBlinds() = runTest {
        val (c, _) = setup()
        val seen = mutableListOf(c.state.value.page)
        repeat(4) { c.cyclePage(); seen += c.state.value.page }
        assertEquals(listOf(Page.MEDIA, Page.CLIMATE, Page.LIGHTS, Page.TV, Page.MEDIA), seen)
    }

    @Test fun pickingABlindMovesTheKnobAndTouchingTheAirconBringsItBack() = runTest {
        val (c, _) = setup()
        c.selectPage(Page.CLIMATE)
        c.selectBlind(1)
        assertEquals(Page.BLINDS, c.state.value.page)
        assertEquals(1, c.state.value.selectedBlind)
        c.focusClimate()
        assertEquals(Page.CLIMATE, c.state.value.page)
        // Picking a blind from any other page doesn't jump pages.
        c.selectPage(Page.LIGHTS); c.selectBlind(0)
        assertEquals(Page.LIGHTS, c.state.value.page)
    }

    @Test fun edgeSwipeClosesThePopupFirstThenGoesBack() = runTest {
        val (c, _) = setup()
        c.selectPage(Page.CLIMATE)
        c.selectPage(Page.LIGHTS)
        c.openLight(0)
        assertEquals("light", c.back())
        assertNull(c.state.value.lightPopup)
        assertEquals(Page.LIGHTS, c.state.value.page)
        assertEquals("page", c.back())
        assertEquals(Page.CLIMATE, c.state.value.page)
        assertEquals("page", c.back())
        assertEquals(Page.MEDIA, c.state.value.page)
        assertEquals("none", c.back())
    }

    @Test fun edgeSwipeFromBlindsFocusStaysOnTheClimatePage() = runTest {
        val (c, _) = setup()
        c.selectPage(Page.TV)
        c.selectPage(Page.CLIMATE); c.selectBlind(0)
        assertEquals("page", c.back())
        assertEquals(Page.CLIMATE, c.state.value.page)
        c.back()
        assertEquals(Page.TV, c.state.value.page)
    }

    @Test fun edgeSwipeClosesSettingsAndPin() = runTest {
        val (c, _) = setup()
        c.openSettings(true)
        assertEquals("settings", c.back())
        assertFalse(c.state.value.settingsOpen)
    }

    @Test fun roomTileTurnsOffOnlyWhatIsOnAndNeverTurnsAnythingOn() = runTest {
        val (c, ha) = setup()
        val i = E.LIGHT_AREAS.indexOfFirst { it.name == "Bathroom" }
        E.LIGHT_AREAS[i].lights.forEach { ha.set(it, "off") }
        ha.set("light.bathroom_mirror_led", "on"); ha.set("light.bedroom_lights", "on")
        c.areaLightsOff(i); runCurrent()
        val call = ha.calls.single()
        assertEquals("light.turn_off", "${call.domain}.${call.service}")
        assertEquals(listOf("light.bathroom_mirror_led"), call.data["entity_id"]) // not the bedroom
        ha.set("light.bathroom_mirror_led", "off")
        c.areaLightsOff(i); runCurrent()
        assertEquals(1, ha.calls.size) // all off already: nothing sent
    }

    @Test fun tappingAQueuedTrackJumpsThereAndBackClosesThePanel() = runTest {
        val (c, ha) = setup()
        c.toggleQueue(); c.loadQueue()
        c.playQueueItem(UpNextItem("Slow Tide", null, 7)); runCurrent()
        assertEquals(7, ha.calls.last { it.service == "play_queue" }.data["queue_position"])
        assertEquals("queue", c.back())
        assertFalse(c.state.value.queueShown)
    }

    @Test fun tvTilesShowEachTvAndRunItsOwnPowerScript() = runTest {
        val (c, ha) = setup()
        assertFalse(E.bedTvOn(ha.entities.value))
        c.toggleBedTv(); runCurrent()
        assertEquals("bedroom_tv_power_toggle", ha.calls.last().service)
        assertTrue(E.bedTvOn(ha.entities.value))
        // Only the Google TV awake still counts as on, like the script; unavailable doesn't.
        E.BED_TV.forEach { ha.set(it, "unavailable") }
        assertFalse(E.bedTvOn(ha.entities.value))
        ha.set(E.BED_TV[1], "idle"); assertTrue(E.bedTvOn(ha.entities.value))
        c.toggleClubTv(); runCurrent()
        assertEquals("club_tv_power_toggle", ha.calls.last().service)
    }

    @Test fun litIconsTakeTheLampColourButNeverOrange() {
        val y = androidx.compose.ui.graphics.Color.Yellow
        listOf(emptyList(), listOf(30.0, 90.0), listOf(45.0, 100.0), listOf(200.0, 10.0)).forEach { assertEquals(y, cloud.baes.ultrabar.ui.litColor(it, y)) }
        assertTrue(cloud.baes.ultrabar.ui.litColor(listOf(300.0, 100.0), y) != y)
    }

    @Test fun mediaShortcutsHaveNoHouseAndDjIsCalledGay() {
        assertEquals(listOf("PDM", "DFP", "Disco", "MOS", "GAY", "Trap"), E.MIXES.map { it.name })
        assertEquals("button.ultrabar_play_dj", E.MIXES[4].button)
    }

    @Test fun lightsPageDividerSitsBeforeTheKitchen() {
        assertEquals(listOf("Kitchen", "Bar"), E.LAMPS.drop(E.CLUB_LAMPS).map { it.name })
    }

    @Test fun screensaverForgetsThePageHistory() = runTest {
        val (c, _) = setup()
        c.selectPage(Page.TV); c.selectPage(Page.LIGHTS)
        c.startScreensaver(); c.touch()
        assertEquals(Page.MEDIA, c.state.value.page)
        assertEquals("none", c.back())
    }

    @Test fun baeoLinkTogglesAndUnjoinAllPressesTheUngroupButton() = runTest {
        val (c, ha) = setup()
        c.toggleBaeoLink()
        assertEquals(E.MUSIC_FOLLOWS, ha.last("input_boolean", "toggle")?.entityId)
        assertFalse(ha.entities.value[E.MUSIC_FOLLOWS]?.isOn == true)
        c.unjoinAll()
        assertEquals(E.SONOS_UNGROUP, ha.last("button", "press")?.entityId)
    }

    @Test fun chimesGoSoftInQuietHoursButTheLeakAlarmDoesNot() = runTest {
        val (c, ha) = setup()
        assertEquals(AlertSound.CHIME, c.softenForQuietHours(AlertSound.CHIME))
        ha.set(E.QUIET_HOURS, "on")
        assertEquals(AlertSound.CHIME_SOFT, c.softenForQuietHours(AlertSound.CHIME))
        assertEquals(AlertSound.ALARM, c.softenForQuietHours(AlertSound.ALARM))
        assertEquals(AlertSound.DOORBELL_SOFT, c.softenForQuietHours(AlertSound.DOORBELL))
        ha.set(E.QUIET_HOURS, "off"); ha.set(E.NIGHT, "on")
        assertEquals(AlertSound.CHIME_SOFT, c.softenForQuietHours(AlertSound.CHIME))
    }

    @Test fun chimeIsShortAndNeverClips() {
        val loud = Chime.pcm(0.55f)
        val soft = Chime.pcm(0.18f)
        assertEquals(Chime.RATE * Chime.DURATION_MS / 1000, loud.size)
        val peakLoud = loud.maxOf { kotlin.math.abs(it.toInt()) }
        val peakSoft = soft.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue(peakLoud in 8_000..32_000)
        assertTrue(peakSoft < peakLoud / 2)
        // It fades out: the last 50 ms are near silence.
        assertTrue(loud.takeLast(Chime.RATE / 20).maxOf { kotlin.math.abs(it.toInt()) } < peakLoud / 4)
    }

    @Test fun longPressOnARoomOpensItsVolumeDialAndItStaysUpSixSeconds() = runTest {
        val (c, ha) = setup()
        val before = ha.calls.size
        c.openRoomVolume(2)
        assertTrue(c.state.value.volumeShown)
        assertEquals(2, c.state.value.volumeRoom)
        assertEquals("opening the popup moves nothing", before, ha.calls.size)
        testScheduler.advanceTimeBy(5_500); testScheduler.runCurrent()
        assertTrue("still up after 5.5 s", c.state.value.volumeShown)
        testScheduler.advanceTimeBy(1_000); testScheduler.runCurrent()
        assertFalse(c.state.value.volumeShown)
    }

    @Test fun livingRoomIsShortOnTheBarButKeepsItsHaName() {
        val lr = E.ROOMS.first { it.player == "media_player.unnamed_room_5" }
        assertEquals("Living Rm", lr.short)
        assertEquals("Living Room", lr.name)
        assertEquals("Bedroom", E.ROOMS.first { it.name == "Bedroom" }.short)
    }
}
