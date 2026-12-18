package cloud.baes.ultrabar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.baes.ultrabar.core.AppTile
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.input.ModuleEvent
import cloud.baes.ultrabar.ha.DemoHa
import cloud.baes.ultrabar.voice.VoicePhase
import cloud.baes.ultrabar.voice.VoiceState
import cloud.baes.ultrabar.core.PinLock
import cloud.baes.ultrabar.core.PinVault
import java.time.Instant
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Renders every page at the CoreBar's 1424 x 280 px, as the AVD does (160 dpi, so 1424 x 280 dp),
 * against the offline demo house. Nothing talks to HA. Output: screenshots/ in the app folder.
 */
abstract class ScreenshotTestBase(protected val ha: DemoHa = DemoHa()) {
    @get:Rule val compose = createComposeRule()

    /** A fixed 23:14 on Thursday 10 Dec 2026, local time, for the clock screens. */
    protected val fixedNow = LocalDate.of(2026, 12, 10).atTime(LocalTime.of(23, 14)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    protected val settings = MutableStateFlow(Settings(demo = true, apps = Settings.DEFAULT_APPS.mapIndexed { i, t -> if (i == 1) t.copy(pkg = "") else t }))
    protected val c = Controller(scope, ha, settings, clock = { fixedNow })
    protected val voice = MutableStateFlow(VoiceState())

    private val fakeApps = object : AppsGateway {
        override fun installed(t: AppTile) = t.pkg in setOf("com.ultrabar.sonos", "com.huebar.app", "com.ultrabar.homeassistant", "home")
        override fun icon(t: AppTile): ImageBitmap? = null
        override fun launch(t: AppTile) = false
    }

    @After fun tearDown() = scope.cancel()

    fun shootSettingsB9(name: String) = shoot(name, extras = SettingsExtras(
        mqttLines = listOf("Status: connected to mqtt.local:1883", "Bar log: reading (radar, taps, cube presses)"),
        cube = cloud.baes.ultrabar.cube.CubeStatus(card = "idle", shown = "idle", uploads = 3, line = "uploaded 21 KB, acknowledged by the cube", paired = false,
            recent = listOf("cube tap on idle card (key frames)")),
        onPairCube = {},
    )) {
        settings.value = settings.value.copy(demo = false, mqttHost = "mqtt.local", mqttUser = "ultrabar", mqttPassword = "x")
        c.openSettings(true)
    }

    /** Room for background loads (thumbnails) to land; a no-op for screens without any. */
    protected open fun settle() {}

    protected fun shoot(name: String, dir: String = "screenshots", extras: SettingsExtras = SettingsExtras(), setup: () -> Unit = {}) {
        compose.setContent {
            val s by settings.collectAsState()
            Box(Modifier.fillMaxSize()) {
                BarScreen(c, ha, s, fakeApps, listOf("Plugin: no LineOS (emulator)", "Keyboard: on", "Mic: untested", "MQTT: off"),
                    onSaveSettings = {}, fixedNowMs = fixedNow, voice = voice, settingsExtras = extras)
            }
        }
        compose.runOnIdle { setup() }
        compose.waitForIdle()
        settle()
        compose.onRoot().captureRoboImage("$dir/$name.png")
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class ScreenshotTest : ScreenshotTestBase() {
    // v1.2.0: colours follow binary_sensor.baeo_night; the demo house is Day (V2ScreenshotTest has both).
    @Test fun media() = shoot("01_media")
    @Test fun climate() = shoot("02_climate") { c.selectPage(Page.CLIMATE) }
    @Test fun blinds() = shoot("03_blinds") { c.selectPage(Page.BLINDS) }
    @Test fun lights() = shoot("04_lights") { c.selectPage(Page.LIGHTS) }
    @Test fun tv() = shoot("05_tv") { c.selectPage(Page.TV) }
    @Test fun lightPopupColour() = shoot("29_light_popup_hue_play") { c.selectPage(Page.LIGHTS); c.openLight(0) }
    @Test fun lightPopupDimmerOnly() = shoot("30_light_popup_art") { c.selectPage(Page.LIGHTS); c.openLight(1) }
    @Test fun apps() = shoot("06_apps") { c.selectPage(Page.APPS) }
    /** A mix tapped: its tile framed with "playing", its cover blurred behind now playing. */
    @Test fun mixPlaying() = shoot("07_media_mix_playing") { c.playMix(4) }
    /** No art at all: plain surface behind now playing, the gradient tile. */
    @Test fun noArt() = shoot("08_media_no_art") {
        ha.set(E.PLAYER, "playing", "entity_picture" to null, "media_title" to "Radio", "media_artist" to "Triple J")
    }
    @Test fun playlists() = shoot("09_playlists_picker") { c.openPlaylists() }
    @Test fun alarm() = shoot("10_work_alarm_popup") { ha.set(E.ALARM_RINGING, "on") }
    @Test fun alert() = shoot("11_alert_washer") { ha.set(E.WASHER_DONE, "on"); c.evaluateAlerts() }
    @Test fun screensaver() = shoot("12_screensaver") { ha.set(E.NIGHT, "on"); c.startScreensaver() }
    @Test fun settingsScreen() = shoot("13_settings") { c.openSettings(true) }
    /** B9: the MQTT login (password never shown) and the VivoCube section with its Pair button. */
    @Test fun settingsMqttCube() = shootSettingsB9("31_settings_mqtt_cube")
    @Test fun doorbell() = shoot("14_alert_doorbell") {
        ha.set(E.DOORBELL, Instant.ofEpochMilli(fixedNow - 20_000).toString(), "event_type" to "ring"); c.evaluateAlerts()
    }
    @Test fun leak() = shoot("15_alert_leak") { ha.setAt(E.LEAK, "on", fixedNow - 30_000); c.evaluateAlerts() }
    @Test fun doorUnlocked() = shoot("16_alert_door_unlocked") { ha.setAt(E.LOCK, "unlocked", fixedNow - 7 * 60_000); c.evaluateAlerts() }
    @Test fun voiceListening() = shoot("17_voice_listening") { voice.value = VoiceState(VoicePhase.LISTENING, level = 0.45f) }
    @Test fun voiceReply() = shoot("18_voice_reply") {
        voice.value = VoiceState(VoicePhase.DONE, transcript = "Turn the neon on", reply = "Turned on the neon")
    }
    @Test fun voiceNoMic() = shoot("19_voice_no_mic") { voice.value = VoiceState(VoicePhase.ERROR, error = "No microphone on the bar (no microphone (AudioRecord buffer -2))") }
    @Test fun pinPad() = shoot("20_settings_pin") {
        c.pinLock = PinLock(object : PinVault { override var pinHash: String? = "x"; override var pinSalt: String? = "y" })
        c.requestSettings(); c.pinDigit('1'); c.pinDigit('2')
    }
    @Test fun screensaverStatus() = shoot("21_screensaver_door_washer") { ha.set(E.LOCK, "unlocked"); ha.set(E.WASHER_DONE, "on"); c.startScreensaver() }
    // B5 volume dials (the room popup a knob turn brings up).
    @Test fun vGroup() = shoot("22_volume_group") { c.onModuleEvent(ModuleEvent.Rotate(+1)) }
    @Test fun vRoom() = shoot("23_volume_room") { volumeRoomSelected() }
    @Test fun vAlone() = shoot("24_volume_unjoined") { clubAlone(); c.onModuleEvent(ModuleEvent.Rotate(+1)) }
    @Test fun vTv() = shoot("25_tv_volume") { c.selectPage(Page.TV); c.onModuleEvent(ModuleEvent.Rotate(-1)) }
    /** Lamps on (yellow), fan on High, TV on: the lit and selected looks with icons. */
    @Test fun lightsOn() = shoot("26_lights_on") { c.selectPage(Page.LIGHTS); c.toggleLamp(1); c.toggleLamp(4); c.scene(2) }
    @Test fun climateHeat() = shoot("27_climate_heat_fan_high") { c.selectPage(Page.CLIMATE); c.setHvac("heat"); c.setFan("high") }
    @Test fun screenOff() = shoot("28_screen_off") { c.screenOff() }

    /** Knob turned, Living Room tapped (knob now moves it alone), then two detents up. */
    private fun volumeRoomSelected() {
        c.onModuleEvent(ModuleEvent.Rotate(+1)); c.volumeRoomTap(0)
        c.onModuleEvent(ModuleEvent.Rotate(+1)); c.onModuleEvent(ModuleEvent.Rotate(+1))
    }

    /** Club playing on its own: every room dial dimmed with "tap to join". */
    private fun clubAlone() = ha.set(E.PLAYER, "playing", "group_members" to listOf(E.PLAYER))
}


/** Settings at 1424 x 720 so every section shows unscrolled (a preview only: the bar is 280 tall). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h720dp-land-mdpi")
class SettingsTallTest : ScreenshotTestBase() {
    @Test fun settingsMqttCubeTall() = shootSettingsB9("32_settings_mqtt_cube_unscrolled")
}
