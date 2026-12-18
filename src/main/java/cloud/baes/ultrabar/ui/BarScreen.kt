package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.em
import kotlin.math.abs
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.Alert
import cloud.baes.ultrabar.core.Alerts
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.PinMode
import cloud.baes.ultrabar.core.PinPrompt
import cloud.baes.ultrabar.voice.VoicePhase
import cloud.baes.ultrabar.voice.VoiceState
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.HouseLine
import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.core.Severity
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.core.fmtTemp
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.EntityMap
import cloud.baes.ultrabar.ha.HaApi
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * v1.2.0 layout (Bae, 2026-12-18): one tab row (Media, Climate, Lights, TV) over the left
 * two-thirds, and above the now-playing column the BÆOHUB wordmark (tap = Apps, hold 2 s =
 * Settings) with the voice button. Now playing only shows on Media; Climate (with the blinds),
 * Lights and TV use the full width. Colours follow binary_sensor.baeo_night (Sea glass Day /
 * Night) unless Settings pins Night. A swipe in from the left edge is "back" ([Controller.back]).
 * Overlays on the page area, most important first: work alarm, voice, alert card, volume dials,
 * light popup.
 */
@Composable
fun BarScreen(
    c: Controller,
    ha: HaApi,
    settings: Settings,
    apps: AppsGateway,
    statusLines: List<String>,
    onSaveSettings: (Settings) -> Unit,
    fixedNowMs: Long? = null,
    voice: StateFlow<VoiceState>? = null,
    settingsExtras: SettingsExtras = SettingsExtras(),
) {
    val ui by c.state.collectAsState()
    val ents by ha.entities.collectAsState()
    val conn by ha.connection.collectAsState()
    val vs = voice?.collectAsState()?.value ?: VoiceState()
    val alarm = ents[E.ALARM_RINGING]?.isOn == true
    var now by remember { mutableLongStateOf(fixedNowMs ?: System.currentTimeMillis()) }
    LaunchedEffect(fixedNowMs) { if (fixedNowMs == null) while (true) { delay(5_000); now = System.currentTimeMillis() } }
    val voiceShown = vs.phase != VoicePhase.IDLE && !vs.armed && !vs.sttOnly
    c.voiceShownForBack = voiceShown

    BarTheme(paletteFor(ents[E.NIGHT]?.isOn == true, settings.nightOnly)) {
        val p = LocalPalette.current
        val art = rememberArt(playerArtPath(E.shownPlayer(ents)), ha)
        val dark = ui.screensaver && !alarm
        val bgColor by animateColorAsState(p.bg, tween(600), label = "bg")
        val edgeStart = with(androidx.compose.ui.platform.LocalDensity.current) { Controller.EDGE_START_DP.dp.toPx() }
        val edgeTravel = with(androidx.compose.ui.platform.LocalDensity.current) { Controller.EDGE_TRAVEL_DP.dp.toPx() }
        Box(
            Modifier.fillMaxSize()
                .drawBehind {
                    when {
                        ui.screenOff -> drawRect(Color.Black)
                        dark -> drawRect(Color(0xFF080A0C))
                        else -> drawRect(bgColor)
                    }
                }
                // Every touch restarts the screensaver clock (seen, not consumed).
                // While the screensaver shows, its own full-screen catcher takes the touch instead.
                .pointerInput(ui.screensaver) {
                    if (!ui.screensaver) awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); c.touch() }
                }
                // Left-edge swipe = back. Watched on the Initial pass so a slider or row under the
                // finger can't swallow it; only once it has travelled far enough is it consumed.
                .pointerInput(ui.screensaver, ui.screenOff) {
                    if (ui.screensaver || ui.screenOff) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (down.position.x > edgeStart) return@awaitEachGesture
                        var fired = false
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val dx = ch.position.x - down.position.x
                            val dy = abs(ch.position.y - down.position.y)
                            if (fired) { ch.consume(); continue }
                            if (dx > edgeTravel && dx > dy * 1.5f) { fired = true; ch.consume(); c.back() }
                        }
                    }
                },
        ) {
            if (ui.screenOff && !alarm) {
                ScreenOff(c)
            } else if (ui.screensaver && !alarm) {
                BarTheme(Night) { Screensaver(ents, ui, c, ha, now) }
            } else {
                // Everything below is placed on the canvas with Modifier.at.
                Header(ui.page, ents, c, settings.voicePtt, vs)
                val house = remember(ents, conn, now) { HouseLine.items(ents, conn, now) }
                HouseLineView(house, ui.toast, live = fixedNowMs == null, modifier = Modifier.at(1036, 12, 308, 44))
                when (ui.page) {
                    Page.MEDIA -> MediaPage(ents, ui, c)
                    Page.CLIMATE, Page.BLINDS -> ClimatePage(ents, ui, c)
                    Page.LIGHTS -> LightsPage(ents, ui, c)
                    Page.TV -> TvPage(ents, ui, c, settings)
                    Page.APPS -> AppsPage(ents, settings.apps, apps, c, dayMode = !settings.nightOnly) { on -> onSaveSettings(settings.copy(nightOnly = !on)) }
                }
                val withPlayer = ui.page == Page.MEDIA
                val urgentAlert = ui.alerts.firstOrNull { it.severity != Severity.INFO }
                val infoAlert = ui.alerts.firstOrNull { it.severity == Severity.INFO }
                // Most urgent first; volume dials sit below alarm, voice and urgent alerts, above passive ones (e.g. laundry).
                val overlay: (@Composable () -> Unit)? = when {
                    alarm -> ({ AlarmPopup(ents, c, now, withPlayer) })
                    voiceShown -> ({ VoiceCard(vs, c, withPlayer) })
                    urgentAlert != null -> ({ AlertCard(urgentAlert, ui.alerts.size - 1, c, ha, withPlayer) })
                    ui.volumeShown && ui.pickIndex == null && (withPlayer ||
                        (ui.page == Page.TV && settings.tvVolumeTarget == cloud.baes.ultrabar.core.TvVolumeTarget.SONOS_CLUB)) -> ({ VolumePopup(ents, ui, c) })
                    ui.queueShown && withPlayer -> ({ UpNextPanel(ents, ui, c) })
                    ui.lightPopup != null && ui.page == Page.LIGHTS -> ({ LightPopup(ui.lightPopup!!, ents, ui, c) })
                    infoAlert != null -> ({ AlertCard(infoAlert, ui.alerts.size - 1, c, ha, withPlayer) })
                    else -> null
                }
                if (overlay != null) {
                    // Covers the page and catches stray taps, so nothing underneath shows or reacts.
                    Box(Modifier.at(0, 60, if (withPlayer) 844 else 1424, 220).background(p.bg).pointerInput(Unit) {})
                    overlay()
                }
                if (withPlayer) NowPlaying(ents, ui, c, ha, art = art)
            }
        }
        ui.pin?.let { BarTheme(Night) { PinPad(it, c) } }
        if (ui.settingsOpen) BarTheme(Night) {
            SettingsScreen(settings, conn, statusLines, onSave = onSaveSettings, onClose = { c.openSettings(false) }, extras = settingsExtras)
        }
    }
}

