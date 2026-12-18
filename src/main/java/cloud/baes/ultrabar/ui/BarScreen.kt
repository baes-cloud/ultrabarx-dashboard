package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.em
import kotlin.math.abs
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Blinds
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.border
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
import cloud.baes.ultrabar.core.AlertAction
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import cloud.baes.ultrabar.core.E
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
import java.time.OffsetDateTime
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
                }
                .padding(horizontal = if (dark || ui.screenOff) 0.dp else 10.dp, vertical = if (dark || ui.screenOff) 0.dp else 8.dp),
        ) {
            if (ui.screenOff && !alarm) {
                ScreenOff(c)
            } else if (ui.screensaver && !alarm) {
                BarTheme(Night) { Screensaver(ents, ui, c, ha, now) }
            } else {
                Column(Modifier.fillMaxSize()) {
                    TopBar(ui.page, ents, conn, c, settings.voicePtt, vs, Modifier.fillMaxWidth().height(48.dp))
                    Spacer(Modifier.height(8.dp))
                    val withPlayer = ui.page == Page.MEDIA
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(2f).fillMaxHeight()) {
                            Box(Modifier.fillMaxSize()) {
                                when (ui.page) {
                                    Page.MEDIA -> MediaPage(ents, ui, c)
                                    Page.CLIMATE, Page.BLINDS -> ClimatePage(ents, ui, c)
                                    Page.LIGHTS -> LightsPage(ents, ui, c)
                                    Page.TV -> TvPage(ents, ui, c, settings)
                                    Page.APPS -> AppsPage(ents, settings.apps, apps, c, dayMode = !settings.nightOnly) { on -> onSaveSettings(settings.copy(nightOnly = !on)) }
                                }
                            }
                            // Overlays sit on the page ground, so nothing under them peeks round their corners.
                            val ov = Modifier.fillMaxSize().background(p.bg)
                            val urgentAlert = ui.alerts.firstOrNull { it.severity != Severity.INFO }
                            val infoAlert = ui.alerts.firstOrNull { it.severity == Severity.INFO }
                            when {
                                alarm -> AlarmPopup(ents, c, now, ov)
                                voiceShown -> VoiceCard(vs, c, ov)
                                urgentAlert != null -> AlertCard(urgentAlert, ui.alerts.size - 1, c, ha, now, ov)
                                // Volume dials: below alarm, voice and urgent alerts, above passive info alerts (e.g. laundry).
                                ui.volumeShown && ui.pickIndex == null && (ui.page == Page.MEDIA ||
                                    (ui.page == Page.TV && settings.tvVolumeTarget == cloud.baes.ultrabar.core.TvVolumeTarget.SONOS_CLUB)) ->
                                    VolumePopup(ents, ui, c, ov)
                                ui.lightPopup != null && ui.page == Page.LIGHTS -> LightPopup(ui.lightPopup!!, ents, ui, c, ov)
                                infoAlert != null -> AlertCard(infoAlert, ui.alerts.size - 1, c, ha, now, ov)
                            }
                            ui.toast?.let { Toast(it, Modifier.align(Alignment.TopCenter).padding(top = 6.dp)) }
                        }
                        if (withPlayer) NowPlaying(ents, ui, c, ha, Modifier.weight(1f).fillMaxHeight(), art = art)
                    }
                }
            }
        }
        ui.pin?.let { BarTheme(Night) { PinPad(it, c) } }
        if (ui.settingsOpen) BarTheme(Night) {
            SettingsScreen(settings, conn, statusLines, onSave = onSaveSettings, onClose = { c.openSettings(false) }, extras = settingsExtras)
        }
    }
}

private val Pill = RoundedCornerShape(50)

/** The tab icons: the same Material Rounded set as the tiles. */
private fun tabIcon(pg: Page): androidx.compose.ui.graphics.vector.ImageVector = when (pg) {
    Page.MEDIA -> Icons.Rounded.GraphicEq
    Page.CLIMATE, Page.BLINDS -> Icons.Rounded.Thermostat
    Page.LIGHTS -> Icons.Rounded.Lightbulb
    Page.TV -> Icons.Rounded.Tv
    Page.APPS -> Icons.Rounded.Apps
}

