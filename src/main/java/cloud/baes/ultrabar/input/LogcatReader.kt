package cloud.baes.ultrabar.input

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Follows the bar's log (`logcat -v epoch -T 1`) and decodes the SenseCube / VivoCube lines
 * ([BarLogDecoder]). Needs READ_LOGS, which an app cannot ask for at run time; grant it once:
 *
 *   adb shell pm grant cloud.baes.ultrabar android.permission.READ_LOGS
 *
 * Without it logcat only shows this app's own lines, so the reader doesn't start and says why.
 * Lines stay on the bar: only the decoded values leave (MQTT, the cube logic).
 */
class LogcatReader(private val context: Context, private val scope: CoroutineScope) {
    companion object { private const val TAG = "UltraBarLog" }

    private val decoder = BarLogDecoder()
    private val _events = MutableSharedFlow<BarLogEvent>(extraBufferCapacity = 256)
    val events: SharedFlow<BarLogEvent> = _events.asSharedFlow()
    private val _status = MutableStateFlow("not started")
    val status: StateFlow<String> = _status.asStateFlow()
    private var job: Job? = null
    @Volatile private var proc: Process? = null

    val hasPermission: Boolean
        get() = context.checkSelfPermission(android.Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (job != null) return
        if (!hasPermission) {
            _status.value = "needs READ_LOGS: adb shell pm grant cloud.baes.ultrabar android.permission.READ_LOGS"
            return
        }
        job = scope.launch(Dispatchers.IO) {
            var backoff = 2_000L
            while (isActive) {
                val lines = runCatching { follow() }.getOrElse { e -> Log.w(TAG, "logcat: ${e.javaClass.simpleName}"); 0 }
                if (lines > 100) backoff = 2_000L
                _status.value = "logcat ended, restarting in ${backoff / 1000} s"
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(60_000L)
            }
        }
    }

    /** One logcat process until it ends; returns how many lines it gave. */
    private suspend fun follow(): Int = withContext(Dispatchers.IO) {
        // Tag filtering would need LineOS's exact "+++" padding, so filter in-process instead.
        val p = ProcessBuilder("logcat", "-v", "epoch", "-T", "1").redirectErrorStream(true).start()
        proc = p
        _status.value = "reading the bar's log"
        var n = 0
        try {
            p.inputStream.bufferedReader().useLines { seq ->
                for (raw in seq) {
                    n++
                    if (!raw.contains("QLink") && !raw.contains("VCWidget")) continue
                    for (ev in decoder.decode(raw)) _events.tryEmit(ev)
                }
            }
        } finally {
            runCatching { p.destroy() }
            proc = null
        }
        n
    }

    fun stop() { job?.cancel(); job = null; proc?.destroy() }
}
