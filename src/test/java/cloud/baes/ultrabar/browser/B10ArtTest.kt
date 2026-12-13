package cloud.baes.ultrabar.browser

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Bae, 2026-12-12: every item gets art. Every fixture item whose source has any art at all must
 * resolve to a real image (steps 1 to 4), and the ones with none must land in the fallback log.
 */
class B10ArtTest {
    private val ha = FixtureHa()
    private val sets = FakeSets()
    private val logFile = File.createTempFile("art-fallback", ".log").apply { delete() }
    private val log = ArtLog(logFile)
    private val r = ArtResolver(ha, sets, { sets.lib }, log)

    private fun browse(name: String) = HaBrowse.node(Fixtures.result(name))!!.children

    @Test fun everySetsItemUsesItsOwnCover() = runTest {
        val l = Fixtures.library
        (l.sets + l.shows).forEach { s ->
            val a = r.resolve(ArtReq.SetsItem(s.id, s.event, s.djRaw, s.kind))
            assertEquals(ArtResult(Art.Url("http://sets.test/art/${s.id}"), ArtStep.OWN), a)
        }
        l.albums.forEach { a -> assertEquals(ArtStep.OWN, r.resolve(ArtReq.SetsAlbum(a.id, a.album)).step) }
    }

    @Test fun aSetWhoseCoverFailsFallsBackToTheDjPhoto() = runTest {
        val s = Fixtures.library.sets.first { it.djRaw == "FUMI" }
        val a = r.resolve(ArtReq.SetsItem(s.id, s.event, s.djRaw), skip = setOf(ArtStep.OWN))
        assertEquals(ArtStep.ARTIST, a.step)
        assertNotEquals(Art.Url("http://sets.test/art/${s.id}"), a.art)
    }

    @Test fun freshUsesYouTubeThumbnails() = runTest {
        Fixtures.fresh.items.forEach { f -> assertEquals(Art.Url(f.thumb), r.resolve(ArtReq.Fresh(f.id, f.title, f.thumb)).art) }
    }

    @Test fun everyPlaylistGetsArtIncludingMosaicsForTheTwoWithout() = runTest {
        val pl = browse("ha-browse-club_2-playlists.json")
        val results = pl.associateWith { r.resolve(ArtReq.Ma(it)) }
        results.forEach { (p, a) -> assertNotEquals("playlist ${p.title}", ArtStep.GENERATED, a.step) }
        val argonaut = results.entries.first { it.key.contentId == "library://playlist/223" }.value
        assertEquals(ArtStep.PARENT, argonaut.step)
        assertTrue(argonaut.art is Art.Mosaic && (argonaut.art as Art.Mosaic).urls.size == 4)
    }

    @Test fun everyAlbumGetsArtIncludingTheOneWithoutAThumbnail() = runTest {
        val al = browse("ha-browse-club_2-albums.first15.json")
        al.forEach { a -> assertNotEquals("album ${a.title}", ArtStep.GENERATED, r.resolve(ArtReq.Ma(a)).step) }
        val piaf = al.first { it.contentId == "library://album/824" }
        // No artist image for "Idith Piaf" (only "Édith Piaf" has one, a different name), so the track's embedded art.
        assertEquals(ArtStep.EMBEDDED, r.resolve(ArtReq.Ma(piaf)).step)
    }

    @Test fun tracksTakeTheirAlbumArtAndSonosFavouritesTheirMixCover() = runTest {
        val track = BrowseItem("A - B", "track", "music", "library://track/1", true, false, null)
        assertEquals(ArtResult(Art.Url("http://album/art"), ArtStep.PARENT), r.resolve(ArtReq.Ma(track, parentArt = "http://album/art")))
        val fav = BrowseItem("Purple Disco Machine - Welcome to Paradise (DJ-Set)", "track", "favorite_item_id", "FV:2/58", true, false, null)
        assertEquals(ArtResult(Art.Res("pdm"), ArtStep.EMBEDDED), r.resolve(ArtReq.Sonos(fav)))
        val dfp = BrowseItem("Dimitri From Paris - Boiler Room London", "track", "favorite_item_id", "FV:2/64", true, false, null)
        assertEquals(ArtStep.EMBEDDED, r.resolve(ArtReq.Sonos(dfp)).step) // "dimitri from paris" = the DFP mix cover
    }

    @Test fun itemsWithNoArtAnywhereAreGeneratedAndLogged() = runTest {
        val artists = browse("ha-browse-club_2-artists.sample.json")
        val res = artists.associateWith { r.resolve(ArtReq.Ma(it)) }
        res.filterKeys { it.thumbnail != null }.values.forEach { assertEquals(ArtStep.OWN, it.step) }
        val none = res.filterKeys { it.thumbnail == null }
        none.values.forEach { assertEquals(ArtStep.GENERATED, it.step) }
        assertEquals(none.size, log.entries.size)
        assertTrue(log.entries.first().contains("\tma\tartist\t2 Chainz\tma:library://artist/"))
        assertEquals(none.size, logFile.readLines().size)
        // Logged once per item, however often it is drawn.
        r.resolve(ArtReq.Ma(none.keys.first()))
        assertEquals(none.size, ArtLog(logFile).also { it.record(ArtReq.Ma(none.keys.first())) }.entries.size + none.size)
    }

    @Test fun foldersDrawTheTileButAreNotLogged() = runTest {
        val dir = BrowseItem("By Category", "directory", "music", "media-source://radio_browser/tag", false, true, null)
        assertEquals(ArtStep.GENERATED, r.resolve(ArtReq.Ma(dir)).step)
        assertTrue(log.entries.isEmpty())
    }

    @Test fun generatedTileIsStablePerTitle() {
        assertEquals(GeneratedArt.colors("Argonaut"), GeneratedArt.colors("Argonaut"))
        assertEquals("A", GeneratedArt.initial("The Annual"))
        assertEquals("4", GeneratedArt.initial("48's Audio Lab"))
    }
}
