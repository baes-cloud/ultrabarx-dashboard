package cloud.baes.ultrabar.input

import java.util.Locale

/**
 * The bar's own log, read with `logcat -v epoch` (needs READ_LOGS, granted once over adb).
 *
 * Why: the plugin SDK (1.1.1) hands plugins temperature, humidity, illuminance and noise, but
 * not the SenseCube's radar trigger or its taps, and nothing at all from the VivoCube. LineOS
 * logs every one of them. Lines seen on our bar (LineOS 1.0.10, 2026-12-11):
 *
 *   1796980397.384  4988  5057 D QLinkCanGateway+++++++++: msg decoded[13544]:[cmd:0x22, tp:cmd, if:0, subnet:0,
 *                       canId:0x012->0xFFF, devId:13->0, seq:0x02, crc1:0x2D, crc2:0xC5, data:0x0201]
 *   1796980397.384  4988  5054 I QLinkSenseCube++++++++++: onProximityTriggerSignalReport
 *   1796980397.043  4988  5054 I QLinkSenseCube++++++++++: onSplReport, value:32dB
 *   1796980398.580  4988  5054 I QLinkSenseCube++++++++++: onTemperatureReport, value:29.6℃
 *   12-11 19:51:05.280 I/QLinkSenseCube++++++++++( 4988): onShockWakeStateReport, event:0     (CAN devId:15 data:0x0300)
 *   12-11 19:51:01.269 I/QLinkSenseCube++++++++++( 4988): onShockWakeStateReport, isWake:true (CAN devId:15 data:0x0201)
 *
 * The CAN data is a QLink property report: first byte = property id, the rest = its value, big
 * endian. SenseCube sub-devices (community/UltraWorkspaceMac sensecube-findings.md): 10 light,
 * 11 temperature, 12 humidity, 13 radar (property 2 = presence trigger, a bool), 14 sound level,
 * 15 shock (2 = wake state, 3 = tap event id). So the radar's constant 0x0201 is "property 2 =
 * 1", a trigger, about once a second while it sees something.
 */
data class LogLine(val timeMs: Long, val pid: Int, val level: Char, val tag: String, val msg: String)

object LogLineParser {
    // -v epoch:  "  1796980397.384  4988  5054 I QLinkSenseCube++++++++++: onSplReport, value:32dB"
    private val EPOCH = Regex("""^\s*(\d{6,})\.(\d{3})\s+(\d+)\s+\d+\s+([VDIWEF])\s+(.*?):\s(.*)$""")
    // -v time:   "12-11 19:51:05.280 I/QLinkSenseCube++++++++++( 4988): onShockWakeStateReport, event:0"
    private val TIME = Regex("""^(\d\d)-(\d\d)\s+(\d\d):(\d\d):(\d\d)\.(\d{3})\s+([VDIWEF])/(.*?)\(\s*(\d+)\):\s(.*)$""")

    /** Tag without LineOS's "+++" padding (it differs per tag and may change between versions). */
    fun cleanTag(t: String): String = t.trim().trimEnd('+').trim()

    fun parse(line: String): LogLine? {
        EPOCH.matchEntire(line)?.let { m ->
            val (s, ms, pid, lvl, tag, msg) = m.destructured
            return LogLine(s.toLong() * 1000 + ms.toLong(), pid.toInt(), lvl[0], cleanTag(tag), msg)
        }
        TIME.matchEntire(line)?.let { m ->
            val g = m.groupValues
            // Only differences matter for -v time (tests); month/day folded into a rough ms count.
            val t = ((((g[1].toLong() * 31 + g[2].toLong()) * 24 + g[3].toLong()) * 60 + g[4].toLong()) * 60 + g[5].toLong()) * 1000 + g[6].toLong()
            return LogLine(t, g[9].toInt(), g[7][0], cleanTag(g[8]), g[10])
        }
        return null
    }
}

/** One decoded CAN frame from QLinkCanGateway's "msg decoded" line. */
data class CanFrame(val timeMs: Long, val canId: Int, val devId: Int, val cmd: Int, val reply: Boolean, val data: String) {
    val bytes: ByteArray get() = hexBytes(data)
}

