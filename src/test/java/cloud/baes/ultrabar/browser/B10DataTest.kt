package cloud.baes.ultrabar.browser

import cloud.baes.ultrabar.ha.EntityState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B10 step 1: Sets parsing and formatting, HA browse parsing, MA rooms, thumbnail sizing. */
class B10DataTest {
    @Test fun libraryParsesWithDisplayFields() {
        val l = Fixtures.library
        assertEquals(20, l.sets.size); assertEquals(6, l.shows.size); assertEquals(12, l.albums.size)
        assertEquals(4, l.lanes.size)
        val pdm = l.sets.first { it.id == "9ab490a7970f" }
        assertEquals("Purple Disco Machine", pdm.dj)
        assertEquals("Purple Disco Tales November", pdm.event)
        assertEquals("1 h 01", pdm.dur)
        assertEquals("2026", pdm.year)
        val mg = l.sets.first { it.id == "6e335a9f051e" }
        assertEquals("Cafe Del Mar Defected Malta", mg.event)
        assertEquals("Disco & House", mg.laneShort)
        assertTrue(mg.uri.startsWith("filesystem_smb--demo0001://track/Sets/"))
        assertEquals("48's Audio Lab/48's Audio Lab @ Hip Hop I Love 2.0.1 (Trap House Playlist).mkv", l.sets.first { it.id == "9901daaab815" }.video)
        assertEquals("DJH411Y", l.sets.first { it.id == "e58e6f9ea491" }.dj) // digits: left alone
        assertEquals("All Day I Dream", l.shows.first { it.id == "1b92b5eda448" }.event)
    }

    @Test fun albumsMosAndEditions() {
        val l = Fixtures.library
        assertEquals(6, l.mos.size)
        val a = l.albums.first { it.id == "ab1b8435c416" }
        assertEquals("AU", a.edition); assertEquals("Sessions One", a.shortName); assertEquals(41, a.tracks)
        assertNull(l.albums.first { it.id == "e7953824b570" }.edition)
    }

    @Test fun freshParses() {
        val f = Fixtures.fresh
        assertEquals("2026-W50", f.week); assertEquals(10, f.items.size)
        val i = f.items.first()
        assertEquals("https://i.ytimg.com/vi/1Oo1UunWpIM/mqdefault.jpg", i.thumb)
        assertEquals("7 of their sets", i.tag)
        assertEquals("1 h 05", i.dur)
    }

    @Test fun durations() {
        assertEquals("45 min", Fmt.dur(45 * 60 + 20)); assertEquals("1 h 00", Fmt.dur(3628)); assertEquals("2 h 11", Fmt.dur(2 * 3600 + 11 * 60)); assertEquals("", Fmt.dur(0))
        assertEquals('#', Fmt.letter("48's Audio Lab")); assertEquals('P', Fmt.letter("purple"))
        assertNull(Fmt.year("0000"))
    }

    @Test fun maRootHidesTracksPodcastsMediaSourcesAndEmptyRadio() {
        val root = HaBrowse.node(Fixtures.result("ha-browse-club_2-root.json"))!!
        assertEquals(15, root.children.size)
        val shown = HaBrowse.maRoot(root.children, radioStations = 0).map { it.title }
        assertEquals(listOf("Artists", "Albums", "Playlists", "Radio Browser"), shown)
        assertTrue("Radio stations" in HaBrowse.maRoot(root.children, radioStations = 3).map { it.title })
        assertEquals(0, HaBrowse.node(Fixtures.result("ha-browse-club_2-radio-empty.json"))!!.children.size)
    }

    @Test fun playlistsAndAlbumsParse() {
        val pl = HaBrowse.node(Fixtures.result("ha-browse-club_2-playlists.json"))!!.children
        assertEquals(20, pl.size)
        assertTrue(pl.all { it.isPlaylist && it.canPlay && it.contentId.startsWith("library://playlist/") })
        assertEquals("playlist", pl.first().maType)
        val al = HaBrowse.node(Fixtures.result("ha-browse-club_2-albums.first15.json"))!!.children
        assertEquals("album", al.first().maType)
        assertEquals("Ministry of Sound", al.first().artistPart)
    }