private val Pill = RoundedCornerShape(50)

private fun tabIcon(pg: Page): ImageVector = when (pg) {
    Page.MEDIA -> BarIcons.media
    Page.CLIMATE, Page.BLINDS -> BarIcons.thermometer
    Page.LIGHTS -> BarIcons.bulb
    Page.TV, Page.APPS -> BarIcons.screen
}

/** The four tabs, in the order the DotKey big pill steps through them. */
private val TABS = listOf(Page.MEDIA, Page.CLIMATE, Page.LIGHTS, Page.TV)

/**
 * The top row: four tab keys (the open one pressed in), with the inside temperature and the number
 * of lights on; then the BÆOHUB wordmark over the right-hand column (tap = Hub, hold 2 s =
 * Settings), the house status line ([HouseLineView]) and the push-to-talk button.
 */
@Composable
private fun Header(page: Page, ents: EntityMap, c: Controller, mic: Boolean, vs: VoiceState) {
    val p = LocalPalette.current
    val litCount = remember(ents) { E.LAMPS.count { ents[it.light]?.isOn == true } }
    val inside = ents[E.CLIMATE]?.attrDouble("current_temperature")
    TABS.forEachIndexed { i, pg ->
        val open = pg == page || (pg == Page.CLIMATE && page == Page.BLINDS)
        val shape = when (i) {
            0 -> RoundedCornerShape(12.dp, 4.dp, 4.dp, 12.dp)
            TABS.lastIndex -> RoundedCornerShape(4.dp, 12.dp, 12.dp, 4.dp)
            else -> RoundedCornerShape(4.dp)
        }
        Row(
            Modifier.at(24 + 200 * i, 12, 196, 44).then(if (open) Modifier.navDug(p, shape) else Modifier.clip(shape).background(p.raised)).tap { c.selectPage(pg) },
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarIcon(tabIcon(pg), 20, if (open) p.onSelected else p.mute)
            Txt(pg.label, T.name(open), if (open) p.onSelected else p.ink)
            if (pg == Page.CLIMATE && inside != null) Txt(fmtTemp(inside), T.small(FontWeight.SemiBold), if (open) p.onSelected else p.mute)
            if (pg == Page.LIGHTS && litCount > 0) Box(Modifier.size(20.dp).clip(CircleShape).background(p.lightOn), contentAlignment = Alignment.Center) {
                Txt("$litCount", T.small(FontWeight.ExtraBold).copy(fontSize = 13.sp), p.onLightOn)
            }
        }
    }

    val hub = page == Page.APPS
    HoldArea(
        2_000L,
        onHeld = { c.requestSettings() },
        onTap = { c.selectPage(Page.APPS) },
        modifier = Modifier.at(852, 12, 168, 44).then(if (hub) Modifier.navDug(p, Round12) else Modifier.clip(Round12)),
    ) {
        Row(Modifier.align(Alignment.CenterStart).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.text.BasicText(
                baeoWordmark("BÆOHUB"), style = T.wordmark(Wordmark.HEADER).copy(letterSpacing = 0.3.em, color = if (hub) p.onSelected else p.mute), maxLines = 1,
            )
        }
    }
    if (mic) {
        val listening = vs.phase == VoicePhase.LISTENING
        val micBg by animateColorAsState(if (listening) p.blush else p.raised, tween(150), label = "micBg")
        Box(
            Modifier.at(1356, 12, 44, 44).clip(CircleShape).background(micBg).pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    c.micDown()
                    waitForUpOrCancellation()
                    c.micUp()
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            MicGlyph(if (listening) p.onBlush else p.ink)
            if (vs.armed) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(6.dp).clip(CircleShape).background(p.accent))
        }
    }
}