fun hexBytes(hex: String): ByteArray {
    val h = hex.removePrefix("0x").removePrefix("0X").filter { !it.isWhitespace() }
    if (h.length % 2 != 0 || h.any { Character.digit(it, 16) < 0 }) return ByteArray(0)
    return ByteArray(h.length / 2) { i -> ((Character.digit(h[2 * i], 16) shl 4) or Character.digit(h[2 * i + 1], 16)).toByte() }
}

/** A QLink property report: [prop] = first byte, [value] = the rest, big endian (null if no value bytes or over 8). */
data class QLinkReport(val prop: Int, val value: Long?) {
    companion object {
        fun of(hex: String?): QLinkReport? {
            val b = hex?.let { hexBytes(it) } ?: return null
            if (b.isEmpty()) return null
            val rest = b.drop(1)
            val v = if (rest.isEmpty() || rest.size > 8) null else rest.fold(0L) { acc, x -> (acc shl 8) or (x.toLong() and 0xFF) }
            return QLinkReport(b[0].toInt() and 0xFF, v)
        }
    }
}

/** What the log says, already decoded. */
sealed interface BarLogEvent {
    val timeMs: Long
    /** A SenseCube reading (same kinds as the SDK: temperature °C, humidity %, illuminance lux, noise dB). */
    data class Reading(override val timeMs: Long, val kind: String, val value: Double, val unit: String) : BarLogEvent
    /** One radar trigger. [raw] = the CAN data just before it ("0201"), [report] decoded. */
    data class ProximityTrigger(override val timeMs: Long, val raw: String?, val report: QLinkReport?) : BarLogEvent
    /** The SenseCube's shock sensor woke (a knock, before LineOS decides which tap pattern it was). */
    data class ShockWake(override val timeMs: Long, val awake: Boolean, val raw: String?) : BarLogEvent
    /** A SenseCube tap pattern (LineOS "event:N", the scene default:6:sense_cube:N). */
    data class SenseTap(override val timeMs: Long, val code: Int, val raw: String?) : BarLogEvent
    /** A line from the VivoCube driver (QLinkVivoCube): presses, acks, "widget not found". */
    data class CubeText(override val timeMs: Long, val msg: String) : BarLogEvent
    /** A CAN frame from the VivoCube's CAN id (presses may arrive this way). */
    data class CubeCan(override val timeMs: Long, val frame: CanFrame) : BarLogEvent
    /** The LineOS launcher's pid changed (it restarted: its leaked upload callbacks are gone). */
    data class LauncherPid(override val timeMs: Long, val pid: Int) : BarLogEvent
    /** A SenseCube line we don't know yet (kept for the log, so new formats can be learned). */
    data class UnknownSense(override val timeMs: Long, val msg: String) : BarLogEvent
}

/**
 * Turns parsed log lines into [BarLogEvent]s. Stateful only to pair a report line with the CAN
 * frame logged just before it (same pid, within [pairWindowMs]) and to learn the VivoCube's CAN
 * id from its own "received data" lines (default 0x005, seen on our bar).
 */
class BarLogDecoder(private val pairWindowMs: Long = 300, cubeCanId: Int = 0x005) {
    @Volatile var cubeCanId: Int = cubeCanId
        private set
    @Volatile var launcherPid: Int? = null
        private set
    private val lastByDev = HashMap<Int, CanFrame>()
    private val recentCan = ArrayDeque<CanFrame>()

