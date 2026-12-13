package cloud.baes.ultrabar.browser

import cloud.baes.ultrabar.ha.ServiceCall
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B10 step 2: the browser's stack, rooms, play calls and keep-for-2-minutes rule, without a screen. */
class B10BrowserTest {
    private class Rig(t: TestScope, sets: FakeSets = FakeSets()) {
        val ha = FixtureHa()
        val toasts = ArrayList<String>()
        val b = MediaBrowser(t.backgroundScope, ha, sets, clock = { t.testScheduler.currentTime + 1_000_000 }).also {
            it.toast = { m -> toasts += m }
            it.updateRooms(ha.entities.value)
        }
        val plays: List<ServiceCall> get() = ha.calls.filter { it.service == "play_media" }
    }

    @Test fun libraryRootListsSetsSourcesThenMa() = runTest {
        val r = Rig(this)
        r.b.open(); runCurrent()
        val titles = Rows.row(r.b.state.value).map { it.title }
        assertEquals(listOf("Sets", "Fresh", "MOS", "Albums", "Shows", "Playlists", "Artists", "MA Albums", "Radio", "Favourites"), titles)
        assertEquals("20 sets", Rows.row(r.b.state.value).first().sub)
    }

    @Test fun setsTileOpensNewestAndAPageHasThreePlayActions() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        val s = r.b.state.value
        assertEquals(listOf("Library", "Sets"), s.stack.map { it.crumb })
        val row = Rows.row(s)
        assertEquals(20, row.size)
        assertEquals("6e335a9f051e", row.first().key) // newest by mtime
        assertEquals(listOf("Newest", "By DJ", "Disco & House", "Melodic", "Circuit", "Festival", "Brands"), Rows.chips(s).map { it.label })
        r.b.tap(0)
        assertTrue(r.b.state.value.level is Level.SetPage)
        assertEquals(listOf("Play now", "Play next", "Add to queue"), Rows.pageActions(r.b.state.value).map { it.label })
        assertTrue(Rows.pageInfo(r.b.state.value)!!.meta.let { it.startsWith("2026 · 1 h 09 · Disco, Nu-disco & House") })
    }

    @Test fun playNowGoesThroughMusicAssistantInTheClubThenCloses() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        r.b.tap(0)
        val set = (r.b.state.value.level as Level.SetPage).set
        r.b.push() // Play now is focused first
        val call = r.plays.single()
        assertEquals("music_assistant", call.domain)
        assertEquals("media_player.club_2", call.entityId)
        assertEquals(set.uri, call.data["media_id"]); assertEquals("track", call.data["media_type"]); assertEquals("replace", call.data["enqueue"])
        assertTrue(r.b.isOpen)
        advanceTimeBy(MediaBrowser.CLOSE_AFTER_PLAY_MS + 1); runCurrent()
        assertFalse(r.b.isOpen)
        assertTrue(r.b.recentlyOpen())
    }

    @Test fun queueingTagsTheItemAndStaysOpen() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        r.b.tap(1)
        val page = Rows.pageActions(r.b.state.value)
        r.b.pageAction(page[1]); r.b.pageAction(page[2])
        assertEquals(listOf("next", "add"), r.plays.map { it.data["enqueue"] })
        advanceTimeBy(5_000); runCurrent()
        assertTrue(r.b.isOpen)
        assertTrue((r.b.state.value.level as Level.SetPage).set.id in r.b.state.value.queued)
        assertTrue(r.toasts.last().startsWith("Queued: "))
    }

    @Test fun playInPicksOneRoomOnlyAndResetsToClubOnClose() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        r.b.openPlayIn()
        val rooms = Rows.row(r.b.state.value)
        assertEquals(listOf("Club", "Living Room", "Bedroom", "Bathroom", "Office"), rooms.map { it.title })
        assertFalse(rooms.first { it.title == "Bathroom" }.enabled)
        assertEquals("not in MA", rooms.first { it.title == "Bathroom" }.sub)
        assertEquals("+ Living Room joined", rooms.first().sub)
        r.b.tap(4) // Office
        assertEquals("Office", r.b.state.value.room)
        assertTrue(r.b.state.value.level is Level.Sets) // back where it was
        r.b.playCorner(Rows.row(r.b.state.value).first())
        assertEquals("media_player.bathroom_2", r.plays.single().entityId)
        assertTrue(r.ha.calls.none { it.service == "join" || it.domain == "script" })
        r.b.close()
        assertEquals("Club", r.b.state.value.room)
    }

    @Test fun bathroomCannotBePicked() = runTest {
        val r = Rig(this)
        r.b.open(); runCurrent()
        r.b.openPlayIn(); r.b.tap(3)
        assertEquals("Club", r.b.state.value.room)
        assertTrue(r.toasts.last().contains("Bathroom"))
    }

    @Test fun keptForTwoMinutesThenFresh() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        r.b.tap(2); r.b.close()
        r.b.reopen()
        assertTrue(r.b.state.value.level is Level.SetPage)
        r.b.close()
        advanceTimeBy(MediaBrowser.KEEP_MS + 1)
        assertFalse(r.b.recentlyOpen())
        r.b.reopen(); runCurrent()
        assertEquals(Level.Root, r.b.state.value.level)
    }

    @Test fun backAtTheRootCloses() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        r.b.back(); assertEquals(Level.Root, r.b.state.value.level)
        r.b.back(); assertFalse(r.b.isOpen)
    }

    @Test fun setsOfflineShowsTheRetryTile() = runTest {
        val sets = FakeSets(lib = null)
        val r = Rig(this, sets)
        r.b.open(); runCurrent()
        val first = Rows.row(r.b.state.value).first()
        assertEquals("Bæo Sets didn't answer", first.title)
        assertEquals(TileKind.MESSAGE, first.kind)
        // MA still there.
        assertTrue(Rows.row(r.b.state.value).any { it.title == "Playlists" })
        sets.lib = Fixtures.library
        r.b.tap(0); runCurrent()
        assertEquals("Sets", Rows.row(r.b.state.value).first().title)
    }

    @Test fun knobMovesFocusAndFastTurnsJumpThree() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        r.b.turn(1); assertEquals(1, r.b.state.value.focus)
        advanceTimeBy(500)
        r.b.turn(-5); assertEquals(0, r.b.state.value.focus) // clamped
        advanceTimeBy(500)
        repeat(4) { r.b.turn(1) } // within 200 ms: the 4th moves 3
        assertEquals(6, r.b.state.value.focus)
        assertNull(r.b.state.value.letter)
    }

    @Test fun fastTurnOnByDjJumpsALetter() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets(SetsFilter.ByDj)); runCurrent()
        val row = Rows.row(r.b.state.value)
        repeat(4) { r.b.turn(1) }
        val s = r.b.state.value
        assertTrue(s.letter != null)
        assertEquals(s.letter, Fmt.letter(row[s.focus].title))
        advanceTimeBy(MediaBrowser.LETTER_FADE_MS + 1); runCurrent()
        assertNull(r.b.state.value.letter)
    }

    @Test fun freshBadgeUntilFreshIsOpened() = runTest {
        val prefs = MemoryBrowserPrefs()
        val ha = FixtureHa()
        val b = MediaBrowser(backgroundScope, ha, FakeSets(), prefs)
        b.open(); runCurrent()
        assertTrue(b.state.value.freshUnseen)
        b.go(Level.Fresh)
        assertFalse(b.state.value.freshUnseen)
        assertEquals("2026-W50", prefs.freshSeenWeek)
    }
}