/**
 * Wordmark sizes. Astrion's tracking is defined at 22 px (7 px = 0.318 em); the bar's header
 * nameplate uses that size, the screensaver signature the remote's 16 sp footer size.
 */
object Wordmark {
    val HEADER = 20.sp
    val SCREENSAVER = 16.sp
}

/** Fires [onHeld] after a press of [holdMs]; a fill shows progress, letting go cancels (and is [onTap] if given). */
@Composable
fun HoldArea(holdMs: Long, onHeld: () -> Unit, modifier: Modifier = Modifier, fill: Color = LocalPalette.current.accent, onTap: (() -> Unit)? = null, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val fire = rememberUpdatedState(onHeld)
    val tapped = rememberUpdatedState(onTap)
    Box(
        modifier.pointerInput(holdMs) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val job = scope.launch {
                    progress.snapTo(0f)
                    progress.animateTo(1f, tween(holdMs.toInt(), easing = LinearEasing))
                    fire.value()
                }
                val up = waitForUpOrCancellation()
                val early = !job.isCompleted
                job.cancel()
                scope.launch { progress.snapTo(0f) }
                if (early && up != null) tapped.value?.invoke()
            }
        },
    ) {
        Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).background(fill.copy(alpha = 0.35f))) }
        content()
    }
}

private fun localTime(ms: Long): String = Alerts.localTime(ms)

/** The panel every alert sits in: beside the player on Media, the full width elsewhere. */
@Composable
private fun AlertPlate(withPlayer: Boolean) = Plate(Modifier.at(24, 76, if (withPlayer) 796 else 1376, 192))