    companion object {
        const val TAG_SENSE = "QLinkSenseCube"
        const val TAG_CAN = "QLinkCanGateway"
        const val TAG_CUBE = "QLinkVivoCube"
        /** Tags we care about; the launcher logs them all (their pid = the launcher's). */
        val TAGS = setOf(TAG_SENSE, TAG_CAN, TAG_CUBE)
        private val CAN = Regex("""msg decoded\[\d+]:\[cmd:0x([0-9A-Fa-f]+), tp:(\w+),.*?canId:0x([0-9A-Fa-f]+)->0x[0-9A-Fa-f]+, devId:(\d+)->\d+,.*?data:(0x[0-9A-Fa-f]+|NONE)]""")
        private val VALUE = Regex("""value:\s*(-?\d+(?:\.\d+)?)\s*(\S*)""")
        private val EVENT = Regex("""event:\s*(-?\d+)""")
        private val WAKE = Regex("""isWake:\s*(true|false)""")
        private val RECEIVED = Regex("""received data:\s*([0-9A-Fa-f]+)""")
        /** SenseCube sub-device ids on the wire. */
        const val DEV_RADAR = 13
        const val DEV_SHOCK = 15
    }

    fun decode(raw: String): List<BarLogEvent> = LogLineParser.parse(raw)?.let { decode(it) } ?: emptyList()

    fun decode(l: LogLine): List<BarLogEvent> {
        if (l.tag !in TAGS && !l.tag.startsWith("VCWidget")) return emptyList()
        val out = ArrayList<BarLogEvent>(2)
        if (l.tag in TAGS && l.pid != launcherPid) { launcherPid = l.pid; out += BarLogEvent.LauncherPid(l.timeMs, l.pid) }
        when (l.tag) {
            TAG_CAN -> CAN.find(l.msg)?.let { m ->
                val (cmd, tp, can, dev, data) = m.destructured
                val f = CanFrame(l.timeMs, can.toInt(16), dev.toInt(), cmd.toInt(16), tp == "reply", if (data == "NONE") "" else data.removePrefix("0x").uppercase(Locale.ROOT))
                lastByDev[f.devId] = f
                recentCan.addLast(f)
                while (recentCan.size > 16) recentCan.removeFirst()
                if (f.canId == cubeCanId) out += BarLogEvent.CubeCan(l.timeMs, f)
            }
            TAG_SENSE -> out += sense(l)
            else -> {
                RECEIVED.find(l.msg)?.let { m -> learnCubeCan(l.timeMs, m.groupValues[1].uppercase(Locale.ROOT)) }
                out += BarLogEvent.CubeText(l.timeMs, l.msg)
            }
        }
        return out
    }

    private fun learnCubeCan(t: Long, hex: String) {
        if (hex.length < 4) return
        recentCan.lastOrNull { t - it.timeMs in 0..pairWindowMs && it.data.endsWith(hex) }?.let { cubeCanId = it.canId }
    }

    /** CAN data of [dev] if it was logged just before [t] by the same process. */
    private fun rawFor(dev: Int, t: Long): String? = lastByDev[dev]?.takeIf { t - it.timeMs in 0..pairWindowMs }?.data

    private fun sense(l: LogLine): BarLogEvent {
        val m = l.msg
        fun reading(kind: String, unit: String): BarLogEvent =
            VALUE.find(m)?.groupValues?.get(1)?.toDoubleOrNull()?.let { BarLogEvent.Reading(l.timeMs, kind, it, unit) }
                ?: BarLogEvent.UnknownSense(l.timeMs, m)
        return when {
            m.startsWith("onProximityTrigger") -> rawFor(DEV_RADAR, l.timeMs).let { BarLogEvent.ProximityTrigger(l.timeMs, it, QLinkReport.of(it)) }
            m.startsWith("onShockWake") -> {
                val raw = rawFor(DEV_SHOCK, l.timeMs)
                EVENT.find(m)?.let { BarLogEvent.SenseTap(l.timeMs, it.groupValues[1].toInt(), raw) }
                    ?: WAKE.find(m)?.let { BarLogEvent.ShockWake(l.timeMs, it.groupValues[1] == "true", raw) }
                    ?: BarLogEvent.UnknownSense(l.timeMs, m)
            }
            m.startsWith("onTemperatureReport") -> reading("temperature", "°C")
            m.startsWith("onHumidityReport") -> reading("humidity", "%")
            m.startsWith("onIlluminanceReport") -> reading("illuminance", "lx")
            m.startsWith("onSplReport") -> reading("noise", "dB")
            else -> BarLogEvent.UnknownSense(l.timeMs, m)
        }
    }
}