/** The four tabs, in the order the DotKey big pill steps through them. */
private val TABS = listOf(Page.MEDIA, Page.CLIMATE, Page.LIGHTS, Page.TV)

/**
 * The top row, split 2:1 like the page and now playing below it:
 *  - left: the four tabs as one Astrion segmented control (recessed track, the open tab filled
 *    `selected`), with live badges: lights on (yellow) and the aircon setpoint;
 *  - right, over the player: the BÆOHUB wordmark (Astrion's baeoWordmark, Syne 700 + 400,
 *    0.318 em) and the push-to-talk voice button. Tap the wordmark for the Apps page, hold it
 *    2 s for Settings. A rose dot before it means HA is offline.
 */
@Composable
private fun TopBar(page: Page, ents: EntityMap, conn: ConnState, c: Controller, mic: Boolean, vs: VoiceState, modifier: Modifier) {
    val p = LocalPalette.current
    val idx = TABS.indexOfFirst { it == page || (it == Page.CLIMATE && page == Page.BLINDS) }
    var last by remember { mutableIntStateOf(0) }
    if (idx >= 0) last = idx
    val pos by animateFloatAsState(last.toFloat(), tween(220, easing = FastOutSlowInEasing), label = "tab")
    val shown by animateFloatAsState(if (idx >= 0) 1f else 0f, tween(150), label = "tabShown")
    val litCount = remember(ents) { E.LAMPS.count { ents[it.light]?.isOn == true } }
    val hvacOn = ents[E.CLIMATE]?.state.let { it != null && it != "off" && it != "unavailable" }
    val hvacTemp = ents[E.CLIMATE]?.attrDouble("temperature")?.toInt()
    val track = if (p.night) Color(0xFF181C1F) else p.raised

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(Modifier.weight(2f).fillMaxHeight().clip(Round12).background(track).padding(4.dp)) {
            val slot = maxWidth / TABS.size
            Box(
                Modifier.offset { IntOffset((slot * pos).roundToPx(), 0) }
                    .width(slot).fillMaxHeight()
                    .graphicsLayer { alpha = shown }
                    .clip(Round10).background(p.selected),
            )
            Row(Modifier.fillMaxSize()) {
                TABS.forEachIndexed { i, pg ->
                    val near = ((1f - abs(pos - i)).coerceIn(0f, 1f)) * shown
                    val active = near > 0.5f
                    val fg = lerp(p.ink, p.onSelected, near)
                    val ic = lerp(p.mute, p.onSelected, near)
                    Row(
                        Modifier.weight(1f).fillMaxHeight().tap { c.selectPage(pg) },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(tabIcon(pg), null, Modifier.size(20.dp), tint = ic)
                        Spacer(Modifier.width(8.dp))
                        Txt(pg.label, T.label(17.sp, if (active) FontWeight.ExtraBold else FontWeight.SemiBold), fg, minSize = 13.sp)
                        when {
                            pg == Page.LIGHTS && litCount > 0 -> {
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier.height(22.dp).widthIn(min = 22.dp).clip(Pill).background(p.lightOn).padding(horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Txt("$litCount", T.reading(13.sp), p.onLightOn) }
                            }
                            pg == Page.CLIMATE && hvacOn && hvacTemp != null -> {
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier.height(22.dp).clip(Pill).background(if (active) p.onSelected.copy(alpha = 0.18f) else p.surface).padding(horizontal = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Txt("${hvacTemp}°", T.reading(12.sp), if (active) p.onSelected else p.ink) }
                            }
                        }
                    }
                }
            }
        }

        // Over the player: BÆOHUB + voice.
        Row(Modifier.weight(1f).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            val apps = page == Page.APPS
            val offline = conn == ConnState.DISCONNECTED || conn == ConnState.AUTH_FAILED || conn == ConnState.ERROR || conn == ConnState.NOT_CONFIGURED
            HoldArea(
                2_000L,
                onHeld = { c.requestSettings() },
                onTap = { c.selectPage(Page.APPS) },
                modifier = Modifier.weight(1f).fillMaxHeight().clip(Round12)
                    .background(if (apps) p.selected else Color.Transparent),
            ) {
                Row(
                    Modifier.align(Alignment.Center).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (offline) {
                        Icon(Icons.Rounded.CloudOff, null, Modifier.size(16.dp), tint = p.bad)
                        Spacer(Modifier.width(10.dp))
                    }
                    androidx.compose.foundation.text.BasicText(
                        baeoWordmark("BÆOHUB"),
                        style = T.wordmark(Wordmark.HEADER).copy(color = if (apps) p.onSelected else p.mute),
                        maxLines = 1,
                    )
                }
            }
            if (mic) {
                Spacer(Modifier.width(8.dp))
                val listening = vs.phase == VoicePhase.LISTENING
                val micBg by animateColorAsState(if (listening) p.blush else p.surface, tween(150), label = "micBg")
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(micBg)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown()
                                c.micDown()
                                waitForUpOrCancellation()
                                c.micUp()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    MicGlyph(if (listening) p.onBlush else p.ink, 22.dp)
                    if (vs.armed) Dot(p.accent, 6.dp, Modifier.align(Alignment.TopEnd).padding(6.dp))
                }
            }
        }
    }
}