/** An alert's button: a pill, filled for the main one. [holdMs] > 0 = press and hold. */
@Composable
private fun AlertButton(label: String, bg: Color, fg: Color, icon: ImageVector? = null, holdMs: Long = 0, onClick: () -> Unit) {
    val m = Modifier.height(48.dp).widthIn(min = 116.dp).clip(Pill).background(bg)
    if (holdMs > 0) HoldArea(holdMs, onHeld = onClick, modifier = m) { IconLabel(label, icon, Modifier.align(Alignment.Center).padding(horizontal = 24.dp), fg, chosen = true) }
    else Box(m.tap(onClick = onClick), contentAlignment = Alignment.Center) { IconLabel(label, icon, Modifier.padding(horizontal = 24.dp), fg, chosen = true) }
}

/** The Club knob's work alarm popup, moved to the bar: knob press / tap = snooze, hold = stop. */
@Composable
private fun AlarmPopup(e: EntityMap, c: Controller, now: Long, withPlayer: Boolean) {
    val p = LocalPalette.current
    val start = Alerts.parseTime(e[E.WORK_START]?.state)
    AlertPlate(withPlayer)
    Eyebrow("Work alarm", Modifier.at(40, 92), color = p.rose)
    Row(Modifier.at(40, 120), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Txt(localTime(now), T.number(), p.ink)
        if (start != null) Txt("Work starts ${localTime(start)}", T.name(), p.mute, Modifier.padding(bottom = 7.dp))
    }
    Row(Modifier.at(40, 204), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        AlertButton("Snooze", p.blush, p.onBlush) { c.alarmSnooze() }
        AlertButton("Hold to stop", p.raised, p.ink, holdMs = 1_200L) { c.alarmStop() }
    }
}

/**
 * One alert over the page, most urgent first ("· N more" behind it). The doorbell shows the
 * intercom camera (tap to swap); the rest show an icon. Colour says how bad: accent for news,
 * blush for a nudge, red for leaks, intruders and a jammed lock.
 */
@Composable
private fun AlertCard(a: Alert, more: Int, c: Controller, ha: HaApi, withPlayer: Boolean) {
    val p = LocalPalette.current
    val (tone, fill, onFill) = when (a.severity) {
        Severity.ALARM -> Triple(p.bad, p.bad, if (p.night) Color(0xFF3A1019) else Color.White)
        Severity.WARNING -> Triple(p.rose, p.blush, p.onBlush)
        Severity.INFO -> Triple(p.accent, p.accent, p.onAccent)
    }
    val section = when (a.id) {
        "leak" -> "Leak"
        "intruder" -> "Intruder"
        "jammed" -> "Lock"
        "door" -> "Front door"
        "washer" -> "Laundry"
        else -> if (a.cameras.isNotEmpty()) "Doorbell" else "Notice"
    }
    AlertPlate(withPlayer)
    var cam by remember(a.key) { mutableIntStateOf(0) }
    val x = if (a.cameras.isNotEmpty()) 356 else 112
    if (a.cameras.isNotEmpty()) {
        val entity = a.cameras[cam % a.cameras.size]
        Box(Modifier.at(40, 92, 284, 160).clip(Round8).tap { cam++ }) {
            CameraView(entity, ha, Modifier.fillMaxSize())
            Row(
                Modifier.align(Alignment.BottomStart).padding(8.dp).height(34.dp).clip(Pill).background(Color(0xB80C0F11)).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BarIcon(BarIcons.swap, 14, Color(0xFFEDF2EF))
                Txt(if (entity == E.DOORBELL_CAMERA) "Entrance" else "Front door", T.small(FontWeight.SemiBold), Color(0xFFEDF2EF))
            }
        }
    } else Box(Modifier.at(40, 92, 48, 48).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
        BarIcon(when (a.id) {
            "leak" -> BarIcons.dry
            "washer" -> BarIcons.washer
            "door" -> BarIcons.unlock
            "intruder", "jammed" -> BarIcons.warning
            else -> BarIcons.bell
        }, 26, onFill)
    }
    val w = (if (withPlayer) 804 else 1384) - x
    Eyebrow(section, Modifier.at(x, 92), color = tone)
    Txt(a.title, T.title(), p.ink, Modifier.at(x, 112, w, 28), minSize = 17.sp)
    Txt(a.message + if (more > 0) " · $more more" else "", T.small(), p.mute, Modifier.at(x, 144, w, 40), maxLines = 2)
    Row(Modifier.at(x, 204), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        a.actions.forEach { act ->
            val hold = act.holdMs > 0
            AlertButton(
                if (hold) "Hold to " + act.label.replaceFirstChar { it.lowercase() } else act.label,
                if (act.secondary) p.raised else fill, if (act.secondary) p.ink else onFill,
                icon = if (hold) BarIcons.unlock else null, holdMs = act.holdMs,
            ) { c.runAlertAction(a, act) }
        }
        AlertButton(if (a.snoozeMs != null) "Later" else "Dismiss", p.raised, p.ink) { c.dismissAlert(a) }
    }
}

