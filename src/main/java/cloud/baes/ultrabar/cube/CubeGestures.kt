package cloud.baes.ultrabar.cube

import cloud.baes.ultrabar.input.BarLogEvent

enum class CubeGesture(val id: String) { TAP("tap"), DOUBLE("double"), HOLD("hold") }

sealed interface CubeInput {
    val timeMs: Long
    data class Gesture(override val timeMs: Long, val gesture: CubeGesture, val how: String) : CubeInput
    /** A cube line or frame we can't read yet. Logged (rate-limited) so the format can be learned. */
    data class Unknown(override val timeMs: Long, val raw: String) : CubeInput
}

/**
 * VivoCube presses, from the bar's log. The cube only knows tap / double / hold for a whole
 * widget (no x/y), and B7 never captured a real press, so this reads every shape we can think
 * of and logs the rest:
 *
 * 1. A line that names the gesture (CLICK / DOUBLE_CLICK / LONG_PRESS, as LineOS's KeyMode and
 *    QLinkGestureHelper call them) wins.
 * 2. A QLink key-event frame from the cube's CAN id, `[00][key hi][key lo][act]` like the DotKey
 *    (QLinkDevKeyboard: act 1 = down, 2 = still held, 0 = up), timed here: down..up under
 *    [holdMs] is a tap, a second tap within [doubleGapMs] makes a double, [holdMs] held is a hold.
 * 3. Anything else that looks like a press (the launcher's "widget not found, widgetId:101" for
 *    our unregistered widget, a key/press/click word, an unknown frame on the cube's message
 *    channel) counts as press evidence. Lines closer than [burstGapMs] form one burst: a burst
 *    lasting [holdMs] is a hold (key heartbeats every ~100 ms keep a held press going), a short
 *    one a tap, two short ones a double.
 *
 * Known non-press traffic is ignored: our own config pushes (cmd 0x31 and its "Config download
 * started" ack), the ~5 s Wi-Fi state poll replies, and everything within [quietAfterPushMs] of a
 * push or layer switch ([mute]). A hold must be a real sustained press either way; the door's
 * let-in is gated on a ring in the last 60 s on top of this, in the app and again in HA.
 */
