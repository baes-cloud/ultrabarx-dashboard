package cloud.baes.ultrabar

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.util.Log

/** Action chosen by [WifiWatchdog] on each periodic check. */
enum class WifiAction { NONE, RECONNECT, REASSOCIATE_AND_SCAN }

/**
 * Pure state machine deciding when to nudge Android's Wi-Fi client back onto a saved SSID
 * (for example after an AP firmware reboot or channel change while LineOS's VivoCube hotspot
 * keeps STA+AP concurrent mode busy).
 */
class WifiWatchdog(private val escalateEvery: Int = 3) {
    var disconnectedChecks: Int = 0
        private set

    fun evaluate(wifiEnabled: Boolean, hasWifiTransport: Boolean): WifiAction {
        if (!wifiEnabled || hasWifiTransport) {
            disconnectedChecks = 0
            return WifiAction.NONE
        }
        disconnectedChecks++
        return if (disconnectedChecks % escalateEvery == 0) WifiAction.REASSOCIATE_AND_SCAN
        else WifiAction.RECONNECT
    }
}

/**
 * Nudges Android 10's Wi-Fi stack if the bar's STA link drops and stays disconnected.
 * Uses only standard `ACCESS_WIFI_STATE` + `CHANGE_WIFI_STATE` APIs; safe no-op if unavailable.
 */
class WifiKeeper(private val watchdog: WifiWatchdog = WifiWatchdog()) {
    companion object {
        private const val TAG = "UltraBarWifi"
    }

    private var wifiLock: WifiManager.WifiLock? = null

    /** Hold a high-performance Wi-Fi lock while the bar's foreground service is alive (keeps wall-powered radio out of power-save sleep). */
    @Suppress("DEPRECATION")
    fun acquireLock(context: Context) {
        if (wifiLock?.isHeld == true) return
        runCatching {
            val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: return
            val lock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "UltraBar:KeepWifi").apply {
                setReferenceCounted(false)
                acquire()
            }
            wifiLock = lock
            Log.i(TAG, "Acquired WIFI_MODE_FULL_HIGH_PERF lock")
        }.onFailure { Log.w(TAG, "WifiLock acquire failed: ${it.message}") }
    }

    fun releaseLock() {
        runCatching {
            wifiLock?.let { if (it.isHeld) it.release() }
            wifiLock = null
        }
    }

    @Suppress("DEPRECATION")
    fun check(context: Context): WifiAction {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java) ?: return WifiAction.NONE
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return WifiAction.NONE
        val wifiEnabled = runCatching { wm.isWifiEnabled }.getOrDefault(false)
        val hasWifi = runCatching {
            cm.allNetworks.any { n ->
                cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrDefault(false)

        val action = watchdog.evaluate(wifiEnabled, hasWifi)
        when (action) {
            WifiAction.NONE -> {}
            WifiAction.RECONNECT -> {
                val ok = runCatching { wm.reconnect() }.getOrDefault(false)
                Log.w(TAG, "Wi-Fi disconnected (check #${watchdog.disconnectedChecks}); reconnect()=$ok")
            }
            WifiAction.REASSOCIATE_AND_SCAN -> {
                val ok = runCatching { wm.reassociate() }.getOrDefault(false)
                val scan = runCatching { wm.startScan() }.getOrDefault(false)
                Log.w(TAG, "Wi-Fi still disconnected (check #${watchdog.disconnectedChecks}); reassociate()=$ok startScan()=$scan")
            }
        }
        return action
    }
}
