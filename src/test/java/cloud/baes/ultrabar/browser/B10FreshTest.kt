package cloud.baes.ultrabar.browser

import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** B10 step 6: Fresh row, Keep / Skip (explicit taps only), nothing plays from Fresh. */
class B10FreshTest {
    @Test fun freshRowIsWideWithWhyTags() = runTest {
        val b = MediaBrowser(backgroundScope, FixtureHa(), FakeSets())
        b.open(Level.Fresh); runCurrent()
        val row = Rows.row(b.state.value)
        assertEquals(10, row.size)
        assertTrue(row.all { it.kind == TileKind.WIDE && it.play == null })
        assertEquals("7 of their sets", row.first().tag)
    }

    @Test fun keepAndSkipPostOnlyOnTapAndNeverPlay() = runTest {
        val ha = FixtureHa()
        val sets = FakeSets()
        val toasts = ArrayList<String>()
        val b = MediaBrowser(backgroundScope, ha, sets).also { it.toast = { m -> toasts += m } }
        b.open(Level.Fresh); runCurrent()
        assertTrue(sets.writes.isEmpty())
        b.tap(0)
        val page = b.state.value.level as Level.FreshPage
        assertEquals(listOf("Keep", "Skip"), Rows.pageActions(b.state.value).map { it.label })
        assertTrue(Rows.pageInfo(b.state.value)!!.wide)
        b.push(); runCurrent() // Keep is focused first
        assertEquals(listOf("keep ${page.item.id}"), sets.writes)
        assertEquals("Kept: it goes to the Inbox", toasts.last())
        assertEquals(Level.Fresh, b.state.value.level)
        b.tap(1); b.pageAction(Rows.pageActions(b.state.value)[1]); runCurrent()
        assertEquals("skip ${Fixtures.fresh.items[1].id}", sets.writes.last())
        assertTrue(ha.calls.isEmpty())
    }

    @Test fun sonosFavouritesAndFreshHaveNoQueueingWhereItCantWork() = runTest {
        val s = BrowserState(stack = listOf(Level.Root, Level.MaPage(BrowseItem("Fav", "playlist", "favorite_item_id", "FV:2/1", true, true, null), "media_player.club", sonos = true)))
        assertEquals(listOf("Play now"), Rows.pageActions(s).map { it.label })
    }
}
