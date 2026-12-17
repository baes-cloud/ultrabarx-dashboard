package cloud.baes.ultrabar.plugin

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import cloud.baes.ultrabar.MainActivity
import cloud.baes.ultrabar.R
import cloud.baes.ultrabar.graph
import cloud.baes.ultrabar.input.ModuleEventSink
import cloud.baes.ultrabar.input.ModuleEventSource
import cloud.baes.ultrabar.input.SdkEventParser
import cloud.baes.ultrabar.input.ModuleEvent
import cloud.baes.ultrabar.input.DotKeys
import cloud.baes.ultrabar.input.Module
import com.ultrabar.plugin.PluginClient
import kotlinx.coroutines.launch
import com.ultrabar.plugin.callback.CallResponder
import com.ultrabar.plugin.callback.ModuleEventResponder
import com.ultrabar.plugin.callback.PluginListener
import com.ultrabar.plugin.model.ActionSummary
import com.ultrabar.plugin.model.ActionsPayload
import com.ultrabar.plugin.model.CallPayload
import com.ultrabar.plugin.model.ModuleEventPayload
import com.ultrabar.plugin.model.ModuleType
import com.ultrabar.plugin.model.RegisterPayload
import com.ultrabar.plugin.model.RegisterResultPayload

/**
 * LineOS plugin service (SDK README sections 2, 3, 6). LineOS finds it from the manifest,
 * starts it at boot, and the SDK client inside connects to LineOS on 127.0.0.1:39001,
 * registers, and subscribes to DotKey + KnobKey (+ SenseCube) events.
 *
 * Module events are serial unicast with a 1 s reply timeout, foreground plugins first, so
 * every event is answered at once (consume or ignore) before it is handed to the controller
 * on the main thread.
 */
class PluginService : Service() {
    companion object {
        private const val TAG = "UltraBarPlugin"
        private const val CHANNEL = "ultrabar_plugin"
        private const val BOOT_WINDOW_MS = 10 * 60_000L
    }

    private var client: PluginClient? = null
    @Volatile private var registered = false
    private val parser = SdkEventParser()

    fun resubscribe() {
        val c = client ?: return
        if (!registered) return
        runCatching { c.subscribeModuleEvents(ModuleType.DOT_KEY, ModuleType.KNOB_KEY, ModuleType.SENSE_CUBE) }
    }

    private inner class Source(private val sink: ModuleEventSink) : ModuleEventSource {
        override val name = "LineOS SDK"
        @Volatile var state = "starting"
        override val status: String
            get() = "$state; key down = action ${parser.downAction}${if (parser.downActionLearned) " (learned)" else " (README default)"}"
    }