/**
 * Wordmark sizes. Astrion's tracking is defined at 22 px (7 px = 0.318 em); the bar's header
 * nameplate uses that size, the screensaver signature the remote's 16 sp footer size.
 */
object Wordmark {
    val HEADER = 22.sp
    val SCREENSAVER = 16.sp
}

/** Fires [onHeld] after a press of [holdMs]; a fill shows progress, letting go cancels (and is [onTap] if given). */
@Composable
fun HoldArea(holdMs: Long, onHeld: () -> Unit, modifier: Modifier = Modifier, fill: Color = LocalPalette.current.mist, onTap: (() -> Unit)? = null, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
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
        Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).background(fill.copy(alpha = 0.7f))) }
        content()
    }
}

@Composable
private fun Toast(msg: String, modifier: Modifier) {
    val p = LocalPalette.current
    Box(modifier.clip(RoundedCornerShape(50)).background(p.ink).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Txt(msg, T.label(14.sp), p.bg)
    }
}

private fun localTime(ms: Long): String = Alerts.localTime(ms)

/** The Club knob's work alarm popup, moved to the bar: knob press / tap = snooze, hold = stop. */
@Composable
private fun AlarmPopup(e: EntityMap, c: Controller, now: Long, modifier: Modifier) {
    val p = LocalPalette.current
    val start = Alerts.parseTime(e[E.WORK_START]?.state)
    Row(
        modifier.clip(Round12).background(p.blush).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Txt(localTime(now), T.reading(52.sp), p.onBlush)
        Column(Modifier.weight(1f)) {
            Txt("Work alarm ringing", T.headline(20.sp), p.onBlush)
            Txt(start?.let { "Work starts ${localTime(it)} · tap or press snoozes, hold stops" } ?: "Tap or press snoozes, hold stops", T.body(13.sp), p.onBlush)
        }
        BigButton("Snooze", Modifier.widthIn(min = 120.dp).fillMaxHeight(0.56f)) { c.alarmSnooze() }
        HoldArea(
            holdMs = 1_200L,
            onHeld = { c.alarmStop() },
            fill = Color(0xFF8E1F31),
            modifier = Modifier.widthIn(min = 124.dp).fillMaxHeight(0.56f).clip(Round10).background(p.onBlush),
        ) {
            Column(Modifier.align(Alignment.Center).padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Txt("Stop", T.headline(18.sp), Color.White)
                Txt("hold", T.body(11.sp), Color(0xFFF3D6DB))
            }
        }
    }
}

@Composable
private fun BigButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    CenterBox(modifier.clip(Round10).background(p.onBlush).tap(onClick = onClick).padding(horizontal = 22.dp)) {
        Txt(label, T.headline(18.sp), Color.White)
    }
}

/**
 * Alerts overlay (VivoCube-aligned dark card with left severity stripe, fitted to the left 2/3
 * page area leaving Now Playing pinned): one card over the page, most urgent first ("· N more"
 * behind it). Doorbell cards show the intercom camera; non-camera alerts show a circular icon disc.
 */
