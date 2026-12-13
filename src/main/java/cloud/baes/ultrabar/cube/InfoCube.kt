package cloud.baes.ultrabar.cube

import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.HaApi
import cloud.baes.ultrabar.ha.ServiceCall
import cloud.baes.ultrabar.input.BarLogEvent
import cloud.baes.ultrabar.mqtt.BarTopics
import cloud.baes.ultrabar.mqtt.MqttMsg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** What Settings shows about the cube. */
data class CubeStatus(
    val card: String = "off",
    val shown: String = "unknown",
    val uploads: Int = 0,
    val line: String = "not started",
    val paired: Boolean = false,
    val recent: List<String> = emptyList(),
)

/**
 * Drives the VivoCube as an info cube (B9). Decides the card ([CubeLogic]), renders it, and gets
 * it onto the cube the cheapest way:
 *
 *  - Paired with the bar's :7431 hub (Bae approved once): one package holds all six cards (one
 *    per layer, [CardKind]); it is uploaded only when the idle card's text or the alert text
 *    changes, and a ring, an alarm or a dismiss is a property 9 layer switch, with no upload and
 *    so no leaked callback. The bar caches property 9 and re-applies it, so the app always
 *    re-asserts the layer it wants after an upload.
 *  - Not paired: one card per upload (the B7 path), only when the card changes.
 *
 * Uploads: one at a time, 2 s apart, backing off 5 s to 5 min after failures, and never past the
 * [LeakGuard] budget. Gestures come from [CubeGestureDecoder]; what they do depends on the card
 * the cube is known to SHOW (not the one we want), so a hold can never act on a card that
 * isn't on the screen:
 *
 *   Door   hold = let in, ONLY if the intercom rang in the last 60 s; calls
 *          script.ultrabar_cube_let_in (HA checks the 60 s again, logs, then runs the same
 *          script.intercom_let_in the phone notification uses). Every request is logged.
 *   Alarm  hold = stop for today, tap = snooze 5 min.
 *   Alert / washer  tap = dismiss on the cube.
 */
