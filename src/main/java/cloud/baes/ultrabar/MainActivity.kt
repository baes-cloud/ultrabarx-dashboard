package cloud.baes.ultrabar

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import cloud.baes.ultrabar.core.AppTile
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.plugin.PluginService
import cloud.baes.ultrabar.ui.AppsGateway
import cloud.baes.ultrabar.ui.BarScreen
import cloud.baes.ultrabar.ui.SettingsExtras

class MainActivity : ComponentActivity() {

    private val apps by lazy { AndroidApps(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        // On the bar LineOS starts the plugin service itself; starting it here too is harmless
        // (one instance) and is how the emulator gets it (SDK FAQ: self-test).
        runCatching { startService(Intent(this, PluginService::class.java)) }

        val g = graph
        // LineOS's own left-edge swipe arrives as BACK (seen on the bar 2026-12-18: it used to
        // close the app). Now it steps back inside the app: popups, browsers, then the previous
        // page. Only with nothing left to go back to does the bar drop to LineOS, as before.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (g.controller.back() == "none") moveTaskToBack(true)
            }
        })
        setContent {
            val settings by g.settings.settings.collectAsState()
            val plugin by g.pluginStatus.collectAsState()
            val ui by g.controller.state.collectAsState()
            val ents by g.ha.entities.collectAsState()
            val mic by g.voice.micStatus.collectAsState()
            val mqtt by g.mqtt.status.collectAsState()
            val logStatus by g.barLog.status.collectAsState()
            val cube by g.cube.status.collectAsState()
            LaunchedEffect(Unit) {
                g.voice.permissionRequests.collect {
                    runCatching { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7) }
                }
            }
            // Dim for the night clock; the bar's own backlight schedule is a Friday check.
            val night = ents[E.NIGHT]?.isOn == true
            LaunchedEffect(ui.screensaver, ui.screenOff, night) {
                window.attributes = window.attributes.apply {
                    // Full by day, 0.45 at night (binary_sensor.baeo_night), screensaver 0.3 / 0.08, screen off 0.
                    // Party mode (auto_stay) never sleeps at all.
                    screenBrightness = cloud.baes.ultrabar.core.Backlight.level(ui.screenOff, ui.screensaver, night)
                }
            }
            BarScreen(
                c = g.controller,
                ha = g.ha,
                settings = settings,
                apps = apps,
                statusLines = listOf("Plugin: $plugin") + g.bus.statuses() + listOf("Mic: $mic", "MQTT: $mqtt"),
                onSaveSettings = { g.settings.save(it) },
                voice = g.voice.state,
                settingsExtras = SettingsExtras(
                    mqttLines = listOf("Status: $mqtt", "Bar log: $logStatus"),
                    cube = cube,
                    onPairCube = { g.pairCube() },
                ),
            )
        }
    }

    override fun onResume() {
        super.onResume()
        graph.visible.value = true
        graph.resubscribePlugin?.invoke()
        graph.controller.touch()
    }

    override fun onPause() {
        graph.visible.value = false
        super.onPause()
    }

    /** Emulator keyboard as DotKey/KnobKey; off while Settings or Plex search is open so typing works. */
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val g = graph
        val typing = g.controller.state.value.settingsOpen ||
            (g.plex.isOpen && g.plex.state.value.level is cloud.baes.ultrabar.plex.PlexLevel.Search)
        if (!typing && g.keyboard.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }
}

/** Apps page: launch by package; "home" = the LineOS home screen. */
class AndroidApps(private val ctx: Context) : AppsGateway {
    private val pm: PackageManager = ctx.packageManager
    private val icons = HashMap<String, ImageBitmap?>()

    private fun intentFor(t: AppTile): Intent? = when {
        t.pkg.isBlank() -> null
        t.pkg == "home" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        else -> pm.getLaunchIntentForPackage(t.pkg)
    }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun installed(t: AppTile): Boolean = intentFor(t)?.let { it.resolveActivity(pm) != null } ?: false

    override fun icon(t: AppTile): ImageBitmap? {
        // containsKey, not getOrPut: a missing app's null is remembered too, not looked up every frame.
        if (icons.containsKey(t.pkg)) return icons[t.pkg]
        val bmp = runCatching {
            val i = intentFor(t) ?: return@runCatching null
            val ri = pm.resolveActivity(i, 0) ?: return@runCatching null
            ri.loadIcon(pm).toBitmap(112, 112).asImageBitmap()
        }.getOrNull()
        icons[t.pkg] = bmp
        return bmp
    }

    override fun launch(t: AppTile): Boolean = intentFor(t)?.let { runCatching { ctx.startActivity(it) }.isSuccess } ?: false
}