    private var source: Source? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        val g = graph
        g.wifiKeeper.acquireLock(this)
        val src = Source(g.bus).also { source = it; g.bus.register(it) }
        g.resubscribePlugin = { resubscribe() }
        startPluginClient(src)
        // LineOS starts us at boot: bring the bar's screen up over LineOS home, once.
        if (g.settings.settings.value.launchOnBoot && SystemClock.elapsedRealtime() < BOOT_WINDOW_MS && !g.visible.value) {
            g.bringToFront()
        }
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL, "UltraBar plugin", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("BÆO Bar")
            .setContentText("Listening to the knob and keys · tap to open")
            .setSmallIcon(R.drawable.ic_stat_bar)
            .setContentIntent(open)
            .build()
        startForeground(1001, n)
    }

    private fun setStatus(s: String) {
        source?.state = s
        graph.pluginStatus.value = s
        Log.i(TAG, s)
    }

    private fun startPluginClient(src: Source) {
        val c = PluginClient()
        val rp = RegisterPayload().apply {
            name = "BÆO Bar"
            packageName = applicationContext.packageName // must equal applicationId
        }
        c.setRegisterConfig(rp)
        // One harmless action, so LineOS lists us. It only brings the screen forward.
        val show = ActionSummary().apply {
            actionId = "baeo.show"
            name = "Show BÆO Bar"
            description = "Bring the BÆO Bar screen to the front"
        }
        // SenseCube taps never reach plugins as module events (LineOS runs them as scenes,
        // "default:6:sense_cube:N"), so these two are for a LineOS binding of the taps.
        val wake = ActionSummary().apply {
            actionId = "baeo.wake"
            name = "Wake BÆO Bar"
            description = "Wake the BÆO Bar screen and go to Media (SenseCube single tap)"
        }
        val off = ActionSummary().apply {
            actionId = "baeo.screen_off"
            name = "BÆO Bar screen off"
            description = "Turn the BÆO Bar screen dark until the next touch, knob or key (SenseCube double tap)"
        }
        c.setActionsConfig(ActionsPayload(listOf(show, wake, off)))
        c.setPluginListener(object : PluginListener {
            override fun onRegisterSuccess(payload: RegisterResultPayload) {
                registered = true
                setStatus("registered with LineOS")
                // Key edges in flight during a reconnect are lost: start every key afresh.
                graph.scope.launch { graph.controller.resetKeys() }
                // Also re-sent by the SDK after every reconnect.
                c.subscribeModuleEvents(ModuleType.DOT_KEY, ModuleType.KNOB_KEY, ModuleType.SENSE_CUBE)
            }

            override fun onRegisterFailed(t: Throwable) {
                registered = false
                setStatus("register failed: ${t.message}")
            }

            override fun onCall(payload: CallPayload, responder: CallResponder) {
                Log.i(TAG, "LineOS action ${payload.actionId}")
                when (payload.actionId) {
                    "baeo.show" -> graph.bringToFront()
                    "baeo.wake" -> graph.scope.launch { graph.controller.tapWake(); if (!graph.visible.value) graph.bringToFront() }
                    "baeo.screen_off" -> graph.scope.launch { graph.controller.screenOff() }
                }
                responder.sendSuccess(null)
            }

            override fun onModuleEvent(payload: ModuleEventPayload, responder: ModuleEventResponder) {
                val g = graph
                val visible = g.visible.value
                val effectiveAppState = SdkEventParser.effectiveAppState(payload.appState, visible)
                val ev = try {
                    parser.parse(payload.module?.wireName(), payload.action, payload.event, effectiveAppState)
                } catch (e: Exception) {
                    null
                }
                // Log DotKey + KnobKey edges (logcat -s UltraBarPlugin) for live hardware diagnostics.
                when {
                    ev is ModuleEvent.Key && ev.module == Module.DOT_KEY ->
                        Log.i(TAG, "DotKey keyCode ${ev.key} (${DotKeys.name(ev.key)}) ${if (ev.down) "down" else "up"} repeat ${ev.repeat}")
                    ev is ModuleEvent.Rotate ->
                        Log.i(TAG, "KnobKey rotate ${ev.delta} sdkState=${payload.appState} visible=$visible")
                    ev is ModuleEvent.Key && ev.module == Module.KNOB_KEY ->
                        Log.i(TAG, "KnobKey button ${if (ev.down) "down" else "up"} repeat ${ev.repeat} sdkState=${payload.appState} visible=$visible")
                }
                val take = when {
                    ev == null -> false
                    ev is ModuleEvent.Sense -> false // let others see it too
                    effectiveAppState == ModuleEventPayload.APP_STATE_FOREGROUND -> true
                    effectiveAppState == ModuleEventPayload.APP_STATE_BACKGROUND -> g.settings.settings.value.keysInBackground
                    else -> false
                }
                // Answer first (1 s timeout), then act.
                if (take) responder.consume() else responder.ignore(null)
                if (ev != null) g.scope.launch { g.bus.onEvent(ev) }
            }
        })
        client = c
        setStatus("connecting to LineOS")
        c.startAsync().whenComplete { _, t -> if (t != null) setStatus("no LineOS yet (${t.javaClass.simpleName}), retrying") }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        registered = false
        graph.resubscribePlugin = null
        graph.wifiKeeper.releaseLock()
        client?.stop()
        client = null
        source?.let { graph.bus.unregister(it) }
        source = null
        setStatus("stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

