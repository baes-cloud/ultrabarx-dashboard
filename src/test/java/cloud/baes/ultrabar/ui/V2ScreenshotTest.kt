package cloud.baes.ultrabar.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.baes.ultrabar.browser.Thumbs
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.input.ModuleEvent
import cloud.baes.ultrabar.plex.DemoPlexSource
import cloud.baes.ultrabar.plex.PlexBrowser
import cloud.baes.ultrabar.plex.PlexLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v1.2.0 design round (Astrion / phone widget look, Sea glass Day + Night): every screen in
 * both themes. Output: screenshots/v2/{day,night}_*.png.
 */
abstract class V2Shots(private val night: Boolean) : BrowserShotBase() {
    /** Plain gradient posters per key (no real artwork). */
    private val plexFetch: suspend (String) -> ByteArray? = { key ->
        val wide = "/ep" in key || "/sev" in key
        val w = if (wide) 320 else 200
        val h = if (wide) 180 else 300
        val pals = listOf(0xFF1A2D38 to 0xFF8CBDB5, 0xFF281928 to 0xFFEAC3BD, 0xFF172724 to 0xFFA3BBAE, 0xFF1C2332 to 0xFF8FB3C2)
        val (a, b) = pals[Math.floorMod(key.hashCode(), pals.size)]
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), a.toInt(), b.toInt(), android.graphics.Shader.TileMode.CLAMP)
        })
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        out.toByteArray()
    }

    private val px: PlexBrowser = PlexBrowser(
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        ha, settings, sourceFor = { DemoPlexSource }, clock = { fixedNow },
    ).also {
        it.thumbs = Thumbs(null, plexFetch, null, Dispatchers.IO)
        it.voiceSearch = { true }
        c.plex = it
    }

    private fun both(name: String, setup: () -> Unit) {
        // Night first, before the screen is composed, so Day shots never catch a crossfade.
        ha.set(E.NIGHT, if (night) "on" else "off")
        shoot("${if (night) "night" else "day"}_$name", dir = "screenshots/v2") { setup() }
    }

    private fun lightsOn() {
        ha.set(E.LAMPS[0].light, "on", "brightness" to 153, "color_mode" to "hs", "hs_color" to listOf(300.0, 100.0),
            "supported_color_modes" to listOf("color_temp", "xy"), "min_color_temp_kelvin" to 2200, "max_color_temp_kelvin" to 6500)
        ha.set(E.LAMPS[3].light, "on", "brightness" to 255)
        ha.set(E.LAMPS[4].light, "on", "brightness" to 102, "supported_color_modes" to listOf("brightness"))
    }

    @Test fun media() = both("01_media") { b.refresh() }
    @Test fun mediaLibrary() = both("02_media_library") { c.openBrowser() }
    @Test fun volume() = both("03_volume") { c.onModuleEvent(ModuleEvent.Rotate(+1)); c.volumeRoomTap(0) }
    @Test fun climate() = both("04_climate") {
        ha.set(E.CLIMATE, "cool", "temperature" to 22.0, "current_temperature" to 24.5, "fan_mode" to "auto", "hvac_modes" to listOf("off", "cool"))
        c.selectPage(Page.CLIMATE)
    }
    @Test fun climateBlindsFocus() = both("05_climate_blinds_knob") { c.selectPage(Page.CLIMATE); c.selectBlind(1) }
    @Test fun lights() = both("06_lights") { lightsOn(); c.selectPage(Page.LIGHTS) }
    @Test fun lightPopupColour() = both("07_light_popup_colour") { lightsOn(); c.selectPage(Page.LIGHTS); c.openLight(0) }
    @Test fun lightPopupDimmer() = both("08_light_popup_dimmer") { lightsOn(); c.selectPage(Page.LIGHTS); c.openLight(4) }
    @Test fun tv() = both("09_tv") { c.selectPage(Page.TV) }
    @Test fun tvPlexOpen() = both("10_tv_plex_library") { c.openPlex(PlexLevel.Library(cloud.baes.ultrabar.plex.PlexUrl.DEFAULT_SECTIONS[0])) }
    @Test fun apps() = both("11_hub_apps") { c.selectPage(Page.APPS) }
    @Test fun doorbell() = both("12_alert_doorbell") { ha.setAt(E.DOORBELL, "2026-12-10T12:13:00+00:00", fixedNow - 5_000, "event_type" to "ring"); c.evaluateAlerts() }
    @Test fun washer() = both("13_alert_washer") { ha.setAt(E.WASHER_DONE, "on", fixedNow - 45_000); c.evaluateAlerts() }
    @Test fun leak() = both("14_alert_leak") { ha.setAt(E.LEAK, "on", fixedNow - 30_000); c.evaluateAlerts() }
    @Test fun upNext() = both("16_up_next") {
        ha.set(E.PLAYER, "playing", "media_title" to "Slow Tide 8", "media_artist" to "Demo Artist", "queue_position" to 8, "volume_level" to 0.32)
        c.toggleQueue()
    }
    @Test fun volumeClub() = both("17_volume_club") { c.onModuleEvent(ModuleEvent.Rotate(+1)) }
    @Test fun climateBalcony() = both("18_climate_off_balcony") {
        ha.set(E.CLIMATE, "off", "temperature" to 22.0, "current_temperature" to 19.5, "fan_mode" to "low")
        ha.set(E.BALCONY_DOOR, "on"); c.selectPage(Page.CLIMATE)
    }
    private fun houseItems(json: String) {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(json)
        ha.set(E.HOUSE_STATUS, "warn", "items" to o)
    }
    @Test fun houseLine() = both("19_house_line") { houseItems("""[{"level":"warn","text":"ha backup: location missing"},{"level":"info","text":"pi400: 9 updates"}]"""); c.selectPage(Page.LIGHTS) }
    @Test fun houseFault() = both("20_house_fault") { houseItems("""[{"level":"bad","text":"music assistant down"}]"""); c.selectPage(Page.TV) }
    @Test fun feedback() = both("21_feedback") { c.selectPage(Page.TV); c.toast("Turning Club TV off") }
    @Test fun feedbackFailed() = both("22_feedback_failed") { c.selectPage(Page.TV); c.toast("Didn't work: Turn off Club TV (HA offline)") }
    @Test fun screensaver() = both("15_screensaver") { c.startScreensaver() }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class V2DayScreenshotTest : V2Shots(night = false)

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class V2NightScreenshotTest : V2Shots(night = true)
