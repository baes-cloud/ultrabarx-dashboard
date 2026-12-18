package cloud.baes.ultrabar.core

import android.content.Context
import android.util.Log
import cloud.baes.ultrabar.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File

/** A tile on the Apps page. [pkg] "home" means the LineOS home screen (HOME intent). */
data class AppTile(val label: String, val pkg: String)

/**
 * What the knob turns on the TV page. The Sonos Beam in the Club plays the TV's sound, so the
 * default is the Club Sonos group through script.rotary_volume (grouped rooms keep their
 * balance). The Serif's own volume is the option; its universal entity may not do volume steps.
 */
enum class TvVolumeTarget(val label: String, val short: String) { SONOS_CLUB("Sonos Club", "Sonos"), SERIF_TV("Serif TV", "TV") }

data class Settings(
    val haUrl: String = "",
    /** Long-lived token of the non-admin `ultrabar` HA user. Only ever stored on the device. */
    val token: String = "",
    /** Offline demo house instead of HA: nothing real moves. Default in debug builds. */
    val demo: Boolean = BuildConfig.DEV_DEFAULTS,
    /** Keyboard keys act as DotKey / KnobKey (emulator, USB keyboard). */
    val keyboardModules: Boolean = BuildConfig.DEV_DEFAULTS,
    /** Take knob/key events while another app (Sonos, MA Mate...) is in front. */
    val keysInBackground: Boolean = true,
    /** Bring the app to the front when LineOS starts the plugin service after boot. */
    val launchOnBoot: Boolean = true,
    /**
     * Idle time before the screensaver, day and night (B8, Bae: minutes, not seconds; 0 = never).
     * binary_sensor.baeo_night only sets how dim it goes. The screensaver is also what sends the bar back to Media.
     */
    val screensaverSec: Int = 180,
    /**
     * v1.2.0: colours follow binary_sensor.baeo_night (Sea glass Day by day, Night after dark) like
     * the TV and Hub screens. On = Night all day (the 2026-12-11 "dark only" look).
     */
    val nightOnly: Boolean = false,
    val apps: List<AppTile> = DEFAULT_APPS,
    val tvVolumeTarget: TvVolumeTarget = TvVolumeTarget.SONOS_CLUB,
    /** Chime/alarm tone on the bar when an alert first shows. Off by default (HA already announces). */
    val alertSounds: Boolean = false,
    /** Push-to-talk Assist on the DotKey small top key's hold (and the on-screen mic). Off = that hold is TV on. */
    val voicePtt: Boolean = true,
    /** Listen for the pipeline's wake word all the time. Off by default; mic on the bar is unproven. */
    val wakeWord: Boolean = false,
    /** Assist pipeline, by name or id. Local only: never the cloud "Piks" or Sanytron's assistant. */
    val assistPipeline: String = DEFAULT_PIPELINE,
    /** Play Assist's spoken reply on the bar's own speaker (the text shows either way). */
    val voiceReplyOnBar: Boolean = true,
    /** MQTT broker for the bar's status topics (configured at runtime, never baked into the APK). */
    val mqttHost: String = "",
    val mqttPort: Int = 1883,
    val mqttUser: String = "",
    /** Broker login, entered on the device like the HA token. Never shown again. */
    val mqttPassword: String = "",
    val mqttEnabled: Boolean = true,
    /** B9: the VivoCube as an info cube (next alarm, calendar, door / alarm / washer cards). */
    val cubeEnabled: Boolean = true,
    /** The cube's 16-char hex serial from the bar's gateway config (entered in Settings or import.json). */
    val cubeSerial: String = DEFAULT_CUBE_SERIAL,
    /** With :7431 pairing: all six cards in one package, switched by property 9 (no upload per change). */
    val cubeLayers: Boolean = true,
    /** Hold the Door card to let in (still only within 60 s of a ring, and HA checks again). */
    val cubeLetIn: Boolean = true,
    /** B14: Plex Media Server on the LAN (or https) for the TV tab browser. */
    val plexUrl: String = DEFAULT_PLEX_URL,
    /** Optional X-Plex-Token (blank works on an open LAN). Never shown again; cleared on host change. */
    val plexToken: String = "",
    /** Android TV ADB bridge entity for cold-TV wake + Plex deep link. */
    val plexAdbEntity: String = DEFAULT_PLEX_ADB,
    /** Android TV Remote entity to wake the TV from standby before ADB responds. */
    val plexTvEntity: String = DEFAULT_PLEX_TV,
    /** HA Plex client entity fallback when no ADB entity is configured. */
    val plexPlayEntity: String = DEFAULT_PLEX_PLAY,
) {
    val haConfigured: Boolean get() = haUrl.isNotBlank() && token.isNotBlank()
    /** Never in demo mode, so an emulator never publishes a fake page to the real HA. */
    val mqttActive: Boolean get() = mqttEnabled && !demo && mqttHost.isNotBlank() && mqttUser.isNotBlank() && mqttPassword.isNotBlank()
    val plexConfigured: Boolean get() = plexUrl.isNotBlank()

    companion object {
        const val DEFAULT_PIPELINE = "Piks (local)"
        const val DEFAULT_CUBE_SERIAL = ""
        const val DEFAULT_PLEX_URL = ""
        const val DEFAULT_PLEX_ADB = ""
        const val DEFAULT_PLEX_TV = ""
        const val DEFAULT_PLEX_PLAY = ""
        /** Optional fallback pipeline id if HA will not list pipelines; leave empty to require discovery. */
        const val PIKS_LOCAL_ID = ""

        // Package names as installed from the bar's own store (adb pm list packages, 2026-12-11).
        // Spotify is its Play Store id (not installed on the bar yet). A blank package shows the tile greyed out.
        val DEFAULT_APPS = listOf(
            AppTile("Sonos", "com.ultrabar.sonos"),
            AppTile("MA Mate", "com.mamate.app"),
            AppTile("HueGlow", "com.huebar.app"),
            AppTile("HA", "com.ultrabar.homeassistant"),
            AppTile("Spotify", "com.spotify.music"),
            AppTile("LineOS", "home"),
        )
        /** Defaults before B8: a saved package equal to one of these (or blank) takes the new default, old labels the new ones. */
        val OLD_APP_PKGS = setOf("", "com.sonos.acr2")
        val OLD_APP_LABELS = mapOf("HA app" to "HA", "LineOS home" to "LineOS")
    }
}

