package cloud.baes.ultrabar.input

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Gesture {
    /** [count] quick presses in a row: 1 = press, 2 = double, 3 = triple. */
    data class Tap(val count: Int) : Gesture
    /** Held past the hold threshold; fires once, while still held. */
    data object Hold : Gesture
    /** The key that fired [Hold] was let go (push-to-talk ends on this). */
    data object HoldEnd : Gesture
}

data class KeyId(val module: Module, val key: Int)

/**
 * Turns key down/up edges into press / double / triple / hold. The SDK only gives edges
 * (plus a repeatCount), so the timing lives here, the same way for the SDK and the keyboard.
 *
 * A key whose [maxTaps] is 1 fires on release with no wait; one that also has a double or
 * triple waits [tapWindowMs] after the last release to see if another press follows. Hold
 * fires after [holdMs] by timer, so it doesn't depend on how often the bar sends repeats;
 * letting go of a held key then fires [Gesture.HoldEnd].
 */
class KeyGestures(
    private val scope: CoroutineScope,
    private val maxTaps: (KeyId) -> Int,
    private val onGesture: (KeyId, Gesture, Boolean) -> Unit,
    private val tapWindowMs: Long = 350,
    private val holdMs: Long = 600,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** A down this long after the key's last edge is a fresh press even if its up never came. */
    private val staleDownMs: Long = 3_000,
) {
    private class KeyState {
        var down = false
        var lastEdgeAt = 0L
        var holdFired = false
        var taps = 0
        var background = false
        var holdJob: Job? = null
        var tapJob: Job? = null
    }

    private val keys = HashMap<KeyId, KeyState>()

    fun onKey(e: ModuleEvent.Key) {
        val id = KeyId(e.module, e.key)
        val s = keys.getOrPut(id) { KeyState() }
        s.background = e.background
        val now = clock()
        val sinceEdge = now - s.lastEdgeAt
        if (e.down) {
            // A repeat while held, unless the up was lost (module reconnect, app hand-off):
            // then a down long after the last edge starts over instead of leaving the key dead.
            // A held key keeps sending repeats, so a real hold never looks stale.
            if (s.down && (e.repeat > 0 || sinceEdge < staleDownMs)) { s.lastEdgeAt = now; return }
            if (s.down) { s.holdJob?.cancel(); s.taps = 0; if (s.holdFired) onGesture(id, Gesture.HoldEnd, s.background) }
            s.lastEdgeAt = now
            s.down = true
            s.holdFired = false
            s.tapJob?.cancel()
            s.holdJob = scope.launch {
                delay(holdMs)
                s.holdFired = true
                s.taps = 0
                onGesture(id, Gesture.Hold, s.background)
            }
        } else {
            if (!s.down) return // an up we never saw go down
            s.lastEdgeAt = now
            s.down = false
            s.holdJob?.cancel()
            if (s.holdFired) {
                s.holdFired = false
                onGesture(id, Gesture.HoldEnd, s.background)
                return
            }
            s.taps++
            if (s.taps >= maxTaps(id).coerceAtLeast(1)) {
                val n = s.taps
                s.taps = 0
                onGesture(id, Gesture.Tap(n), s.background)
            } else {
                s.tapJob = scope.launch {
                    delay(tapWindowMs)
                    val n = s.taps
                    s.taps = 0
                    if (n > 0) onGesture(id, Gesture.Tap(n), s.background)
                }
            }
        }
    }

    /** Forgets every key's state (LineOS re-registered: edges in flight are lost). */
    fun reset() {
        keys.values.forEach { it.holdJob?.cancel(); it.tapJob?.cancel() }
        keys.clear()
    }
}
