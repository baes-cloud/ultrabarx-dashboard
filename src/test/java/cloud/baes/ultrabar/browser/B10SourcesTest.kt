package cloud.baes.ultrabar.browser

import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.ha.EntityState
import cloud.baes.ultrabar.ha.ServiceCall
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B10 step 4: MOS, albums, shows, album pages with tracks, the MA tree, Sonos favourites. */
class B10SourcesTest {
    private class Rig(t: TestScope) {
        val ha = FixtureHa()
        val b = MediaBrowser(t.backgroundScope, ha, FakeSets()).also { it.updateRooms(ha.entities.value) }
        val plays: List<ServiceCall> get() = ha.calls.filter { it.service == "play_media" }
        val s get() = b.state.value
    }

    @Test fun mosWallFilters() = runTest {
        val r = Rig(this)
        r.b.open(Level.Mos()); runCurrent()
        assertEquals(listOf("All", "Annuals", "Sessions", "AU", "UK"), Rows.chips(r.s).map { it.label })
        assertEquals(6, Rows.row(r.s).size)
        val lib = Fixtures.library
        MosFilter.entries.forEach { f -> assertEquals(RowsMore.mos(lib, f).size, RowsMore.mos(lib, f).count { it.isMos }) }
        assertTrue(RowsMore.mos(lib, MosFilter.AU).all { it.edition == "AU" })
        val t = Rows.row(r.s).first { it.key == "ab1b8435c416" }
        assertEquals("Sessions One", t.title); assertEquals("AU · 41 tracks", t.sub)
    }

    @Test fun albumPagePlaysInOrderAndTracksStartFromThemselves() = runTest {
        val r = Rig(this)
        r.b.open(Level.Albums()); runCurrent()
        r.b.tap(0); runCurrent()
        val lv = r.s.level as Level.AlbumPage
        assertEquals(listOf("Play album", "Play next", "Add to queue"), Rows.pageActions(r.s).map { it.label })
        assertTrue(Rows.pageInfo(r.s)!!.meta.endsWith("3 tracks · in order"))
        assertEquals(3, Rows.trackCards(r.s).size)
        assertEquals("1  Blessings", Rows.trackCards(r.s).first().title)
        r.b.playTrack(1)
        val call = r.plays.single()
        assertEquals("album", call.data["media_type"]); assertEquals(lv.album.uri, call.data["media_id"]); assertEquals(false, call.data["shuffle"])
        assertEquals(lv.album.uri.substringBefore("://album/") + "://track/Albums/x/1-02 - B - Dior.flac", call.data["start_item"])
        // Knob: actions first, then the tracks.
        r.b.turn(1); r.b.turn(1); r.b.turn(1)
        assertEquals(3, r.s.focus)
    }

    @Test fun showsAreSetTiles() = runTest {
        val r = Rig(this)
        r.b.open(Level.Shows); runCurrent()
        assertEquals(6, Rows.row(r.s).size)
        assertTrue(Rows.row(r.s).all { it.play?.mediaType == "track" })
    }

    @Test fun maPlaylistsOpenAPageWithTracks() = runTest {
        val r = Rig(this)
        r.b.open(); runCurrent()
        r.b.tap(Rows.row(r.s).indexOfFirst { it.title == "Playlists" }); runCurrent()
        val row = Rows.row(r.s)
        assertEquals(20, row.size)
        val argo = row.indexOfFirst { it.key == "ma:library://playlist/223" }
        r.b.tap(argo); runCurrent()
        assertTrue(r.s.level is Level.MaPage)
        assertEquals(4, Rows.trackCards(r.s).size)
        r.b.push() // Play now
        val call = r.plays.single()
        assertEquals("media_player.club_2", call.entityId)
        assertEquals("library://playlist/223", call.data["media_id"]); assertEquals("playlist", call.data["media_type"])
        r.b.playTrack(2)
        assertEquals(Rows.trackTargets(r.s)[2].startItem, r.plays.last().data["start_item"])
    }

    @Test fun maArtistsDrillIn() = runTest {
        val r = Rig(this)
        r.b.open(); runCurrent()
        r.b.tap(Rows.row(r.s).indexOfFirst { it.title == "Artists" }); runCurrent()
        val row = Rows.row(r.s)
        assertEquals(12, row.size)
        assertTrue(r.s.level.alphabetical)
        val a = row.first()
        assertTrue(a.action is TileAction.Open && (a.action as TileAction.Open).level is Level.Ma)
    }

    @Test fun sonosFavouritesOnlyWhileClubIsUp() = runTest {
        val r = Rig(this)
        r.b.open(); runCurrent()
        assertTrue(Rows.row(r.s).any { it.title == "Favourites" })
        r.b.updateRooms(r.ha.entities.value + (E.PLAYER to EntityState(E.PLAYER, "unavailable", JsonObject(emptyMap()))))
        assertFalse(Rows.row(r.s).any { it.title == "Favourites" })
    }

    @Test fun sonosFavouritePlaysThroughSonosOnTheClub() = runTest {
        val r = Rig(this)
        val fav = BrowseItem("Purple Disco Machine - Welcome to Paradise (DJ-Set)", "track", "favorite_item_id", "FV:2/58", true, false, null)
        val t = RowsMore.maTarget(fav, sonos = true)!!
        r.b.play(t, MediaBrowser.Enqueue.NOW, "x")
        val call = r.plays.single()
        assertEquals("media_player", call.domain); assertEquals(E.PLAYER, call.entityId)
        assertEquals("FV:2/58", call.data["media_content_id"]); assertEquals("favorite_item_id", call.data["media_content_type"])
    }
}
