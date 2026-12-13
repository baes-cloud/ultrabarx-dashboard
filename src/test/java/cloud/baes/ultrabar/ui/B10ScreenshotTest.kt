package cloud.baes.ultrabar.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.baes.ultrabar.browser.FakeSets
import cloud.baes.ultrabar.browser.FixtureHa
import cloud.baes.ultrabar.browser.Level
import cloud.baes.ultrabar.browser.MediaBrowser
import cloud.baes.ultrabar.browser.Rows
import cloud.baes.ultrabar.browser.Thumbs
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The fixture library and covers (../b10-media-browser/art) behind the browser screenshots (B10, B12). */
abstract class BrowserShotBase : ScreenshotTestBase(FixtureHa()) {
    private val files: List<String> = run {
        val dir = java.io.File(javaClass.getResource("/b10/art/alb00.jpg")!!.toURI()).parentFile!!
        dir.list()!!.filter { it.endsWith(".jpg") }.sorted()
    }

    /** Any URL gets one of the mockup covers, the same one every time. */
    private val fetch: suspend (String) -> ByteArray? = { url ->
        val f = files[Math.floorMod(url.substringBefore("?").hashCode(), files.size)]
        javaClass.getResource("/b10/art/$f")!!.readBytes()
    }

    val sets = FakeSets()
    val b: MediaBrowser = run {
        MediaBrowser(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate), ha, sets, clock = { fixedNow }).also {
            it.thumbs = Thumbs(null, fetch, null, Dispatchers.IO)
            c.browser = it
        }
    }

    override fun settle() {
        repeat(12) { Thread.sleep(40); compose.waitForIdle() }
    }
}

/** B10: the media browser's screens with the fixture library. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class B10ScreenshotTest : BrowserShotBase() {
    @Test fun entry() = shoot("b10_01_media_entry") { b.refresh() }
    @Test fun libraryRoot() = shoot("b10_02_library") { c.openBrowser() }
    @Test fun setsNewest() = shoot("b10_03_sets_newest") { c.openBrowser(Level.Sets()); b.turn(1); b.turn(1) }
    @Test fun setPage() = shoot("b10_05_set_page") {
        c.openBrowser(Level.Sets())
        b.tap(Rows.row(b.state.value).indexOfFirst { it.title.startsWith("Dimitri") }.coerceAtLeast(0))
    }
    @Test fun playIn() = shoot("b10_06_play_in") { c.openBrowser(Level.Sets()); b.openPlayIn() }
    @Test fun queued() = shoot("b10_14_queued") {
        c.openBrowser(Level.Sets()); b.tap(1)
        b.pageAction(Rows.pageActions(b.state.value)[2])
    }
    @Test fun offline() = shoot("b10_15_sets_offline") { sets.lib = null; c.openBrowser() }

    @Test fun byDjLetter() = shoot("b10_04_sets_by_dj") {
        c.openBrowser(Level.Sets(cloud.baes.ultrabar.browser.SetsFilter.ByDj)); repeat(4) { b.turn(1) }
    }
    @Test fun mosWall() = shoot("b10_07_mos_wall") { c.openBrowser(Level.Mos()) }
    @Test fun albumPage() = shoot("b10_08_album_page") { c.openBrowser(Level.Albums()); b.tap(0) }
    @Test fun playlists() = shoot("b10_13_playlists") {
        c.openBrowser(); b.tap(Rows.row(b.state.value).indexOfFirst { it.title == "Playlists" })
    }
    @Test fun artistsGenerated() = shoot("b10_16_artists_generated_art") {
        c.openBrowser(); b.tap(Rows.row(b.state.value).indexOfFirst { it.title == "Artists" })
    }

    @Test fun listening() = shoot("b10_11_voice_listening") {
        b.voiceSearch = { true }
        c.openBrowser(Level.Sets()); b.startVoiceSearch()
    }
    @Test fun results() = shoot("b10_12_voice_results") { c.openBrowser(); b.heard("Purple Disco") }

    @Test fun fresh() = shoot("b10_09_fresh") { c.openBrowser(Level.Fresh) }
    @Test fun freshPick() = shoot("b10_10_fresh_pick") { c.openBrowser(Level.Fresh); b.tap(0) }
}
