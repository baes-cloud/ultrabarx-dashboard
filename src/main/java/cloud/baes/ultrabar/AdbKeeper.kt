package cloud.baes.ultrabar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

/**
 * Keeps Wi-Fi adb on across reboots: LineOS resets Settings.Global adb_enabled to 0 at boot
 * (persist.adb.tcp.port 5555 survives). Only with the one-time grant
 * `adb shell pm grant cloud.baes.ultrabar android.permission.WRITE_SECURE_SETTINGS`; without it
 * this does nothing. Runs at app start, on BOOT_COMPLETED and every 10 min from the app graph.
 */
object AdbKeeper {
    private const val TAG = "UltraBarAdb"

    fun canWrite(context: Context): Boolean =
        context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    /** True if adb was off and this turned it on. */
    fun ensure(context: Context): Boolean {
        if (!canWrite(context)) return false
        return runCatching {
            val cr = context.contentResolver
            if (Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1) return false
            Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1).also { Log.i(TAG, "adb_enabled was 0, set to 1: $it") }
        }.onFailure { Log.w(TAG, "could not set adb_enabled: ${it.message}") }.getOrDefault(false)
    }
}

/** BOOT_COMPLETED: starting the process runs UltraBarApp (which calls AdbKeeper too); this makes sure. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) AdbKeeper.ensure(context)
    }
}