@Composable
private fun AlertCard(a: Alert, more: Int, c: Controller, ha: HaApi, now: Long, modifier: Modifier) {
    val p = LocalPalette.current
    val style = when (a.severity) {
        Severity.ALARM -> AlertStyle(
            stripe = p.bad,
            wash = p.bad.copy(alpha = 0.14f),
            discBg = p.bad.copy(alpha = 0.18f),
            discFg = p.bad,
            eyebrow = when (a.id) {
                "leak" -> "ALERT · LEAK"
                "intruder" -> "ALERT · INTRUDER"
                "jammed" -> "ALERT · LOCK"
                else -> "ALERT"
            },
            eyebrowFg = p.bad,
            btnBg = p.bad,
            btnFg = if (p.night) Color(0xFF3A1019) else Color.White,
        )
        Severity.WARNING -> AlertStyle(
            stripe = p.blush,
            wash = p.blush.copy(alpha = 0.14f),
            discBg = p.blush,
            discFg = p.onBlush,
            eyebrow = if (a.id == "door") "SECURITY" else "NOTICE",
            eyebrowFg = p.rose,
            btnBg = p.blush,
            btnFg = p.onBlush,
        )
        Severity.INFO -> AlertStyle(
            stripe = p.accent,
            wash = p.accent.copy(alpha = 0.12f),
            discBg = p.raised,
            discFg = p.accent,
            eyebrow = if (a.id == "washer") "LAUNDRY" else "INFO",
            eyebrowFg = p.accent,
            btnBg = p.accent,
            btnFg = p.onAccent,
        )
    }
    var cam by remember(a.key) { mutableIntStateOf(0) }
    Row(
        modifier
            .clip(Round16)
            .background(p.surface)
            .background(Brush.horizontalGradient(0f to style.wash, 0.45f to Color.Transparent)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left severity accent stripe matching VivoCube cards.
        Box(Modifier.width(6.dp).fillMaxHeight().background(style.stripe))
        Row(
            Modifier.weight(1f).fillMaxHeight().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (a.cameras.isNotEmpty()) {
                val entity = a.cameras[cam % a.cameras.size]
                Box(Modifier.fillMaxHeight().aspectRatio(4f / 3f).clip(Round12).tap { cam++ }) {
                    CameraView(entity, ha, Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(Pill).background(Color(0xB8121E24)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Txt(if (entity == E.DOORBELL_CAMERA) "Entrance · tap for front door" else "Front door · tap for entrance", T.body(11.sp), Color.White)
                    }
                }
            } else {
                val icon = when (a.id) {
                    "leak" -> Icons.Rounded.WaterDrop
                    "washer" -> Icons.Rounded.LocalLaundryService
                    "door" -> Icons.Rounded.LockOpen
                    "intruder", "jammed" -> Icons.Rounded.Warning
                    else -> Icons.Rounded.NotificationsActive
                }
                Box(
                    Modifier.size(54.dp).clip(CircleShape).background(style.discBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, Modifier.size(28.dp), tint = style.discFg)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(style.eyebrow, T.label(11.sp, FontWeight.ExtraBold).copy(letterSpacing = 0.14.em), style.eyebrowFg)
                Txt(a.title, T.headline(22.sp), p.ink, minSize = 17.sp)
                Txt(a.message + if (more > 0) " · $more more" else "", T.body(14.sp), p.mute, maxLines = 2)
            }
            a.actions.forEach { act ->
                when {
                    act.holdMs > 0 -> {
                        HoldArea(
                            act.holdMs,
                            onHeld = { c.runAlertAction(a, act) },
                            modifier = Modifier.height(50.dp).widthIn(min = 126.dp).clip(Pill).background(style.btnBg),
                            fill = p.accent,
                        ) {
                            Column(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Txt(act.label, T.label(15.sp, FontWeight.Bold), style.btnFg)
                                Txt("hold", T.body(11.sp), style.btnFg.copy(alpha = 0.82f))
                            }
                        }
                    }
                    act.secondary -> {
                        CenterBox(
                            Modifier.height(50.dp).clip(Pill)
                                .background(p.raised)
                                .tap { c.runAlertAction(a, act) }
                                .padding(horizontal = 16.dp),
                        ) {
                            Txt(act.label, T.label(14.sp, FontWeight.SemiBold), p.ink)
                        }
                    }
                    else -> {
                        CenterBox(
                            Modifier.height(50.dp).widthIn(min = 112.dp).clip(Pill)
                                .background(style.btnBg)
                                .tap { c.runAlertAction(a, act) }
                                .padding(horizontal = 18.dp),
                        ) {
                            Txt(act.label, T.label(15.sp, FontWeight.ExtraBold), style.btnFg)
                        }
                    }
                }
            }
            CenterBox(
                Modifier.height(50.dp).widthIn(min = 100.dp).clip(Pill)
                    .background(p.raised)
                    .tap { c.dismissAlert(a) }
                    .padding(horizontal = 18.dp),
            ) {
                Txt(if (a.snoozeMs != null) "Later" else "Dismiss", T.label(15.sp, FontWeight.SemiBold), p.ink)
            }
        }
    }
}

private data class AlertStyle(
    val stripe: Color,
    val wash: Color,
    val discBg: Color,
    val discFg: Color,
    val eyebrow: String,
    val eyebrowFg: Color,
    val btnBg: Color,
    val btnFg: Color,
)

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
private fun VoiceCard(v: VoiceState, c: Controller, modifier: Modifier) {
    val p = LocalPalette.current
    val err = v.phase == VoicePhase.ERROR
    Row(
        modifier.clip(Round16).background(p.surface)
            .tap { c.voiceDismiss() }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(62.dp).clip(CircleShape).background(if (v.phase == VoicePhase.LISTENING) p.blush else p.raised), contentAlignment = Alignment.Center) {
            MicGlyph(if (v.phase == VoicePhase.LISTENING) p.onBlush else p.ink, 28.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt(when (v.phase) {
                VoicePhase.STARTING -> "Starting Piks…"
                VoicePhase.LISTENING -> if (v.fromWakeWord) "Listening…" else "Listening… let go when you're done"
                VoicePhase.PROCESSING -> "Thinking…"
                VoicePhase.SPEAKING, VoicePhase.DONE -> v.reply.ifBlank { "Done" }
                VoicePhase.ERROR -> v.error ?: "Voice didn't work"
                VoicePhase.IDLE -> ""
            }, T.headline(20.sp), if (err) p.bad else p.ink, maxLines = 2)
            if (v.transcript.isNotBlank()) Txt("“${v.transcript}”", T.body(14.sp), p.mute, maxLines = 2)
            if (v.phase == VoicePhase.LISTENING) {
                Box(Modifier.fillMaxWidth(0.6f).height(6.dp).clip(Pill).background(p.raised)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(v.level.coerceIn(0.02f, 1f)).background(p.accent))
                }
            }
        }
        Txt("tap to close", T.body(12.sp), p.mute)
    }
}

/** PIN pad in front of Settings: set on first use, then asked every time. */
@Composable
private fun PinPad(pin: PinPrompt, c: Controller) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.bg).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(when (pin.mode) {
                PinMode.SET -> "Choose a Settings PIN (4 to 8 digits)"
                PinMode.CONFIRM -> "Same PIN again"
                PinMode.ENTER -> "Settings PIN"
            }, T.headline(20.sp), p.ink, Modifier.padding(start = 6.dp))
            Txt("●".repeat(pin.entered.length).ifEmpty { " " }, T.reading(26.sp), p.accent)
            Txt(pin.message ?: "", T.body(14.sp), p.rose, Modifier.weight(1f))
            CenterBox(Modifier.width(106.dp).fillMaxHeight().clip(Pill).background(p.raised).tap { c.pinCancel() }) {
                Txt("Cancel", T.label(15.sp, FontWeight.Bold), p.ink)
            }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            "1234567890".forEach { d ->
                CenterBox(Modifier.weight(1f).fillMaxHeight().clip(Round14).background(p.surface).tap { c.pinDigit(d) }) {
                    Txt(d.toString(), T.reading(34.sp), p.ink)
                }
            }
            CenterBox(Modifier.weight(1.2f).fillMaxHeight().clip(Round14).background(p.raised).tap { c.pinBackspace() }) { Txt("Delete", T.label(16.sp), p.ink) }
            CenterBox(Modifier.weight(1.2f).fillMaxHeight().clip(Round14).background(p.accent).tap { c.pinSubmit() }) { Txt("OK", T.headline(20.sp), p.onAccent) }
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
