package cloud.baes.ultrabar.mqtt

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Keeps the SenseCube quiet on the broker. It reports temperature, humidity and light about
 * once a second and sound level twice a second, so a reading only goes out when it moved enough
 * to matter, and never more than once per [minGapMs] per topic (the latest value waits for the
 * gap, via [due]):
 *
 *   temperature  0.2 °C        humidity  1 %RH
 *   illuminance  5 lx or 15 %  noise     10 s average, 3 dB
 *
 * Input is the payload [BarTopics.sense] would send (already rounded and in °C).
 */
class SenseFilter(private val minGapMs: Long = 10_000L, private val noiseWindowMs: Long = 10_000L) {
    private val sent = HashMap<String, Pair<Double, Long>>()
    private val pending = LinkedHashMap<String, MqttMsg>()
    private var noiseSum = 0.0
    private var noiseN = 0
    private var noiseStart = -1L

    fun moved(topic: String, last: Double, v: Double): Boolean = when (topic) {
        BarTopics.TEMPERATURE -> abs(v - last) >= 0.2 - 1e-9
        BarTopics.HUMIDITY -> abs(v - last) >= 1.0
        BarTopics.LUX -> abs(v - last) >= max(5.0, 0.15 * last)
        BarTopics.NOISE -> abs(v - last) >= 3.0
        else -> v != last
    }

    /** A reading; returns what to send now (or null: unchanged, or waiting for the gap). */
    fun offer(m: MqttMsg, now: Long): MqttMsg? {
        if (m.topic == BarTopics.NOISE) {
            val v = m.payload.toDoubleOrNull() ?: return null
            if (noiseStart < 0) noiseStart = now
            noiseSum += v; noiseN++
            return null // goes out from [due] when the window closes
        }
        return consider(m, now)
    }

    private fun consider(m: MqttMsg, now: Long): MqttMsg? {
        val v = m.payload.toDoubleOrNull() ?: return null
        val last = sent[m.topic]
        if (last != null && !moved(m.topic, last.first, v)) { pending.remove(m.topic); return null }
        if (last != null && now - last.second < minGapMs) { pending[m.topic] = m; return null }
        sent[m.topic] = v to now
        pending.remove(m.topic)
        return m
    }

    /** Held-back readings whose gap is over, plus the noise average when its window closes. */
    fun due(now: Long): List<MqttMsg> {
        val out = ArrayList<MqttMsg>()
        if (noiseN > 0 && now - noiseStart >= noiseWindowMs) {
            val avg = (noiseSum / noiseN).roundToInt()
            noiseSum = 0.0; noiseN = 0; noiseStart = -1
            consider(MqttMsg(BarTopics.NOISE, avg.toString(), retain = true), now)?.let { out += it }
        }
        pending.values.filter { now - (sent[it.topic]?.second ?: 0L) >= minGapMs }.forEach { m ->
            pending.remove(m.topic); sent[m.topic] = (m.payload.toDoubleOrNull() ?: 0.0) to now; out += m
        }
        return out
    }

    fun reset() { sent.clear() }
}

/**
 * SenseCube presence from what we can see of the radar.
 *
 * - The SDK's own "presence" event (README: true/false) is taken as is when it comes; on our bar
 *   (LineOS 1.0.10) it never did during a 3 min capture.
 * - The radar trigger in the log (CAN 0x0201, "onProximityTriggerSignalReport") arrives about
 *   once a second while it sees anything. Present = a trigger in the last [holdMs] (LineOS's own
 *   presence card resets after 5 s; 15 s rides over short gaps, like a person sitting still).
 *
 * It also counts triggers per minute and keeps the last raw value: if the trigger turns out to
 * fire all the time (a constant 0x0201 even in an empty room), the rate and the raw value are
 * how Bae and the eval in ha/sensecube-eval.yaml will see it.
 */
class PresenceTracker(private val holdMs: Long = 15_000L) {
    var present: Boolean? = null
        private set
    var lastRaw: String? = null
        private set
    private var lastTrigger = -1L
    private var sdkPresent: Boolean? = null
    private val triggers = ArrayDeque<Long>()

    /** A radar trigger; returns the new presence if it changed. */
    fun trigger(now: Long, raw: String?): Boolean? {
        lastTrigger = now
        if (raw != null) lastRaw = raw
        triggers.addLast(now)
        prune(now)
        return update(now)
    }

    /** The SDK's presence event. */
    fun sdk(now: Long, p: Boolean): Boolean? { sdkPresent = p; return update(now) }

    /** Called every second; returns the new presence if it changed (the hold ran out). */
    fun tick(now: Long): Boolean? { prune(now); return update(now) }

    fun perMinute(now: Long): Int { prune(now); return triggers.size }

    private fun prune(now: Long) { while (triggers.isNotEmpty() && now - triggers.first() > 60_000L) triggers.removeFirst() }

    private fun update(now: Long): Boolean? {
        val radar = lastTrigger >= 0 && now - lastTrigger <= holdMs
        val p = radar || sdkPresent == true
        // Never invent an OFF before anything was ever heard.
        if (present == null && !p && lastTrigger < 0 && sdkPresent == null) return null
        if (p == present) return null
        present = p
        return p
    }
}
