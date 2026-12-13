package cloud.baes.ultrabar.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.baes.ultrabar.browser.Level
import cloud.baes.ultrabar.browser.Rows
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.input.ModuleEvent
import cloud.baes.ultrabar.voice.VoicePhase
import cloud.baes.ultrabar.voice.VoiceState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * B12 glass look: every page and overlay on the colour field, with the browser and its
 * fixture library wired in (Sets tile, Library chip) as on the real bar. Output: screenshots/b12_*.png.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class B12ScreenshotTest : BrowserShotBase() {
    @Test fun media() = shoot("b12_01_media") { b.refresh() }
    /** MOS tapped: its cover (blue) tints the field's right end harbour. */
    @Test fun mediaMos() = shoot("b12_02_media_mos_playing") { b.refresh(); c.playMix(4) }
    @Test fun mediaNoArt() = shoot("b12_03_media_no_art") {
        b.refresh(); ha.set(E.PLAYER, "playing", "entity_picture" to null, "media_title" to "Radio", "media_artist" to "Triple J", "media_content_id" to "radio")
    }
    @Test fun library() = shoot("b12_04_library") { c.openBrowser() }
    @Test fun sets() = shoot("b12_05_sets") { c.openBrowser(Level.Sets()); b.turn(1); b.turn(1) }
    @Test fun setPage() = shoot("b12_06_set_page") {
        c.openBrowser(Level.Sets())
        b.tap(Rows.row(b.state.value).indexOfFirst { it.title.startsWith("Dimitri") }.coerceAtLeast(0))
    }
    @Test fun playIn() = shoot("b12_07_play_in") { c.openBrowser(Level.Sets()); b.openPlayIn() }
    @Test fun climate() = shoot("b12_08_climate") { c.selectPage(Page.CLIMATE) }
    @Test fun climateHeat() = shoot("b12_09_climate_heat") { c.selectPage(Page.CLIMATE); c.setHvac("heat"); c.setFan("high") }
    @Test fun blinds() = shoot("b12_10_blinds") { c.selectPage(Page.BLINDS) }
    @Test fun lights() = shoot("b12_11_lights") { c.selectPage(Page.LIGHTS) }
    @Test fun lightsOn() = shoot("b12_12_lights_on") { c.selectPage(Page.LIGHTS); c.toggleLamp(1); c.toggleLamp(4) }
    @Test fun lightPopup() = shoot("b12_13_light_popup") { c.selectPage(Page.LIGHTS); c.openLight(0) }
    @Test fun tv() = shoot("b12_14_tv") { c.selectPage(Page.TV) }
    @Test fun apps() = shoot("b12_15_apps") { c.selectPage(Page.APPS) }
    @Test fun volume() = shoot("b12_16_volume") { c.onModuleEvent(ModuleEvent.Rotate(+1)); c.volumeRoomTap(0) }
    @Test fun screensaver() = shoot("b12_17_screensaver") { ha.set(E.NIGHT, "on"); c.startScreensaver() }
    @Test fun settings() = shoot("b12_18_settings") { c.openSettings(true) }
    @Test fun voice() = shoot("b12_19_voice") { voice.value = VoiceState(VoicePhase.DONE, transcript = "Turn the neon on", reply = "Turned on the neon") }
    @Test fun doorbell() = shoot("b12_20_alert_doorbell") {
        ha.set(E.DOORBELL, Instant.ofEpochMilli(fixedNow - 20_000).toString(), "event_type" to "ring"); c.evaluateAlerts()
    }
    @Test fun voiceSearch() = shoot("b12_21_voice_search") { b.voiceSearch = { true }; c.openBrowser(Level.Sets()); b.startVoiceSearch() }
    /** B13/B14: TV film/show plays on the TV while Club speaker carries its sound -> 2:3 poster in Now Playing + Plex Library tile. */
    @Test fun tvPoster() = shoot("b13_22_tv_poster") {
        b.refresh()
        c.plex = cloud.baes.ultrabar.plex.PlexBrowser(scope, ha, settings, sourceFor = { cloud.baes.ultrabar.plex.DemoPlexSource }, clock = { fixedNow })
        c.selectPage(Page.TV)
        ha.set(E.PLAYER, "playing", "source" to "TV", "media_title" to "TV", "entity_picture" to null, "volume_level" to 0.44, "group_members" to listOf(E.PLAYER))
        ha.set(E.VIDEO_PLAYERS[0], "playing", "media_content_type" to "movie", "media_title" to "Midnight Horizon (2026)",
            "app_name" to "Plex", "entity_picture" to "/demo/poster/horizon", "media_duration" to 7200, "media_position" to 2450)
    }
    /** B13: Screensaver showing the 2:3 film poster when watching a movie on the TV. */
    @Test fun screensaverPoster() = shoot("b13_23_screensaver_poster") {
        ha.set(E.NIGHT, "on")
        ha.set(E.PLAYER, "playing", "source" to "TV", "media_title" to "TV", "entity_picture" to null)
        ha.set(E.VIDEO_PLAYERS[0], "playing", "media_content_type" to "movie", "media_title" to "Midnight Horizon (2026)",
            "app_name" to "Plex", "entity_picture" to "/demo/poster/horizon")
        c.startScreensaver()
    }
}