    @Test fun maImageproxyAlwaysRewrittenToAnAcceptedSize() {
        val u = "http://music-assistant.local:8095/imageproxy/abc?size=0"
        assertEquals("http://music-assistant.local:8095/imageproxy/abc?size=160", ArtUrls.sized(u, 132))
        assertEquals("http://music-assistant.local:8095/imageproxy/abc?size=256", ArtUrls.sized(u, 188))
        assertEquals("http://music-assistant.local:8095/imageproxy/abc?size=512", ArtUrls.sized(u, 334))
        assertEquals("http://music-assistant.local:8095/imageproxy/abc?size=160", ArtUrls.sized("http://music-assistant.local:8095/imageproxy/abc", 100))
        assertEquals("https://r2.theaudiodb.com/x.jpg", ArtUrls.sized("https://r2.theaudiodb.com/x.jpg", 132))
    }

    private fun st(id: String, name: String, app: String?, state: String = "idle", type: String? = "player") = EntityState(id, state, JsonObject(buildMap {
        put("friendly_name", JsonPrimitive(name)); app?.let { put("app_id", JsonPrimitive(it)) }; type?.let { put("mass_player_type", JsonPrimitive(it)) }
    }))

    @Test fun roomsResolveByNameAndAppIdNotSlug() {
        // As seen 2026-12-12: Office is media_player.bathroom_2, Bathroom is not in MA, Sonos twins share the names.
        val states = listOf(
            st("media_player.club_2", "Club", "music_assistant", "playing"), st("media_player.club", "Club", null, "playing", null),
            st("media_player.living_room", "Living Room", "music_assistant"), st("media_player.unnamed_room_5", "Living Room", null, type = null),
            st("media_player.unnamed_room_7", "Bedroom", "music_assistant"), st("media_player.bedroom_6", "Bedroom", null, "off", "group"),
            st("media_player.bathroom_2", "Office", "music_assistant"), st("media_player.play_2", "Bathroom", null, "unavailable", null),
            st("media_player.hue", "hue", "music_assistant", type = "group"),
        )
        val r = MaRooms.resolve(states).associate { it.name to it.entity }
        assertEquals("media_player.club_2", r["Club"]); assertEquals("media_player.living_room", r["Living Room"])
        assertEquals("media_player.unnamed_room_7", r["Bedroom"]); assertEquals("media_player.bathroom_2", r["Office"])
        assertNull(r["Bathroom"])
        assertTrue(MaRooms.complete(MaRooms.resolve(states)))
        assertFalse(MaRooms.complete(MaRooms.resolve(states.take(3))))
    }

    @Test fun roomsResolveWhenSonosPlaysItsOwnSourceAndTypeIsUnknown() {
        // As seen 2026-12-18 on MA 2.11: Sonos rooms are type "unknown", and Club's app_id is the album it plays outside MA.
        val states = listOf(
            st("media_player.club_2", "Club", "The Annual 2026 (AU) Disc 1", "playing", "unknown"), st("media_player.club", "Club", null, "playing", null),
            st("media_player.living_room", "Living Room", "music_assistant", type = "unknown"),
            st("media_player.unnamed_room_7", "Bedroom", "music_assistant", type = "unknown"), st("media_player.bedroom_6", "Bedroom", null, "off", "group"),
            st("media_player.bathroom_2", "Office", "music_assistant", type = "unknown"), st("media_player.play_2", "Bathroom", "music_assistant"),
            st("media_player.hue_music_area", "Bathroom", "music_assistant", type = "light"),
        )
        assertEquals(
            listOf("media_player.club_2", "media_player.living_room", "media_player.unnamed_room_7", "media_player.play_2", "media_player.bathroom_2"),
            MaRooms.resolve(states).map { it.entity },
        )
    }

    @Test fun thumbnailSampleSizeAndCacheKey() {
        assertEquals(2, Thumbs.sampleSize(500, 500, 132, 132)) // 500 -> 250, then scaled to 132
        assertEquals(1, Thumbs.sampleSize(320, 180, 234, 132))
        assertEquals(1, Thumbs.sampleSize(160, 160, 132, 132))
        assertEquals(Thumbs.key("http://ha/api/x?token=abc&w=1", 132, 132), Thumbs.key("http://ha/api/x?token=zzz&w=1", 132, 132))
    }
}
