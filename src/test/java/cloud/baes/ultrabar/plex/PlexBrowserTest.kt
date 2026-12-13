package cloud.baes.ultrabar.plex

import cloud.baes.ultrabar.browser.Thumbs
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.DemoHa
import cloud.baes.ultrabar.ha.EntityMap
import cloud.baes.ultrabar.ha.EntityState
import cloud.baes.ultrabar.ha.HaApi
import cloud.baes.ultrabar.ha.ServiceCall
import cloud.baes.ultrabar.ha.CallOutcome
import cloud.baes.ultrabar.input.DotKeys
import cloud.baes.ultrabar.input.Module
import cloud.baes.ultrabar.input.ModuleEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import cloud.baes.ultrabar.ui.isTvAudioInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlexBrowserTest {

    // ---- pure URL & JSON parser tests ------------------------------------------------------

    @Test fun urlsAndDeepLinkMatchAstrion() {
        assertEquals("http://plex.local:32400/library/onDeck", PlexUrl.url("http://plex.local:32400/", "", "/library/onDeck"))
        assertEquals("http://plex.local:32400/library/onDeck?X-Plex-Token=tok", PlexUrl.url("http://plex.local:32400", "tok", "/library/onDeck"))
        assertEquals("http://plex.local:32400/a?b=1&X-Plex-Token=tok", PlexUrl.url("http://plex.local:32400", "tok", "/a?b=1"))

        val thumb = PlexUrl.thumbUrl("http://plex.local:32400", "tok", "/library/metadata/1/thumb/9", 140, 210)
        assertTrue(thumb.contains("/photo/:/transcode?width=140&height=210&minSize=1&upscale=1&url=%2Flibrary%2Fmetadata%2F1%2Fthumb%2F9"))
        assertTrue(thumb.endsWith("&X-Plex-Token=tok"))

        // Security hygiene: Thumbs cache key must strip X-Plex-Token.
        assertFalse(Thumbs.key(thumb, 140, 210).contains("tok"))

        val dl = PlexUrl.deepLink("abc123", "4242")
        assertTrue(dl.startsWith("input keyevent KEYCODE_WAKEUP; sleep 1; cmd hdmi_control onetouchplay;"))
        assertTrue(dl.contains("plex://server://abc123/com.plexapp.plugins.library/library/metadata/4242"))
    }

    @Test fun parsesSectionsOnDeckLibraryAndSearchHubs() {
        val secJson = Json.parseToJsonElement("""
            {"MediaContainer":{"Directory":[
                {"key":"1","title":"Movies","type":"movie"},
                {"key":"2","title":"TV","type":"show"},
                {"key":"3","title":"Music","type":"artist"},
                {"key":"4","title":"MTV","type":"movie"}
            ]}}
        """).jsonObject
        val secs = PlexParse.sections(secJson)
        assertEquals(listOf("Movies", "TV", "MTV"), secs.map { it.title })

        val onDeckJson = Json.parseToJsonElement("""
            {"MediaContainer":{"Metadata":[
                {"ratingKey":"10","type":"episode","title":"Destroyer of Worlds","grandparentTitle":"3 Body Problem",
                 "parentIndex":"1","index":"3","grandparentThumb":"/t/show","viewOffset":"120000"},
                {"ratingKey":"11","type":"movie","title":"Arrival","year":"2016","thumb":"/t/arr","viewCount":"1"}
            ]}}
        """).jsonObject
        val deck = PlexParse.entries(onDeckJson, shelfStyle = true)
        assertEquals(2, deck.size)
        assertEquals("3 Body Problem", deck[0].title)
        assertEquals("S1E3", deck[0].subtitle)
        assertEquals("/t/show", deck[0].thumb)
        assertTrue(deck[0].resume)
        assertFalse(deck[0].wideThumb)
        assertTrue(deck[1].watched)

        val hubsJson = Json.parseToJsonElement("""
            {"MediaContainer":{"Hub":[
                {"type":"movie","Metadata":[
                    {"ratingKey":"1","type":"movie","title":"Dune","year":"1984","librarySectionTitle":"Movies"},
                    {"ratingKey":"2","type":"movie","title":"Dune Live","year":"2024","librarySectionTitle":"MTV"}
                ]},
                {"type":"show","Metadata":[
                    {"ratingKey":"3","type":"show","title":"Dune: Prophecy","year":"2024","leafCount":"6","viewedLeafCount":"6"}
                ]},
                {"type":"episode","Metadata":[
                    {"ratingKey":"4","type":"episode","title":"Dune","grandparentTitle":"Tiny World","parentIndex":"2","index":"6"}
                ]},
                {"type":"artist","Metadata":[{"ratingKey":"99","type":"artist","title":"Ignored Music"}]}
            ]}}
        """).jsonObject
        val groups = PlexParse.searchHubs(hubsJson)
        assertEquals(listOf("Movies", "MTV", "TV shows", "Episodes"), groups.map { it.first })
        assertTrue(groups[2].second.single().watched)
        assertEquals("Tiny World · S2E6", groups[3].second.single().subtitle)
        assertTrue(groups[3].second.single().wideThumb)
    }

    // ---- browser navigation, show drill-down, search & hardware keys -----------------------

    private fun TestScope.demoRig(): Pair<Controller, PlexBrowser> {
        val ha = DemoHa()
        val settings = MutableStateFlow(Settings(demo = true))
        val c = Controller(backgroundScope, ha, settings, clock = { testScheduler.currentTime + 1_000_000 })
        val px = PlexBrowser(backgroundScope, ha, settings, clock = { testScheduler.currentTime + 1_000_000 })
        c.plex = px
        runCurrent()
        return c to px
    }

    @Test fun browseLibrariesSortShowAutoPicksFirstUnwatchedAndSearchWorks() = runTest {
        val (c, px) = demoRig()
        c.openPlex(); runCurrent()
        assertTrue(px.isOpen)
        assertEquals(Page.TV, c.state.value.page)
        assertTrue(px.state.value.currentEntries().isNotEmpty())

        // Open Movies -> switch to Unwatched sort.
        val movies = px.state.value.sections.first { it.title == "Movies" }
        px.openSection(movies); runCurrent()
        val allCount = px.state.value.currentEntries().size
        px.selectSort(PlexSort.UNWATCHED); runCurrent()
        val unwatched = px.state.value.currentEntries()
        assertTrue(unwatched.isNotEmpty() && unwatched.size < allCount)
        assertTrue(unwatched.none { it.watched })

        // Open TV -> Severance (Season 1 watched, Season 2 unwatched) -> auto-picks Season 2!
        px.back()
        val tv = px.state.value.sections.first { it.title == "TV" }
        px.openSection(tv); runCurrent()
        val sev = px.state.value.currentEntries().first { it.title == "Severance" }
        px.openEntry(sev); runCurrent()
        assertTrue(px.state.value.level is PlexLevel.Show)
        assertEquals(1, px.state.value.pickedSeason[sev.key])
        assertTrue(px.state.value.currentEntries().any { it.badge == "S2E1" })

        // Typed debounced search + voice search.
        px.openSearch()
        px.updateQuery("dune")
        advanceTimeBy(500); runCurrent()
        val groups = px.state.value.searchGroups!!
        assertTrue(groups.any { it.first == "Movies" })
        assertTrue(groups.any { it.first == "Episodes" })
    }

    @Test fun knobNavigatesPlexAndTvTabClosesWhileOtherPagesHide() = runTest {
        val (c, px) = demoRig()
        c.openPlex(); runCurrent()
        c.onModuleEvent(ModuleEvent.Rotate(+1)); runCurrent()
        assertEquals(1, px.state.value.focus)
        assertFalse(c.state.value.volumeShown)

        // Small top hold starts voice search in Plex when voiceSearch is wired.
        var voiceCalled = false
        px.voiceSearch = { cb -> voiceCalled = true; cb("dune"); true }
        c.onModuleEvent(ModuleEvent.Key(Module.DOT_KEY, DotKeys.SMALL_TOP, true))
        advanceTimeBy(700)
        c.onModuleEvent(ModuleEvent.Key(Module.DOT_KEY, DotKeys.SMALL_TOP, false))
        runCurrent()
        assertTrue(voiceCalled)
        assertTrue(px.state.value.level is PlexLevel.Search)
        assertEquals("dune", px.state.value.searchQuery)

        // Switching away hides Plex; returning to TV restores it; tapping TV again closes it.
        c.selectPage(Page.MEDIA)
        assertFalse(px.isOpen)
        c.selectPage(Page.TV)
        assertTrue(px.isOpen)
        c.selectPage(Page.TV)
        assertFalse(px.isOpen)
    }

    // ---- live playback (cold-TV wake + CEC + Plex deep link + fallback) --------------------

    private class LiveFakeHa : HaApi {
        override val connection: StateFlow<ConnState> = MutableStateFlow(ConnState.CONNECTED)
        private val _entities = MutableStateFlow<EntityMap>(emptyMap())
        override val entities: StateFlow<EntityMap> = _entities
        override val outcomes: SharedFlow<CallOutcome> = MutableSharedFlow()
        val calls = mutableListOf<ServiceCall>()

        fun put(id: String, state: String, vararg attrs: Pair<String, String>) {
            _entities.value = _entities.value + (id to EntityState(id, state, JsonObject(attrs.associate { it.first to JsonPrimitive(it.second) })))
        }
        override fun start() {}
        override fun stop() {}
        override fun call(call: ServiceCall) { calls += call }
        override suspend fun fetchBytes(path: String): ByteArray? = null
    }

    @Test fun livePlaybackWakesSleepingTvAndFiresPlexDeepLink() = runTest {
        val ha = LiveFakeHa()
        val adbId = "media_player.test_adb"
        val tvId = "media_player.test_tv"
        ha.put(adbId, "off")
        val settings = MutableStateFlow(Settings(
            demo = false,
            plexUrl = "http://plex.local:32400",
            plexAdbEntity = adbId,
            plexTvEntity = tvId,
            plexPlayEntity = "media_player.test_plex",
        ))
        val px = PlexBrowser(backgroundScope, ha, settings, sourceFor = { DemoPlexSource })
        val statuses = mutableListOf<String?>()
        val item = PlexEntry("777", "movie", "Dune: Part Two", "2024", null, resume = true)

        val job = launch {
            assertTrue(px.dispatchPlay(item) { statuses += it })
        }
        advanceTimeBy(600); runCurrent()
        // Should have turned on the TV via androidtv_remote.
        assertEquals("turn_on", ha.calls.single().service)
        assertEquals(tvId, ha.calls.single().entityId)

        // Simulate ADB waking up, then Plex foregrounding.
        ha.put(adbId, "idle", "app_id" to "com.google.android.tvlauncher")
        advanceTimeBy(600); runCurrent()
        val adbCall = ha.calls.last()
        assertEquals("androidtv", adbCall.domain)
        assertEquals("adb_command", adbCall.service)
        assertEquals(adbId, adbCall.entityId)
        assertTrue((adbCall.data["command"] as String).contains("plex://server://demo-plex-machine/com.plexapp.plugins.library/library/metadata/777"))

        ha.put(adbId, "playing", "app_id" to PlexBrowser.PLEX_APP)
        advanceTimeBy(600); runCurrent()
        job.join()
        assertEquals("Playing on the TV", statuses.last())
    }

    @Test fun livePlaybackFallsBackToPlayMediaWithoutAdbEntity() = runTest {
        val ha = LiveFakeHa()
        val settings = MutableStateFlow(Settings(
            demo = false,
            plexUrl = "http://plex.local:32400",
            plexAdbEntity = "",
            plexTvEntity = "",
            plexPlayEntity = "media_player.test_plex",
        ))
        val px = PlexBrowser(backgroundScope, ha, settings, sourceFor = { DemoPlexSource })
        val item = PlexEntry("888", "movie", "Arrival", "2016", null, resume = true)
        assertTrue(px.dispatchPlay(item) {})
        val c = ha.calls.single()
        assertEquals("media_player", c.domain)
        assertEquals("play_media", c.service)
        assertEquals("media_player.test_plex", c.entityId)
        assertEquals("plex://demo-plex-machine/888?resume=1", c.data["media_content_id"])
    }

    // ---- regression tests for B14 live-hardware & static audit fixes -----------------------

    @Test fun seasonShelfParsesParentKeyAndDrillsDirectlyIntoRequestedSeason() = runTest {
        val seasonJson = Json.parseToJsonElement("""
            {"MediaContainer":{"Metadata":[
                {"ratingKey":"s3-sn2","type":"season","title":"Season 2","parentTitle":"Severance",
                 "parentRatingKey":"s3","parentThumb":"/t/sev","leafCount":"10","viewedLeafCount":"2"}
            ]}}
        """).jsonObject
        val items = PlexParse.entries(seasonJson, shelfStyle = true)
        assertEquals(1, items.size)
        val sn = items.single()
        assertEquals("Severance", sn.title)
        assertEquals("Season 2", sn.subtitle)
        assertEquals("/t/sev", sn.thumb)
        assertEquals("s3", sn.parentKey)
        assertFalse(sn.wideThumb)

        val (c, px) = demoRig()
        c.openPlex(); runCurrent()
        px.openEntry(sn); runCurrent()
        val lv = px.state.value.level as PlexLevel.Show
        assertEquals("s3", lv.key)
        assertEquals("s3-sn2", lv.initialSeasonKey)
        assertEquals(1, px.state.value.pickedSeason["s3"])
    }

    @Test fun allShelvesUsePosterStyleAndEmptyUnwatchedDoesNotRefetch() = runTest {
        val shelfStyles = mutableListOf<Pair<String, Boolean>>()
        var libraryCalls = 0
        var failChildren = true
        var searchCalls = 0
        val fake = object : PlexSource {
            override val configured = true
            override val hostLabel = "http://plex.local:32400"
            override suspend fun machineId() = "m1"
            override suspend fun sections() = PlexUrl.DEFAULT_SECTIONS
            override suspend fun shelf(path: String, shelfStyle: Boolean, limit: Int): PlexPage {
                shelfStyles += path to shelfStyle
                return PlexPage(listOf(PlexEntry("e1", "episode", "Show", "S1E1", "/t/s", badge = "S1E1")), 1)
            }
            override suspend fun library(section: String, sort: PlexSort, start: Int, size: Int): PlexPage {
                libraryCalls++
                return PlexPage(emptyList(), total = 0)
            }
            override suspend fun children(ratingKey: String): List<PlexEntry>? =
                if (failChildren) null
                else if (ratingKey == "s1") listOf(PlexEntry("sn1", "season", "Season 1", "1 ep", "/t/s1"))
                else listOf(PlexEntry("ep1", "episode", "Pilot", "S1E1", "/t/ep1", wideThumb = true, badge = "S1E1"))
            override suspend fun search(query: String, limit: Int): Pair<List<Pair<String, List<PlexEntry>>>, String?> {
                searchCalls++
                return listOf("Movies" to listOf(PlexEntry("m1", "movie", "Dune", "2021", "/t/m1"))) to null
            }
            override fun thumbUrl(thumb: String, widthPx: Int, heightPx: Int) = thumb
        }

        val ha = DemoHa()
        val settings = MutableStateFlow(Settings(demo = false, plexUrl = "http://plex.local:32400"))
        val px = PlexBrowser(backgroundScope, ha, settings, sourceFor = { fake })
        px.open(); runCurrent()
        px.selectShelf(PlexShelf.NEW_TV); runCurrent()
        px.selectShelf(PlexShelf.ADDED_TV); runCurrent()
        px.selectShelf(PlexShelf.ADDED_MOVIES); runCurrent()
        assertEquals(4, shelfStyles.size)
        assertTrue("All four shelves must request shelfStyle=true", shelfStyles.all { it.second })

        // Empty Unwatched library must fetch exactly once (no infinite paging loop on total == 0).
        val lv = PlexLevel.Library(PlexUrl.DEFAULT_SECTIONS[0], PlexSort.UNWATCHED)
        px.openSection(lv.section, PlexSort.UNWATCHED); runCurrent()
        px.loadMoreLibrary(lv); runCurrent()
        px.loadMoreLibrary(lv); runCurrent()
        assertEquals(1, libraryCalls)

        // Transient children() == null sets showErrors without caching emptyList; refresh recovers.
        px.openEntry(PlexEntry("s1", "show", "Test Show", "2024", null)); runCurrent()
        assertNotNull(px.state.value.showErrors["s1"])
        assertNull(px.state.value.seasons["s1"])
        failChildren = false
        px.refreshCurrent(); runCurrent()
        assertNull(px.state.value.showErrors["s1"])
        assertEquals(1, px.state.value.currentEntries().size)

        // openSearch(query) and heard(text) each trigger exactly one search (no duplicate calls).
        px.openSearch("dune"); runCurrent()
        assertEquals(1, searchCalls)
        px.voiceSearch = { true }
        px.startVoiceSearch(); runCurrent()
        px.heard("arrival"); runCurrent()
        assertEquals(2, searchCalls)
        assertTrue(px.state.value.level is PlexLevel.Search)
        assertFalse(px.state.value.stack.dropLast(1).any { it is PlexLevel.Search })
    }

    @Test fun liveSourceReusesSingleInstanceAndVoiceStopRunsOnBackAndClose() = runTest {
        val ha = DemoHa()
        val settings = MutableStateFlow(Settings(demo = false, plexUrl = "http://plex.local:32400"))
        val c = Controller(backgroundScope, ha, settings, clock = { testScheduler.currentTime + 1_000_000 })
        val px = PlexBrowser(backgroundScope, ha, settings, clock = { testScheduler.currentTime + 1_000_000 })
        c.plex = px
        assertSame(px.source(), px.source())

        var stops = 0
        px.voiceSearch = { true }
        px.voiceStop = { stops++ }

        px.open(); runCurrent()
        px.startVoiceSearch(); runCurrent()
        assertTrue(px.state.value.listening)
        px.back(); runCurrent()
        assertEquals(1, stops)
        assertFalse(px.state.value.listening)

        px.startVoiceSearch(); runCurrent()
        px.close(); runCurrent()
        assertEquals(2, stops)
        assertFalse(px.state.value.listening)

        // Opening Settings dismisses an active volume popup.
        c.onModuleEvent(ModuleEvent.Rotate(+1)); runCurrent()
        assertTrue(c.state.value.volumeShown)
        c.openSettings(true); runCurrent()
        assertFalse(c.state.value.volumeShown)
    }

    @Test fun tvAudioInputDetectionDistinguishesTvFromMusicAndVideo() {
        val tvSource = EntityState("media_player.club", "playing", JsonObject(mapOf("source" to JsonPrimitive("TV"), "media_title" to JsonPrimitive("TV"))))
        val music = EntityState("media_player.club", "playing", JsonObject(mapOf("media_title" to JsonPrimitive("Club Mix"), "media_artist" to JsonPrimitive("DJ"))))
        val plexMovie = EntityState("media_player.plex", "playing", JsonObject(mapOf("media_content_type" to JsonPrimitive("movie"), "media_title" to JsonPrimitive("Arrival"))))
        assertTrue(isTvAudioInput(tvSource))
        assertFalse(isTvAudioInput(music))
        assertFalse(isTvAudioInput(plexMovie))
        assertFalse(isTvAudioInput(null))
    }
}
