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
 * B14 visual suite: smoked frosted Light Popup, tabbed horizontal Settings, AAA left-2/3 Alerts
 * leaving Now Playing pinned, Work Alarm hold-to-stop, Apps BÆO halo dot, Smoked Volume dials,
 * and the new TV-tab Plex Browser (On Deck, Movies, Show episodes, Search).
 * Output: screenshots/b14_*.png.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class B14ScreenshotTest : BrowserShotBase() {
    /** Generates clean, original theatrical poster/still art per demo Plex key (no DJ album covers or copyrighted images). */
    private val plexFetch: suspend (String) -> ByteArray? = { url ->
        renderDemoPoster(url)
    }

    private fun renderDemoPoster(key: String): ByteArray {
        val wide = "/ep" in key || "/sev" in key
        val w = if (wide) 320 else 200
        val h = if (wide) 180 else 300
        val palettes = listOf(
            intArrayOf(0xFF1A2D38.toInt(), 0xFF3E6E7C.toInt(), 0xFF8CBDB5.toInt()),
            intArrayOf(0xFF281928.toInt(), 0xFF6B2D45.toInt(), 0xFFEAC3BD.toInt()),
            intArrayOf(0xFF172724.toInt(), 0xFF2D5B52.toInt(), 0xFFA3BBAE.toInt()),
            intArrayOf(0xFF1C2332.toInt(), 0xFF3B4F78.toInt(), 0xFF8FB3C2.toInt()),
            intArrayOf(0xFF2B2336.toInt(), 0xFF5B3F6E.toInt(), 0xFFD6B4DE.toInt()),
            intArrayOf(0xFF19292B.toInt(), 0xFF355C5F.toInt(), 0xFFD3D69A.toInt()),
        )
        val hash = Math.floorMod(key.hashCode(), palettes.size)
        val pal = palettes[hash]
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), pal[0], pal[1], android.graphics.Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        // Subtle theatrical celestial / horizon graphic motif.
        val cx = w * (0.35f + (Math.floorMod(key.hashCode() / 7, 4) * 0.1f))
        val cy = h * (if (wide) 0.42f else 0.36f)
        val r = minOf(w, h) * 0.44f
        val glow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.RadialGradient(cx, cy, r, pal[2], android.graphics.Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP)
            alpha = 185
        }
        c.drawCircle(cx, cy, r, glow)
        val ring = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = pal[2]; alpha = 90; style = android.graphics.Paint.Style.STROKE; strokeWidth = 3f
        }
        c.drawCircle(cx, cy, r * 0.62f, ring)
        val horizon = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = pal[0]; alpha = 140
        }
        c.drawRect(0f, h * 0.64f, w.toFloat(), h.toFloat(), horizon)
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    private val px: PlexBrowser = PlexBrowser(
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        ha, settings, sourceFor = { DemoPlexSource }, clock = { fixedNow },
    ).also {
        it.thumbs = Thumbs(null, plexFetch, null, Dispatchers.IO)
        it.voiceSearch = { true }
        c.plex = it
    }

    private fun settingsExtras(tab: Int) = SettingsExtras(
        mqttLines = listOf("Status: connected to mqtt.local:1883", "Bar log: reading (radar, taps, cube presses)"),
        cube = cloud.baes.ultrabar.cube.CubeStatus(
            card = "idle", shown = "idle", uploads = 3,
            line = "uploaded 21 KB, acknowledged by the cube", paired = true,
            recent = listOf("cube tap on idle card (key frames)"),
        ),
        onPairCube = {},
        initialTab = tab,
    )

    @Test fun lightPopupSmoked() = shoot("b14_01_light_popup") {
        c.selectPage(Page.LIGHTS)
        ha.set(E.LAMPS[0].light, "on", "brightness" to 153, "color_mode" to "hs", "hs_color" to listOf(300.0, 100.0), "color_temp_kelvin" to 3400,
            "supported_color_modes" to listOf("color_temp", "xy"))
        c.openLight(0)
        c.setLightKelvin(3400)
        c.setLightHue(300)
    }

    @Test fun settingsBarDisplay() = shoot("b14_02_settings_bar", extras = settingsExtras(1)) { c.openSettings(true) }
    @Test fun settingsPlex() = shoot("b14_03_settings_plex", extras = settingsExtras(3)) { c.openSettings(true) }
    @Test fun settingsCube() = shoot("b14_04_settings_cube", extras = settingsExtras(5)) { c.openSettings(true) }

    @Test fun alertLeakAaa() = shoot("b14_05_alert_leak") {
        ha.setAt(E.LEAK, "on", fixedNow - 30_000); c.evaluateAlerts()
    }

    @Test fun alertWasherAaa() = shoot("b14_06_alert_washer") {
        ha.setAt(E.WASHER_DONE, "on", fixedNow - 45_000); c.evaluateAlerts()
    }

    @Test fun alertDoorSecondary() = shoot("b14_07_alert_door") {
        ha.setAt(E.LOCK, "unlocked", fixedNow - 12 * 60_000); c.evaluateAlerts()
    }

    @Test fun alarmHoldStop() = shoot("b14_08_alarm_hold") {
        ha.set(E.ALARM_RINGING, "on")
    }

    @Test fun appsHaloDot() = shoot("b14_09_apps_halo") {
        c.selectPage(Page.APPS)
    }

    @Test fun volumeSmoked() = shoot("b14_10_volume_smoked") {
        c.onModuleEvent(ModuleEvent.Rotate(+1)); c.volumeRoomTap(0)
    }

    @Test fun tvWithPlexEntry() = shoot("b14_11_tv_entry") {
        c.selectPage(Page.TV)
    }

    @Test fun plexOnDeck() = shoot("b14_12_plex_on_deck") {
        c.openPlex()
    }

    @Test fun plexMovies() = shoot("b14_13_plex_movies") {
        c.openPlex(PlexLevel.Library(cloud.baes.ultrabar.plex.PlexUrl.DEFAULT_SECTIONS[0]))
    }

    @Test fun plexShow() = shoot("b14_14_plex_show") {
        c.openPlex(PlexLevel.Show("s1", "3 Body Problem"))
    }

    @Test fun plexSearch() = shoot("b14_15_plex_search") {
        c.openPlex(PlexLevel.Search("dune"))
        px.runSearch("dune")
    }
}