/**
 * Settings in the app's private SharedPreferences (allowBackup is off). The token is never
 * logged, never in the APK, and never written anywhere else.
 */
class SettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("ultrabar", Context.MODE_PRIVATE)

    /** The Settings PIN's salted hash, next to the other settings. */
    val pinVault: PinVault = object : PinVault {
        override var pinHash: String?
            get() = prefs.getString("pin_hash", null)
            set(v) { prefs.edit().putString("pin_hash", v).apply() }
        override var pinSalt: String?
            get() = prefs.getString("pin_salt", null)
            set(v) { prefs.edit().putString("pin_salt", v).apply() }
    }
    /** The bar hub's (:7431) pairing token and certificate pin. Never logged, never shown. */
    val hubCreds: cloud.baes.ultrabar.cube.HubCreds = object : cloud.baes.ultrabar.cube.HubCreds {
        override var token: String?
            get() = prefs.getString("hub_token", null)
            set(v) { prefs.edit().putString("hub_token", v).apply() }
        override var pin: String?
            get() = prefs.getString("hub_pin", null)
            set(v) { prefs.edit().putString("hub_pin", v).apply() }
        override val clientId: String
            get() = prefs.getString("hub_client_id", null) ?: java.util.UUID.randomUUID().toString().also {
                prefs.edit().putString("hub_client_id", it).apply()
            }
    }

    /** Upload count per launcher run, so an app restart doesn't forget the leak. */
    val leakStore: cloud.baes.ultrabar.cube.LeakGuard.Store = object : cloud.baes.ultrabar.cube.LeakGuard.Store {
        override var pid: Int
            get() = prefs.getInt("leak_pid", 0)
            set(v) { prefs.edit().putInt("leak_pid", v).apply() }
        override var bootMin: Long
            get() = prefs.getLong("leak_boot_min", 0L)
            set(v) { prefs.edit().putLong("leak_boot_min", v).apply() }
        override var count: Int
            get() = prefs.getInt("leak_count", 0)
            set(v) { prefs.edit().putInt("leak_count", v).apply() }
    }

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun read(): Settings {
        val d = Settings()
        val apps = d.apps.mapIndexed { i, t ->
            val label = (prefs.getString("app${i}_label", t.label) ?: t.label).let { Settings.OLD_APP_LABELS[it] ?: it }
            val pkg = (prefs.getString("app${i}_pkg", t.pkg) ?: t.pkg).let { if (it.trim() in Settings.OLD_APP_PKGS) t.pkg else it }
            AppTile(label, pkg)
        }
        return Settings(
            haUrl = prefs.getString("ha_url", "") ?: "",
            token = prefs.getString("ha_token", "") ?: "",
            demo = prefs.getBoolean("demo", d.demo),
            keyboardModules = prefs.getBoolean("keyboard_modules", d.keyboardModules),
            keysInBackground = prefs.getBoolean("keys_in_background", d.keysInBackground),
            launchOnBoot = prefs.getBoolean("launch_on_boot", d.launchOnBoot),
            // New key in B8: the old night-only 60 s value is not carried over, so the bar starts at 3 min.
            screensaverSec = prefs.getInt("screensaver_sec", d.screensaverSec),
            nightOnly = prefs.getBoolean("night_only", d.nightOnly),
            apps = apps,
            tvVolumeTarget = runCatching { TvVolumeTarget.valueOf(prefs.getString("tv_volume_target", null) ?: "") }.getOrDefault(d.tvVolumeTarget),
            alertSounds = prefs.getBoolean("alert_sounds", d.alertSounds),
            voicePtt = prefs.getBoolean("voice_ptt", d.voicePtt),
            wakeWord = prefs.getBoolean("wake_word", d.wakeWord),
            assistPipeline = prefs.getString("assist_pipeline", d.assistPipeline)?.ifBlank { d.assistPipeline } ?: d.assistPipeline,
            voiceReplyOnBar = prefs.getBoolean("voice_reply_on_bar", d.voiceReplyOnBar),
            mqttHost = prefs.getString("mqtt_host", d.mqttHost) ?: d.mqttHost,
            mqttPort = prefs.getInt("mqtt_port", d.mqttPort),
            mqttUser = prefs.getString("mqtt_user", "") ?: "",
            mqttPassword = prefs.getString("mqtt_password", "") ?: "",
            mqttEnabled = prefs.getBoolean("mqtt_enabled", d.mqttEnabled),
            cubeEnabled = prefs.getBoolean("cube_enabled", d.cubeEnabled),
            cubeSerial = (prefs.getString("cube_serial", d.cubeSerial) ?: d.cubeSerial).ifBlank { d.cubeSerial },
            cubeLayers = prefs.getBoolean("cube_layers", d.cubeLayers),
            cubeLetIn = prefs.getBoolean("cube_let_in", d.cubeLetIn),
            plexUrl = prefs.getString("plex_url", d.plexUrl) ?: d.plexUrl,
            plexToken = prefs.getString("plex_token", "") ?: "",
            plexAdbEntity = prefs.getString("plex_adb_entity", d.plexAdbEntity) ?: d.plexAdbEntity,
            plexTvEntity = prefs.getString("plex_tv_entity", d.plexTvEntity) ?: d.plexTvEntity,
            plexPlayEntity = prefs.getString("plex_play_entity", d.plexPlayEntity) ?: d.plexPlayEntity,
        )
    }

    fun save(s: Settings) {
        prefs.edit().apply {
            putString("ha_url", s.haUrl.trim())
            putString("ha_token", s.token.trim())
            putBoolean("demo", s.demo)
            putBoolean("keyboard_modules", s.keyboardModules)
            putBoolean("keys_in_background", s.keysInBackground)
            putBoolean("launch_on_boot", s.launchOnBoot)
            putInt("screensaver_sec", s.screensaverSec)
            putBoolean("night_only", s.nightOnly)
            s.apps.forEachIndexed { i, t -> putString("app${i}_label", t.label); putString("app${i}_pkg", t.pkg.trim()) }
            putString("tv_volume_target", s.tvVolumeTarget.name)
            putBoolean("alert_sounds", s.alertSounds)
            putBoolean("voice_ptt", s.voicePtt)
            putBoolean("wake_word", s.wakeWord)
            putString("assist_pipeline", s.assistPipeline.trim())
            putBoolean("voice_reply_on_bar", s.voiceReplyOnBar)
            putString("mqtt_host", s.mqttHost.trim())
            putInt("mqtt_port", s.mqttPort)
            putString("mqtt_user", s.mqttUser.trim())
            putString("mqtt_password", s.mqttPassword)
            putBoolean("mqtt_enabled", s.mqttEnabled)
            putBoolean("cube_enabled", s.cubeEnabled)
            putString("cube_serial", s.cubeSerial.trim().uppercase(java.util.Locale.ROOT))
            putBoolean("cube_layers", s.cubeLayers)
            putBoolean("cube_let_in", s.cubeLetIn)
            putString("plex_url", s.plexUrl.trim())
            putString("plex_token", s.plexToken.trim())
            putString("plex_adb_entity", s.plexAdbEntity.trim())
            putString("plex_tv_entity", s.plexTvEntity.trim())
            putString("plex_play_entity", s.plexPlayEntity.trim())
        }.apply()
        _settings.value = read()
    }

    /**
     * Provisioning over adb without typing a token on the bar:
     *   adb push import.json /sdcard/Android/data/cloud.baes.ultrabar/files/import.json
     * with {"ha_url": "...", "ha_token": "...", "apps": {"MA Mate": "pkg", ...},
     *       "mqtt_host": "mqtt.local", "mqtt_user": "...", "mqtt_password": "..."} (all optional,
     * but a URL is only taken together with a token, and an MQTT host only with its user and
     * password, so nothing can point a saved secret at another server). The file is deleted as
     * soon as it is read.
     */
    fun importIfPresent() {
        val dir = context.getExternalFilesDir(null) ?: return
        val f = File(dir, "import.json")
        if (!f.exists()) return
        try {
            val o = Json.parseToJsonElement(f.readText()).jsonObject
            fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull?.trim()
            var s = _settings.value
            val url = str("ha_url")
            val tok = str("ha_token")
            if (!url.isNullOrBlank() && !tok.isNullOrBlank()) {
                val why = UrlPolicy.problem(url)
                if (why == null) s = s.copy(haUrl = url, token = tok, demo = false) else Log.w("UltraBar", "import.json URL refused: $why")
            }
            (o["apps"] as? JsonObject)?.let { apps ->
                s = s.copy(apps = s.apps.map { t -> (apps[t.label] as? JsonPrimitive)?.contentOrNull?.let { t.copy(pkg = it) } ?: t })
            }
            val mHost = str("mqtt_host")
            val mUser = str("mqtt_user")
            val mPass = (o["mqtt_password"] as? JsonPrimitive)?.contentOrNull
            if (!mUser.isNullOrBlank() && !mPass.isNullOrEmpty()) {
                s = s.copy(mqttUser = mUser, mqttPassword = mPass, mqttHost = mHost?.ifBlank { null } ?: s.mqttHost)
                str("mqtt_port")?.toIntOrNull()?.let { s = s.copy(mqttPort = it) }
            }
            if ((o["reset_pin"] as? JsonPrimitive)?.contentOrNull == "true") {
                prefs.edit().remove("pin_hash").remove("pin_salt").apply()
                Log.i("UltraBar", "import.json: Settings PIN cleared")
            }
            str("cube_serial")?.takeIf { Regex("[0-9A-Fa-f]{16}").matches(it) }?.let { s = s.copy(cubeSerial = it.uppercase(java.util.Locale.ROOT)) }
            o["keyboard_modules"]?.let { s = s.copy(keyboardModules = (it as? JsonPrimitive)?.contentOrNull == "true") }
            val pUrl = str("plex_url")
            val pTok = str("plex_token")
            if (!pUrl.isNullOrBlank()) {
                val why = UrlPolicy.problem(pUrl)
                if (why == null) {
                    val same = UrlPolicy.host(s.plexUrl) == UrlPolicy.host(pUrl)
                    s = s.copy(plexUrl = pUrl, plexToken = when {
                        !pTok.isNullOrBlank() -> pTok
                        same -> s.plexToken
                        else -> ""
                    })
                } else Log.w("UltraBar", "import.json Plex URL refused: $why")
            }
            str("plex_adb_entity")?.let { s = s.copy(plexAdbEntity = it) }
            str("plex_tv_entity")?.let { s = s.copy(plexTvEntity = it) }
            str("plex_play_entity")?.let { s = s.copy(plexPlayEntity = it) }
            save(s)
            Log.i("UltraBar", "import.json applied (url+token: ${!url.isNullOrBlank() && !tok.isNullOrBlank()}, mqtt login: ${!mUser.isNullOrBlank() && !mPass.isNullOrEmpty()})")
        } catch (e: Exception) {
            Log.w("UltraBar", "import.json unreadable: ${e.javaClass.simpleName}")
        } finally {
            f.delete()
        }
    }
}