/** An HA camera snapshot, refreshed every 2 s while shown. Placeholder offline / in the demo. */
@Composable
fun CameraView(entity: String, ha: HaApi, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    var bmp by remember(entity) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(entity) {
        while (true) {
            val b = withContext(kotlinx.coroutines.Dispatchers.IO) {
                ha.fetchBytes("/api/camera_proxy/$entity")?.let { bytes ->
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }
            if (b != null) bmp = b
            delay(2_000)
        }
    }
    val b = bmp
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(p.harbour), contentAlignment = Alignment.Center) { Txt("camera", T.body(12.sp), Color.White) }
}

/** Assist push-to-talk / wake word: what it heard and what it said. Tap to close. */
@Composable
private fun VoiceCard(v: VoiceState, c: Controller, withPlayer: Boolean) {
    val p = LocalPalette.current
    val listening = v.phase == VoicePhase.LISTENING
    val w = (if (withPlayer) 804 else 1384) - 112
    Plate(Modifier.at(24, 76, if (withPlayer) 796 else 1376, 192).clip(Round16).tap { c.voiceDismiss() })
    Box(Modifier.at(40, 92, 48, 48).clip(CircleShape).background(if (listening) p.blush else p.raised), contentAlignment = Alignment.Center) {
        MicGlyph(if (listening) p.onBlush else p.ink, 26.dp)
    }
    Eyebrow("Piks", Modifier.at(112, 92), color = p.accent)
    Column(Modifier.at(112, 112, w, 140), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(when (v.phase) {
            VoicePhase.STARTING -> "Starting Piks…"
            VoicePhase.LISTENING -> if (v.fromWakeWord) "Listening…" else "Listening… let go when you're done"
            VoicePhase.PROCESSING -> "Thinking…"
            VoicePhase.SPEAKING, VoicePhase.DONE -> v.reply.ifBlank { "Done" }
            VoicePhase.ERROR -> v.error ?: "Voice didn't work"
            VoicePhase.IDLE -> ""
        }, T.title(), if (v.phase == VoicePhase.ERROR) p.bad else p.ink, maxLines = 3)
        if (v.transcript.isNotBlank()) Txt("“${v.transcript}”", T.small(), p.mute, maxLines = 2)
        if (listening) Box(Modifier.fillMaxWidth(0.6f).height(6.dp).clip(Pill).background(p.ringTrack)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(v.level.coerceIn(0.02f, 1f)).background(p.accent))
        }
    }
}

/** PIN pad in front of Settings: set on first use, then asked every time. */
@Composable
private fun PinPad(pin: PinPrompt, c: Controller) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxSize().background(p.bg).pointerInput(Unit) {}) {
        Row(Modifier.at(24, 12, 1240, 44), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Txt(when (pin.mode) {
                PinMode.SET -> "Choose a Settings PIN (4 to 8 digits)"
                PinMode.CONFIRM -> "Same PIN again"
                PinMode.ENTER -> "Settings PIN"
            }, T.title(), p.ink)
            repeat(pin.entered.length) { Box(Modifier.size(10.dp).clip(CircleShape).background(p.accent)) }
            Txt(pin.message ?: "", T.small(), p.rose)
        }
        PillKey("Cancel", modifier = Modifier.at(1292, 12, 108, 44)) { c.pinCancel() }
        Row(Modifier.at(24, 76, 1376, 192), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            "1234567890".forEach { d ->
                CenterBox(Modifier.weight(1f).fillMaxHeight().clip(Round12).background(p.raised).tap { c.pinDigit(d) }) { Txt(d.toString(), T.number(40), p.ink) }
            }
            CenterBox(Modifier.weight(1.2f).fillMaxHeight().clip(Round12).background(p.grey).tap { c.pinBackspace() }) { Txt("Delete", T.name(), p.ink) }
            CenterBox(Modifier.weight(1.2f).fillMaxHeight().clip(Round12).background(p.accent).tap { c.pinSubmit() }) { Txt("OK", T.title(), p.onAccent) }
        }
    }
}