class CubeGestureDecoder(
    private val holdMs: Long = 600,
    private val doubleGapMs: Long = 350,
    private val burstGapMs: Long = 250,
    private val quietAfterPushMs: Long = 3_000,
) {
    companion object { private const val STALE_MS = 5_000L }
    private var mutedUntil = Long.MIN_VALUE
    // precise edges
    private var downAt = -1L
    private var holdFired = false
    private var preciseUntil = Long.MIN_VALUE
    // bursts
    private var burstStart = -1L
    private var burstLast = -1L
    private var burstHold = false
    // taps waiting to see if a second one follows
    private var taps = 0
    private var tapDeadline = -1L
    private var explicitUntil = Long.MIN_VALUE

    private val gestureWord = Regex("""(?i)(long[_ ]?press|long[_ ]?click|double[_ ]?click|double[_ ]?tap|single[_ ]?click|\bclick\b|\btap\b)""")
    private val pressWord = Regex("""(?i)(widget ?not ?found|widgetId|keyEvent|key ?code|\bpress|\bbutton\b|\bclick|\btouch)""")
    private val ignoreText = Regex("""(?i)(write message|config download|download start|update ?conf|cmd:\[31])""")

    /** Ignore cube chatter caused by our own push or layer switch at [now]. */
    fun mute(now: Long) { mutedUntil = now + quietAfterPushMs }

    fun onEvent(e: BarLogEvent): List<CubeInput> = when (e) {
        is BarLogEvent.CubeText -> text(e.timeMs, e.msg)
        is BarLogEvent.CubeCan -> frame(e)
        else -> emptyList()
    }

    private fun text(t: Long, msg: String): List<CubeInput> {
        if (ignoreText.containsMatchIn(msg)) return emptyList()
        if (msg.contains("received data:", ignoreCase = true) && Regex("""received data:\s*FF31""", RegexOption.IGNORE_CASE).containsMatchIn(msg)) return emptyList()
        if (t < mutedUntil) return emptyList()
        gestureWord.find(msg)?.let { m ->
            val w = m.value.lowercase().replace('_', ' ')
            val g = when {
                w.startsWith("long") -> CubeGesture.HOLD
                w.startsWith("double") -> CubeGesture.DOUBLE
                else -> CubeGesture.TAP
            }
            explicitUntil = t + 1_500
            resetPress()
            return listOf(CubeInput.Gesture(t, g, "log word '${m.value}'"))
        }
        if (pressWord.containsMatchIn(msg)) return evidence(t, msg)
        return listOf(CubeInput.Unknown(t, "text: $msg"))
    }

    private fun frame(e: BarLogEvent.CubeCan): List<CubeInput> {
        val f = e.frame
        val t = e.timeMs
        if (f.reply || f.data.isEmpty()) return emptyList()          // Wi-Fi state polls, acks
        if (f.data.length >= 6 && f.data.substring(2, 6).equals("FF31", ignoreCase = true)) return emptyList() // config ack
        if (t < mutedUntil) return emptyList()
        val b = f.bytes
        // [00][FF][op]...: the cube's own status messages ("Config download started" etc). Not presses.
        if (b.size >= 2 && b[1] == 0xFF.toByte()) return listOf(CubeInput.Unknown(t, "status dev ${f.devId} ${f.data}"))
        // dev 0 / 256 = the cube's main device (status, Wi-Fi state), 3 = its message channel.
        if (f.devId !in setOf(0, 3, 256) && b.size >= 4 && b[0].toInt() == 0 && (b[3].toInt() and 0xFF) in 0..2) {
            return edge(t, b[3].toInt() and 0xFF, "frame dev ${f.devId} ${f.data}")
        }
        return evidence(t, "frame dev ${f.devId} cmd 0x${f.cmd.toString(16)} ${f.data}") +
            CubeInput.Unknown(t, "frame dev ${f.devId} cmd 0x${f.cmd.toString(16)} data ${f.data}")
    }

    private fun edge(t: Long, act: Int, raw: String): List<CubeInput> {
        if (t < explicitUntil) return emptyList()
        preciseUntil = t + 2_000
        burstStart = -1
        return when (act) {
            1 -> { downAt = t; holdFired = false; emptyList() }
            2 -> if (downAt >= 0 && !holdFired && t - downAt in holdMs..STALE_MS) { holdFired = true; taps = 0; listOf(CubeInput.Gesture(t, CubeGesture.HOLD, "key frames ($raw)")) } else emptyList()
            else -> {
                if (downAt >= 0 && t - downAt > STALE_MS) downAt = -1 // its down was long ago: not one press
                val held = downAt >= 0 && t - downAt >= holdMs
                val out = when {
                    holdFired -> emptyList()
                    held -> listOf(CubeInput.Gesture(t, CubeGesture.HOLD, "key frames ($raw)"))
                    downAt >= 0 -> tap(t, "key frames")
                    else -> emptyList()
                }
                downAt = -1; holdFired = false
                out
            }
        }
    }

    private fun evidence(t: Long, raw: String): List<CubeInput> {
        if (t < explicitUntil || t < preciseUntil) return emptyList()
        if (burstStart < 0 || t - burstLast > burstGapMs) {
            val out = closeBurst()
            burstStart = t; burstLast = t; burstHold = false
            return out
        }
        burstLast = t
        if (!burstHold && t - burstStart >= holdMs) {
            burstHold = true; taps = 0; tapDeadline = -1
            return listOf(CubeInput.Gesture(t, CubeGesture.HOLD, "press lines for ${t - burstStart} ms ($raw)"))
        }
        return emptyList()
    }

    private fun closeBurst(): List<CubeInput> {
        if (burstStart < 0) return emptyList()
        val wasHold = burstHold
        val end = burstLast
        burstStart = -1; burstHold = false
        return if (wasHold) emptyList() else tap(end, "press lines")
    }

    private fun tap(t: Long, how: String): List<CubeInput> {
        taps++
        if (taps >= 2) { taps = 0; tapDeadline = -1; return listOf(CubeInput.Gesture(t, CubeGesture.DOUBLE, how)) }
        tapDeadline = t + doubleGapMs
        return emptyList()
    }

    private fun resetPress() { downAt = -1; holdFired = false; burstStart = -1; burstHold = false; taps = 0; tapDeadline = -1 }

    /** Call often (every 100 ms) with the log clock: closes bursts and settles single taps. */
    fun poll(now: Long): List<CubeInput> {
        val out = ArrayList<CubeInput>()
        if (burstStart >= 0 && now - burstLast > burstGapMs) out += closeBurst()
        if (taps == 1 && tapDeadline in 0..now) { taps = 0; tapDeadline = -1; out += CubeInput.Gesture(now, CubeGesture.TAP, "single") }
        return out
    }
}
