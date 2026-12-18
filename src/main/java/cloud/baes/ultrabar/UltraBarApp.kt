package cloud.baes.ultrabar

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.PinLock
import cloud.baes.ultrabar.core.SettingsStore
import cloud.baes.ultrabar.input.ModuleEvent
import cloud.baes.ultrabar.mqtt.BarStatusReporter
import cloud.baes.ultrabar.cube.BarCubeTransport
import cloud.baes.ultrabar.cube.CubeAudit
import cloud.baes.ultrabar.cube.CubeRenderer
import cloud.baes.ultrabar.cube.InfoCube
import cloud.baes.ultrabar.cube.LeakGuard
import cloud.baes.ultrabar.input.LogcatReader
import android.os.SystemClock
import android.util.Log
import cloud.baes.ultrabar.voice.AndroidMic
import cloud.baes.ultrabar.voice.AndroidReplyPlayer
import cloud.baes.ultrabar.voice.ToneAlertSounds
import cloud.baes.ultrabar.voice.VoiceSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import cloud.baes.ultrabar.ha.HaHub
import cloud.baes.ultrabar.input.FakeModuleEvents
import cloud.baes.ultrabar.input.ModuleEventBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Process-wide objects. The plugin service and the activity share one controller. */
class AppGraph(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = SettingsStore(context)
    val bus = ModuleEventBus()
    val keyboard = FakeModuleEvents(bus).also { bus.register(it) }
    val ha = HaHub(scope, context.filesDir)
    val controller = Controller(scope, ha, settings.settings)
    /** The media browser (B10): Bæo Sets on the NAS, MA through HA, art chain, thumbnail cache. */
    val browser = cloud.baes.ultrabar.browser.MediaBrowser(
        scope, ha,
        cloud.baes.ultrabar.browser.SetsApi(cacheFile = java.io.File(context.filesDir, "sets-library.json"),
            writesAllowed = { ha.connection.value != cloud.baes.ultrabar.ha.ConnState.DEMO }),
        prefs = cloud.baes.ultrabar.browser.SharedBrowserPrefs(context.getSharedPreferences("browser", Context.MODE_PRIVATE)),
        artLog = cloud.baes.ultrabar.browser.ArtLog(java.io.File(context.filesDir, "art-fallback.log")),
    ).also { b ->
        b.thumbs = cloud.baes.ultrabar.browser.Thumbs(java.io.File(context.cacheDir, "thumbs"), cloud.baes.ultrabar.browser.Thumbs::plainFetch, context.resources)
        controller.browser = b
    }
    /** B14: Plex browser on the TV tab (direct LAN/HTTPS server + Astrion cold-TV wake). */
    val plex = cloud.baes.ultrabar.plex.PlexBrowser(scope, ha, settings.settings).also { px ->
        px.thumbs = browser.thumbs
        controller.plex = px
    }
    val voice = VoiceSession(scope, ha, AndroidMic(context), { settings.settings.value }, AndroidReplyPlayer(context), Dispatchers.IO).also { v ->
        val level = v.state.map { it.level }.stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, 0f)
        browser.voiceSearch = { onText -> v.sttStart(onText) }
        browser.voiceStop = { v.pttStop() }
        browser.micLevel = level
        plex.voiceSearch = { onText -> v.sttStart(onText) }
        plex.voiceStop = { v.pttStop() }
        plex.micLevel = level
    }
    /** Radar triggers, SenseCube taps and VivoCube presses only show up in the bar's log (B9). */
    val barLog = LogcatReader(context, scope)
    val cubeTransport = BarCubeTransport(settings.hubCreds, canDump = {
        context.checkSelfPermission("android.permission.DUMP") == android.content.pm.PackageManager.PERMISSION_GRANTED
    })
    val cube = InfoCube(
        scope, ha, settings.settings, cubeTransport, LeakGuard(settings.leakStore),
        render = CubeRenderer(context)::face,
        bootMin = { (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000 },
        log = { Log.i("UltraBarCube", it) },
        audit = { line -> CubeAudit.write(context, line) },
    )
    val mqtt = BarStatusReporter(
        scope, settings.settings,
        pages = controller.state.map { it.page },
        interactions = controller.interactions,
        sense = bus.events.filterIsInstance<ModuleEvent.Sense>(),
        log = barLog.events,
        extra = cube.mqtt,
        swVersion = BuildConfig.VERSION_NAME,
    )
    /** True while MainActivity is resumed. */
    val visible = MutableStateFlow(false)
    /** Plugin SDK status, for the settings screen. */
    val pluginStatus = MutableStateFlow("not started")
    /** Re-sends LineOS module subscriptions (e.g. after KnobKey hot-replug or resume). */
    @Volatile var resubscribePlugin: (() -> Unit)? = null

    val wifiKeeper = WifiKeeper()

    fun start() {
        // Wi-Fi adb back on after a reboot (needs the WRITE_SECURE_SETTINGS grant), then every 10 min.
        AdbKeeper.ensure(context)
        scope.launch { delay(60_000); while (true) { AdbKeeper.ensure(context); delay(10 * 60_000L) } }
        // Wi-Fi reconnect watchdog: nudges Android's STA client if it gets stuck after an AP drop.
        scope.launch { delay(60_000); while (true) { wifiKeeper.check(context); delay(60_000L) } }
        // Keep LineOS module subscriptions fresh in case a CAN module (e.g. KnobKey) hot-reboots.
        scope.launch { delay(5 * 60_000L); while (true) { resubscribePlugin?.invoke(); delay(5 * 60_000L) } }
        // The Sets tile shows the newest covers and the Fresh badge before the browser ever opens.
        scope.launch { delay(5_000); while (true) { browser.refresh(); delay(30 * 60_000L) } }
        settings.importIfPresent()
        scope.launch {
            settings.settings.collect { s ->
                ha.configure(s)
                keyboard.enabled = s.keyboardModules
            }
        }
        controller.voice = voice
        controller.sounds = ToneAlertSounds(context)
        controller.pinLock = PinLock(settings.pinVault)
        controller.attach(bus.events)
        barLog.start()
        scope.launch { barLog.events.collect { cube.onLog(it) } }
        cube.start()
        mqtt.start()
        // Wake word (off by default): armed/disarmed by the settings and connection, once a second.
        scope.launch { while (true) { delay(1_000); voice.maintainWakeWord() } }
        scope.launch { voice.wakeHeard.collect { controller.wake(); if (!visible.value) bringToFront() } }
        scope.launch {
            controller.foregroundRequests.collect { if (!visible.value) bringToFront() }
        }
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    ha.onNetworkAvailable()
                    mqtt.onNetworkAvailable()
                }
            }
        })
    }

    /** Settings' Pair button: Bae has 30 s to tap Approve on the bar. The token stays in prefs. */
    fun pairCube() {
        scope.launch {
            cube.note("pairing with the bar's hub: tap Approve on the bar")
            cube.note("pairing: ${cubeTransport.pair("BÆO Bar")}")
        }
    }

    /** Needs the SYSTEM_ALERT_WINDOW appop on Android 10 when called from the background. */
    fun bringToFront() {
        val i = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { context.startActivity(i) }
    }
}

class UltraBarApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.start()
    }
}

val Context.graph: AppGraph get() = (applicationContext as UltraBarApp).graph