/** Screen off (SenseCube double tap): plain black; the waking touch does nothing else. */
@Composable
private fun ScreenOff(c: Controller) {
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume(); c.wake() }
    })
}

/**
 * Ambient OLED night clock (echoing Pixel StandBy & Bæo blush aesthetic): pure #080A0C black,
 * warm blush Manrope 300 clock, subtle BÆO HUB signature, date + status line, and Now Playing
 * with a slim blush progress hairline. A full-screen catcher absorbs the waking touch.
 */
@Composable
private fun Screensaver(e: EntityMap, ui: UiState, c: Controller, ha: HaApi, now: Long) {
    val p = LocalPalette.current
    val out = e[E.WEATHER]?.attrDouble("temperature")
    val door = when (e[E.LOCK]?.state) { "locked" -> "door locked"; "unlocked" -> "door unlocked"; "jammed" -> "lock jammed"; else -> null }
    val washer = if (e[E.WASHER_DONE]?.isOn == true) "washing's done" else null
    val status = listOfNotNull(out?.let { "${fmtTemp(it)} outside" }, door, washer).joinToString(" · ")
    val date = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
    val mp = E.shownPlayer(e)
    val playing = mp?.state == "playing" || mp?.state == "paused"
    val video = E.isVideo(mp)
    val blushDate = Color(0xFFD2ABA5)
    val blushMute = Color(0xFFA28581)
    Box(Modifier.fillMaxSize().background(Color(0xFF080A0C))) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(30.dp),
        ) {
            Txt(localTime(now), T.clock(142.sp), p.blush)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt(date, T.headline(22.sp), blushDate)
                if (status.isNotEmpty()) Txt(status, T.body(16.sp), if (door == "door unlocked" || door == "lock jammed") p.rose else blushMute)
            }
            if (playing) {
                val tvInput = isTvAudioInput(mp)
                val art = rememberArt(playerArtPath(mp), ha)
                val artMod = Modifier.fillMaxHeight().aspectRatio(if (video) 2f / 3f else 1f)
                val dur = mp.attrDouble("media_duration")
                val pos = mp.attrDouble("media_position")
                val frac = if (dur != null && dur > 0 && pos != null) (pos / dur).toFloat().coerceIn(0f, 1f) else null
                Row(
                    Modifier.fillMaxHeight(0.84f).widthIn(max = 560.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (art == null && (video || tvInput)) VideoFallbackPoster(isTvInput = tvInput, modifier = artMod)
                    else ArtTile(art, artMod, mp.attrString("media_title") ?: "Club")
                    Column(Modifier.widthIn(min = 180.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Txt(mp.attrString("media_title") ?: "", T.headline(23.sp), p.blush, maxLines = 2)
                        Txt((if (video) videoSubtitle(mp) else mp.attrString("media_artist")) ?: "", T.body(16.sp), blushMute)
                        if (frac != null) {
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.fillMaxWidth().height(2.dp).clip(Pill).background(Color(0xFF282022))) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(p.blush.copy(alpha = 0.85f)))
                            }
                        }
                    }
                }
            }
        }
        // Subtle BÆOHUB signature bottom-left, the Astrion wordmark.
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 38.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            androidx.compose.foundation.text.BasicText(
                baeoWordmark("BÆOHUB"),
                style = T.wordmark(Wordmark.SCREENSAVER).copy(color = blushMute.copy(alpha = 0.6f)),
                maxLines = 1,
            )
        }
        // Catches the waking touch so it doesn't also press something underneath.
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume(); c.wake() }
        })
    }
}