class InfoCube(
    private val scope: CoroutineScope,
    private val ha: HaApi,
    private val settings: StateFlow<Settings>,
    private val transport: CubeTransport,
    private val guard: LeakGuard,
    private val render: (CubeCard) -> CubeFace,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val bootMin: () -> Long = { 0L },
    private val log: (String) -> Unit = {},
    /** Every let-in request, refused or sent (the app writes these to a file too). */
    private val audit: (String) -> Unit = {},
    /** Live HA only: in demo mode the cube is left alone. */
    private val live: () -> Boolean = { ha.connection.value == ConnState.CONNECTED },
) {
    companion object {
        const val CALENDAR_EVERY_MS = 15 * 60_000L
        const val MIN_GAP_MS = 2_000L
        const val ASSERT_AFTER_MS = 4_000L
        const val DONE_MS = 4_000L
        private val BACKOFF = longArrayOf(5_000, 15_000, 45_000, 120_000, 300_000)
    }

    private val _status = MutableStateFlow(CubeStatus())
    val status: StateFlow<CubeStatus> = _status.asStateFlow()
    private val _mqtt = MutableSharedFlow<MqttMsg>(extraBufferCapacity = 16)
    val mqtt: SharedFlow<MqttMsg> = _mqtt.asSharedFlow()

    val decoder = CubeGestureDecoder()
    private val kick = Channel<Unit>(Channel.CONFLATED)

    private var events: List<CalEvent> = emptyList()
    internal fun setEventsForTest(ev: List<CalEvent>) { events = ev }
    private var lastCalendarAt = 0L
    private val dismissed = HashSet<String>()
    private var doneUntil = 0L

    // What is on the cube (as far as we know).
    @Volatile var shown: CubeCard? = null
        private set
    private var previous: CubeCard? = null
    private var uploadSettlesAt = 0L
    private var uploadedContent: Any? = null
    private var layered = false
    private var lastUploadAt = 0L
    private var failures = 0
    private var retryAt = 0L
    private var assertAt = 0L
    private var lastCardId: String? = null
    private var refusedLine: String? = null
    private val recent = ArrayDeque<String>()
    private var unknownLogged = 0
    private var unknownWindow = 0L

    private val enabled: Boolean
        get() = settings.value.let { it.cubeEnabled && !it.demo } && live()

    fun start() {
        scope.launch { ha.entities.collect { kick.trySend(Unit) } }
        scope.launch { ha.connection.collect { if (it == ConnState.CONNECTED) { lastCalendarAt = 0L; kick.trySend(Unit) } } }
        scope.launch { settings.collect { kick.trySend(Unit) } }
        scope.launch {
            while (isActive) {
                delay(1_000)
                val now = clock()
                decoder.poll(now).forEach { onInput(it) }
                if (enabled && now - lastCalendarAt >= CALENDAR_EVERY_MS) refreshCalendar()
                kick.trySend(Unit)
            }
        }
        scope.launch { for (k in kick) runCatching { reconcile() }.onFailure { note("cube: ${it.javaClass.simpleName} ${it.message?.take(80)}") } }
    }

    // ---- inputs ---------------------------------------------------------------------------

    fun onLog(e: BarLogEvent) {
        when (e) {
            is BarLogEvent.LauncherPid -> guard.launcherPid(e.pid)
            is BarLogEvent.CubeText, is BarLogEvent.CubeCan -> decoder.onEvent(e).forEach { onInput(it) }
            else -> {}
        }
    }

    private fun onInput(i: CubeInput) {
        when (i) {
            is CubeInput.Gesture -> onGesture(i.gesture, i.how)
            is CubeInput.Unknown -> {
                // Learn the format, but don't flood the log: 10 lines a minute.
                val now = clock()
                if (now - unknownWindow > 60_000) { unknownWindow = now; unknownLogged = 0 }
                if (unknownLogged++ < 10) note("cube line not understood: ${i.raw.take(160)}")
                if (unknownLogged == 1) _mqtt.tryEmit(BarTopics.event(BarTopics.CUBE_PRESS, "unknown", "raw" to i.raw.take(200)))
            }
        }
    }

    fun onGesture(g: CubeGesture, how: String = "") {
        val now = clock()
        // An uploaded card needs ~2 s to reach the screen; until then the cube still shows the old one.
        val card = if (now < uploadSettlesAt) previous else shown
        _mqtt.tryEmit(BarTopics.event(BarTopics.CUBE_PRESS, g.id, "card" to (card?.kind?.id ?: "unknown"), "how" to how.take(120)))
        note("cube ${g.id} on ${card?.kind?.id ?: "unknown"} card ($how)")
        when (card) {
            is CubeCard.Door -> if (g == CubeGesture.HOLD) letIn(now) else note("door card: only a hold lets in")
            is CubeCard.Alarm -> when (g) {
                CubeGesture.HOLD -> alarmStop(now)
                CubeGesture.TAP -> { ha.call(ServiceCall("button", "press", E.ALARM_SNOOZE, label = "Snooze")); done(now) }
                else -> {}
            }
            is CubeCard.Washer -> { dismissed += card.key; kick.trySend(Unit) }
            is CubeCard.AlertCard -> { dismissed += card.key; kick.trySend(Unit) }
            else -> {}
        }
    }

    private fun letIn(now: Long) {
        val e = ha.entities.value
        val age = CubeLogic.doorWindow(e, now)
        val rang = CubeLogic.ringAt(e)?.let { Instant.ofEpochMilli(it).toString() } ?: "never"
        val why = when {
            age == null -> "no ring in the last ${CubeLogic.DOOR_WINDOW_MS / 1000} s (last ring $rang)"
            E.CUBE_LET_IN !in e -> "script.ultrabar_cube_let_in is not in HA (deploy ha/ultrabar-cube.yaml)"
            !settings.value.cubeLetIn -> "hold-to-let-in is off in Settings"
            else -> null
        }
        if (why != null) {
            audit("let-in REFUSED: $why")
            note("let-in refused: $why")
            return
        }
        audit("let-in REQUESTED: ring $rang, ${age!! / 1000} s ago -> ${E.CUBE_LET_IN}")
        ha.call(ServiceCall("script", E.CUBE_LET_IN.removePrefix("script."), data = mapOf("source" to "vivocube hold", "ring_age_s" to (age / 1000).toInt()), label = "Let in"))
        done(now)
    }

    private fun alarmStop(now: Long) {
        val e = ha.entities.value
        if (!CubeLogic.alarmActive(e)) { note("alarm stop ignored: the alarm isn't ringing or snoozed"); return }
        if (E.CUBE_ALARM_STOP in e) ha.call(ServiceCall("script", E.CUBE_ALARM_STOP.removePrefix("script."), data = mapOf("source" to "vivocube hold"), label = "Stop alarm"))
        else ha.call(ServiceCall("button", "press", E.ALARM_STOP, label = "Stop alarm"))
        done(now)
    }

    private fun done(now: Long) { doneUntil = now + DONE_MS; kick.trySend(Unit) }

    // ---- calendar --------------------------------------------------------------------------

    private suspend fun refreshCalendar() {
        val now = clock()
        lastCalendarAt = now
        val z = zone()
        val end = Instant.ofEpochMilli(now).atZone(z).toLocalDate().plusDays(2).atStartOfDay(z).toOffsetDateTime().toString()
        val resp = ha.callWithResponse("calendar", "get_events", E.CUBE_CALENDARS,
            mapOf("start_date_time" to Instant.ofEpochMilli(now).atZone(z).toOffsetDateTime().toString(), "end_date_time" to end))
        if (resp != null) events = CubeLogic.parseEvents(resp, z)
        else note("calendar: no answer from HA (kept the last list)")
    }

    // ---- reconcile -------------------------------------------------------------------------

    fun desired(now: Long = clock()): CubeCard {
        val e = ha.entities.value
        val z = zone()
        // The tick after a let-in / stop / snooze shows for a few seconds, then whatever applies.
        return if (now < doneUntil) CubeCard.Done else CubeLogic.decide(e, events, now, z, dismissed)
    }

    private fun publishCard(c: CubeCard) {
        val id = if (enabled) c.kind.id else "off"
        if (id != lastCardId) { lastCardId = id; _mqtt.tryEmit(MqttMsg(BarTopics.CUBE_CARD, id, retain = true)) }
    }

    /** Static cards carry no content; only these two change the layered package. */
    private data class LayeredContent(val idle: IdleView, val alert: CubeCard.AlertCard?)

    /** CubeRenderer only draws the first calendar event, so changes to a 2nd event must not upload. */
    private fun renderedIdle(v: IdleView): IdleView = v.copy(events = v.events.take(1))

    private fun normal(c: CubeCard): CubeCard = when (c) {
        is CubeCard.Washer -> CubeCard.Washer("")
        is CubeCard.AlertCard -> c.copy(key = "")
        else -> c
    }

    internal suspend fun reconcile() {
        val now = clock()
        val want = desired(now)
        publishCard(want)
        // Forget dismissals of alerts that are gone, so the next occurrence shows.
        dismissed.retainAll(cloud.baes.ultrabar.core.Alerts.active(ha.entities.value, now, zone()).map { it.key }.toSet())
        if (!enabled) { status(want, "off (${if (settings.value.demo) "demo mode" else if (!settings.value.cubeEnabled) "turned off in Settings" else "waiting for HA"})"); return }
        val serial = settings.value.cubeSerial
        if (serial.isBlank()) { status(want, "set cube serial in Settings"); return }
        val useLayers = transport.paired && settings.value.cubeLayers
        if (useLayers != layered) { layered = useLayers; uploadedContent = null }

        if (layered) {
            val idleView = renderedIdle((want as? CubeCard.Idle)?.view ?: CubeLogic.idle(ha.entities.value, events, now, zone()))
            val alert = (want as? CubeCard.AlertCard)?.let { normal(it) as CubeCard.AlertCard } ?: (uploadedContent as? LayeredContent)?.alert
            val content = LayeredContent(idleView, alert)
            val urgent = want is CubeCard.AlertCard || uploadedContent == null
            if (content != uploadedContent && mayUpload(now, urgent = urgent)) {
                val faces = linkedMapOf(
                    1 to render(CubeCard.Idle(idleView)),
                    2 to render(CubeCard.Door),
                    3 to render(CubeCard.Alarm),
                    4 to render(CubeCard.Washer("")),
                    5 to render(alert ?: CubeCard.AlertCard("", "All clear", "Nothing to see here", false)),
                    6 to render(CubeCard.Done),
                )
                if (upload(serial, CubePackage.build(faces, want.kind.layer), now)) {
                    uploadedContent = content
                    showAfterUpload(want, now)
                    assertAt = now + ASSERT_AFTER_MS
                }
                return
            }
            // Even when uploads are paused or backing off, still switch between already-uploaded
            // static layers (Door, Alarm, Washer, Done, Idle) via zero-upload property 9.
            if (uploadedContent != null) {
                if (shown?.kind != want.kind || (now >= assertAt && assertAt > 0)) {
                    assertAt = 0
                    if (transport.showLayer(serial, want.kind.layer, want.kind.widget)) {
                        decoder.mute(clock())
                        shown = want
                        status(want, "showing ${want.kind.id} (layer ${want.kind.layer})")
                    } else status(want, "layer switch failed (pair again in Settings?)")
                } else shown = want
            }
            return
        }

        // Single-card mode.
        val key = normal(want)
        if (key == uploadedContent) { shown = want; return }
        if (!mayUpload(now, urgent = want !is CubeCard.Idle)) return
        if (upload(serial, CubePackage.build(mapOf(1 to render(want)), 1), now)) {
            uploadedContent = key
            showAfterUpload(want, now)
        }
    }

    private fun showAfterUpload(c: CubeCard, now: Long) {
        previous = shown
        shown = c
        uploadSettlesAt = now + 2_500
    }

    private suspend fun mayUpload(now: Long, urgent: Boolean = true): Boolean {
        if (now < retryAt) return false
        if (now - lastUploadAt < MIN_GAP_MS) return false
        guard.boot(bootMin())
        val uid = transport.uid1000Requests()
        val why = guard.refuse(uid) ?: if (!urgent && reserveLow(uid)) "reserving last 5 uploads for alerts" else null
        if (why != null) {
            if (refusedLine != why) { refusedLine = why; note("cube uploads paused: $why") }
            status(shown ?: CubeCard.Done, "uploads paused: $why")
            return false
        }
        refusedLine = null
        return true
    }

    private fun reserveLow(uid1000: Int?): Boolean = when {
        uid1000 != null -> uid1000 >= guard.uidCap - 5
        else -> guard.count >= guard.budget - 5
    }

    private suspend fun upload(serial: String, pkg: ByteArray, now: Long): Boolean {
        lastUploadAt = now
        guard.counted() // failed attempts leak too
        val r = runCatching { transport.upload(serial, pkg) }.getOrElse { UploadReply(-998, it.javaClass.simpleName) }
        decoder.mute(clock())
        if (r.ok) {
            failures = 0; retryAt = 0
            status(desired(now), "uploaded ${pkg.size / 1024} KB, ${r.describe()}")
            return true
        }
        val wait = BACKOFF[failures.coerceAtMost(BACKOFF.size - 1)]
        failures++
        retryAt = now + wait
        note("cube upload failed: ${r.describe()}, retry in ${wait / 1000} s")
        status(desired(now), "upload failed: ${r.describe()}")
        return false
    }

    private fun status(want: CubeCard, line: String) {
        _status.value = CubeStatus(want.kind.id, shown?.kind?.id ?: "unknown", guard.count, line, transport.paired, recent.toList())
    }

    fun note(s: String) {
        log(s)
        recent.addLast(s.take(200))
        while (recent.size > 8) recent.removeFirst()
        _status.value = _status.value.copy(recent = recent.toList(), paired = transport.paired)
    }
}
