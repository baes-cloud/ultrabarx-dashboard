package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * Layout 2A (mockups/options.html): full-width tabs on top, the page in the left two-thirds,
 * now playing pinned in the right third. The Apps tab is our own tile page (layout 2C).
 * Overlays on the page area, most important first: work alarm, voice, alert card, volume dials.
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

    // Dark only (Bae, 2026-12-11): always Sea glass Night. binary_sensor.baeo_night still
    // drives the screensaver delay and the backlight dimming, just not the colours.
    BarTheme(Night) {
        val p = LocalPalette.current
        // B12: the colour field behind everything, tinted by the art playing (Backdrop). Crossfades
        // when the tint changes; drawn in the draw phase only, so a fade recomposes nothing.
        val art = rememberArt(playerArtPath(E.shownPlayer(ents)), ha)
        val field = remember(art?.tint) { Backdrop.bitmap(art?.tint ?: Backdrop.DEFAULT_TINT) }
        val holder = remember { BackdropHolder().also { it.image = field } }
        var prevField by remember { mutableStateOf<ImageBitmap?>(null) }
        val fade = remember { Animatable(1f) }
        LaunchedEffect(field) {
            val old = holder.image
            holder.image = field
            if (old != null && old !== field) {
                prevField = old
                fade.snapTo(0f); fade.animateTo(1f, tween(900)); prevField = null
            }
        }
        val dark = ui.screensaver && !alarm
        CompositionLocalProvider(LocalBackdrop provides holder) {
        Box(
            Modifier.fillMaxSize()
                .onSizeChanged { holder.rootSize = it }
                .drawBehind {
                    val sz = IntSize(size.width.toInt(), size.height.toInt())
                    if (ui.screenOff) { drawRect(Color.Black); return@drawBehind }
                    prevField?.let { drawField(it, IntOffset.Zero, sz) }
                    holder.image?.let { drawField(it, IntOffset.Zero, sz, alpha = if (prevField != null) fade.value else 1f) }
                    // The screensaver stays dark: the field only as a hint under graphite.
                    if (dark) drawRect(Color(0xDB171B1E))
                }
                // Every touch restarts the screensaver clock (seen, not consumed).
                // While the screensaver shows, its own full-screen catcher takes the touch instead.
                .pointerInput(ui.screensaver) {
                    if (!ui.screensaver) awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); c.touch() }
                }
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp, top = if (ui.screenOff || ui.screensaver) 8.dp else 0.dp),
        ) {
            if (ui.screenOff && !alarm) {
                ScreenOff(c)
            } else if (ui.screensaver && !alarm) {
                Screensaver(ents, ui, c, ha, now)
            } else {
                Column(Modifier.fillMaxSize()) {
                    TabBar(ui.page, conn, c, settings.voicePtt, vs, Modifier.fillMaxWidth().height(50.dp))
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(2f).fillMaxHeight()) {
                            // No panel since B12: the page's tiles sit straight on the colour field.
                            Box(Modifier.fillMaxSize()) {
                                when (ui.page) {
                                    Page.MEDIA -> MediaPage(ents, ui, c)
                                    Page.CLIMATE -> ClimatePage(ents, ui, c)
                                    Page.BLINDS -> BlindsPage(ents, ui, c)
                                    Page.LIGHTS -> LightsPage(ents, ui, c)
                                    Page.TV -> TvPage(ents, ui, c, settings)
                                    Page.APPS -> AppsPage(settings.apps, apps, c)
                                }
                            }
                            val urgentAlert = ui.alerts.firstOrNull { it.severity != Severity.INFO }
                            val infoAlert = ui.alerts.firstOrNull { it.severity == Severity.INFO }
                            when {
                                alarm -> AlarmPopup(ents, c, now, Modifier.fillMaxSize())
                                voiceShown -> VoiceCard(vs, c, Modifier.fillMaxSize())
                                urgentAlert != null -> AlertCard(urgentAlert, ui.alerts.size - 1, c, ha, now, Modifier.fillMaxSize())
                                // Volume dials: below alarm, voice and urgent alerts, above passive info alerts (e.g. laundry).
                                ui.volumeShown && ui.pickIndex == null && (ui.page == Page.MEDIA ||
                                    (ui.page == Page.TV && settings.tvVolumeTarget == cloud.baes.ultrabar.core.TvVolumeTarget.SONOS_CLUB)) ->
                                    VolumePopup(ents, ui, c, Modifier.fillMaxSize())
                                ui.lightPopup != null && ui.page == Page.LIGHTS -> LightPopup(ui.lightPopup!!, ents, ui, c, Modifier.fillMaxSize())
                                infoAlert != null -> AlertCard(infoAlert, ui.alerts.size - 1, c, ha, now, Modifier.fillMaxSize())
                            }
                            ui.toast?.let { Toast(it, Modifier.align(Alignment.TopCenter).padding(top = 6.dp)) }
                        }
                        NowPlaying(ents, ui, c, ha, Modifier.weight(1f).fillMaxHeight(), art = art)
                    }
                }
            }
        }
        ui.pin?.let { PinPad(it, c) }
        if (ui.settingsOpen) SettingsScreen(settings, conn, statusLines, onSave = onSaveSettings, onClose = { c.openSettings(false) }, extras = settingsExtras)
        }
    }
}

private val Pill = RoundedCornerShape(50)

/** The tab icons: the same Material Rounded set as the tiles. */
private fun tabIcon(pg: Page): androidx.compose.ui.graphics.vector.ImageVector = when (pg) {
    Page.MEDIA -> Icons.Rounded.GraphicEq
    Page.CLIMATE -> Icons.Rounded.Thermostat
    Page.BLINDS -> Icons.Rounded.Blinds
    Page.LIGHTS -> Icons.Rounded.Lightbulb
    Page.TV -> Icons.Rounded.Tv
    Page.APPS -> Icons.Rounded.Apps
}

/**
 * Hanging upside-down filing-cabinet folder tab shape: flat top edge welded to the top rail,
 * gently tapered outer shoulders, and smooth machined bottom corners.
 */
private fun hangingTabPath(w: Float, h: Float, taper: Float, r: Float): Path = Path().apply {
    val t = taper.coerceAtMost(w * 0.2f)
    val rad = r.coerceAtMost(minOf((w - 2f * t) * 0.4f, h * 0.4f))
    moveTo(0f, 0f)
    lineTo(w, 0f)
    lineTo(w - t, h - rad)
    quadraticTo(w - t, h, w - t - rad, h)
    lineTo(t + rad, h)
    quadraticTo(t, h, t, h - rad)
    close()
}

private fun hangingTabOutline(w: Float, h: Float, taper: Float, r: Float): Path = Path().apply {
    val t = taper.coerceAtMost(w * 0.2f)
    val rad = r.coerceAtMost(minOf((w - 2f * t) * 0.4f, h * 0.4f))
    moveTo(0f, 0f)
    lineTo(t, h - rad)
    quadraticTo(t, h, t + rad, h)
    lineTo(w - t - rad, h)
    quadraticTo(w - t, h, w - t, h - rad)
    lineTo(w, 0f)
}

private val HangingTabShape = GenericShape { size, _ ->
    val taper = size.height * 0.18f
    val r = size.height * 0.18f
    addPath(hangingTabPath(size.width, size.height, taper, r))
}

/**
 * Retro-tech filing-cabinet hanging index tabs welded to a top rail:
 * active tab drops lower in solid sea-glass mint with dark ink and a machined top notch;
 * inactive tabs hang shorter in matte charcoal-slate with crisp folder outlines and 01..05 index codes.
 */
@Composable
private fun TabBar(page: Page, conn: ConnState, c: Controller, mic: Boolean, vs: VoiceState, modifier: Modifier) {
    val p = LocalPalette.current
    val tabs = Page.entries.filter { it != Page.APPS }
    val tabMatte = Color(0xFF1A2022)
    val tabBorder = Color(0x36FFFFFF)
    Box(modifier) {
        // Top suspension rail along the bezel edge.
        Box(Modifier.fillMaxWidth().height(2.dp).background(p.accent.copy(alpha = 0.26f)).align(Alignment.TopCenter))
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 5 filing-cabinet index tabs
            Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Top) {
                tabs.forEachIndexed { i, pg ->
                    val active = page == pg
                    val tabH by animateDpAsState(if (active) 48.dp else 40.dp, tween(220, easing = FastOutSlowInEasing), label = "tabH")
                    val bg by animateColorAsState(if (active) p.accent else tabMatte, tween(200), label = "tabBg")
                    val fg by animateColorAsState(if (active) p.onAccent else p.ink.copy(alpha = 0.82f), tween(200), label = "tabFg")
                    val codeColor by animateColorAsState(
                        if (active) p.onAccent.copy(alpha = 0.62f) else p.accent.copy(alpha = 0.58f),
                        tween(200),
                        label = "tabCode",
                    )
                    Box(
                        Modifier.weight(1f).height(tabH)
                            .clip(HangingTabShape)
                            .background(bg)
                            .then(
                                if (active) Modifier.background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.5f to Color.Transparent))
                                else Modifier
                            )
                            .drawWithContent {
                                drawContent()
                                if (!active) {
                                    val taper = size.height * 0.18f
                                    val r = size.height * 0.18f
                                    drawPath(hangingTabOutline(size.width, size.height, taper, r), tabBorder, style = Stroke(1.2.dp.toPx()))
                                }
                            }
                            .tap { c.selectPage(pg) },
                    ) {
                        if (active) {
                            // Tiny machined index notch at the top rail
                            Box(
                                Modifier.align(Alignment.TopCenter).padding(top = 3.dp)
                                    .size(width = 26.dp, height = 2.5.dp).clip(Pill)
                                    .background(p.onAccent.copy(alpha = 0.35f)),
                            )
                        }
                        Row(
                            Modifier.align(Alignment.Center).padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt("0${i + 1}", T.label(11.sp, FontWeight.ExtraBold), codeColor)
                            Spacer(Modifier.width(6.dp))
                            Icon(tabIcon(pg), null, Modifier.size(20.dp), tint = fg)
                            Spacer(Modifier.width(7.dp))
                            Txt(pg.label, T.label(18.sp, if (active) FontWeight.ExtraBold else FontWeight.SemiBold), fg, minSize = 14.sp)
                        }
                    }
                }
            }
            if (mic) {
                val listening = vs.phase == VoicePhase.LISTENING
                val micH by animateDpAsState(if (listening) 48.dp else 42.dp, tween(200), label = "micH")
                Box(
                    Modifier.width(56.dp).height(micH)
                        .clip(HangingTabShape)
                        .background(if (listening) p.blush else tabMatte)
                        .drawWithContent {
                            drawContent()
                            if (!listening) {
                                val taper = size.height * 0.18f
                                val r = size.height * 0.18f
                                drawPath(hangingTabOutline(size.width, size.height, taper, r), tabBorder, style = Stroke(1.2.dp.toPx()))
                            }
                        }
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
                    MicGlyph(if (listening) p.onBlush else p.ink.copy(alpha = 0.84f), 20.dp)
                    if (vs.armed) Dot(p.accent, 6.dp, Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp))
                }
            }
            // The BÆO HUB nameplate tab: tap = Apps, hold 2 s = Settings behind the PIN.
            val apps = page == Page.APPS
            val appsH by animateDpAsState(if (apps) 48.dp else 42.dp, tween(220, easing = FastOutSlowInEasing), label = "appsH")
            val offline = conn == ConnState.DISCONNECTED || conn == ConnState.AUTH_FAILED || conn == ConnState.ERROR || conn == ConnState.NOT_CONFIGURED
            HoldArea(2_000L, onHeld = { c.requestSettings() }, onTap = { c.selectPage(Page.APPS) },
                modifier = Modifier.widthIn(min = 194.dp).height(appsH)
                    .clip(HangingTabShape)
                    .background(if (apps) p.accent else tabMatte)
                    .drawWithContent {
                        drawContent()
                        if (!apps) {
                            val taper = size.height * 0.18f
                            val r = size.height * 0.18f
                            drawPath(hangingTabOutline(size.width, size.height, taper, r), tabBorder, style = Stroke(1.2.dp.toPx()))
                        }
                    }) {
                Row(Modifier.align(Alignment.Center).fillMaxHeight().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (conn) {
                        ConnState.CONNECTED -> p.ok
                        ConnState.DEMO -> p.apple
                        ConnState.CONNECTING, ConnState.AUTHENTICATING -> p.warn
                        else -> p.bad
                    }
                    if (offline) {
                        Box(Modifier.size(20.dp).clip(Pill).background(Color(0xFF161A1C)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.CloudOff, null, Modifier.size(13.dp), tint = p.bad)
                        }
                    } else if (apps) {
                        // Dark backing ring keeps the sea-glass status dot >= 8.9:1 on the accent Apps tab.
                        Box(Modifier.size(14.dp).clip(Pill).background(Color(0xFF161A1C)), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(8.dp).clip(Pill).background(dotColor))
                        }
                    } else {
                        Dot(dotColor, 8.dp)
                    }
                    Spacer(Modifier.width(9.dp))
                    val wordColor = if (apps) p.onAccent else p.ink
                    Txt("BÆO", T.wordmark(17.sp), wordColor)
                    Spacer(Modifier.width(6.dp))
                    Txt("HUB", T.wordmarkSuffix(17.sp), if (apps) wordColor else wordColor.copy(alpha = 0.86f))
                }
            }
        }
    }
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
 * Alerts overlay (B14 AAA contrast, fitted to the left 2/3 page area leaving Now Playing pinned):
 * one card over the page, most urgent first ("· N more" behind it). Doorbell cards show the
 * intercom camera; non-camera alerts show a leading vector icon badge. Secondary actions (like
 * "Keep unlocked") use an outlined look so they never compete with the primary safety action.
 */
@Composable
private fun AlertCard(a: Alert, more: Int, c: Controller, ha: HaApi, now: Long, modifier: Modifier) {
    val p = LocalPalette.current
    val alarmBg = Brush.horizontalGradient(listOf(Color(0xFF8E1F31), Color(0xFF6F1525)))
    val warnBg = Brush.horizontalGradient(listOf(p.blush, Color(0xFFDAA9A2)))
    val infoBg = Brush.horizontalGradient(listOf(p.mist, Color(0xFF8FB3A2)))
    val (brush, borderCol, fg, subFg, btnBg, btnFg) = when (a.severity) {
        Severity.ALARM -> AlertStyle(alarmBg, Color.White.copy(alpha = 0.16f), Color.White, Color(0xFFF3D6DB), Color.White, Color(0xFF6F1525))
        Severity.WARNING -> AlertStyle(warnBg, Color(0x283E1C26), p.onBlush, Color(0xFF4D2430), p.onBlush, Color.White)
        Severity.INFO -> AlertStyle(infoBg, Color(0x2812201E), Color(0xFF12201E), Color(0xFF203531), Color(0xFF12201E), Color(0xFFEDF2EF))
    }
    var cam by remember(a.key) { mutableIntStateOf(0) }
    Row(
        modifier
            .clip(Round12)
            .background(brush)
            .border(1.dp, borderCol, Round12)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (a.cameras.isNotEmpty()) {
            val entity = a.cameras[cam % a.cameras.size]
            Box(Modifier.fillMaxHeight().aspectRatio(4f / 3f).clip(Round10).tap { cam++ }) {
                CameraView(entity, ha, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(50)).background(Color(0x99121E24)).padding(horizontal = 8.dp, vertical = 2.dp)) {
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
                Modifier.size(62.dp).clip(RoundedCornerShape(16.dp)).background(fg.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(32.dp), tint = fg)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(a.title, T.headline(23.sp), fg, minSize = 18.sp)
            Txt(a.message + if (more > 0) " · $more more" else "", T.body(15.sp), subFg, maxLines = 2)
        }
        a.actions.forEach { act ->
            when {
                act.holdMs > 0 -> {
                    HoldArea(
                        act.holdMs,
                        onHeld = { c.runAlertAction(a, act) },
                        modifier = Modifier.fillMaxHeight(0.58f).widthIn(min = 128.dp).clip(Round10).background(btnBg),
                        fill = p.accent,
                    ) {
                        Column(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Txt(act.label, T.label(16.sp), btnFg)
                            Txt("hold", T.body(11.sp), btnFg.copy(alpha = 0.8f))
                        }
                    }
                }
                act.secondary -> {
                    CenterBox(
                        Modifier.fillMaxHeight(0.58f).clip(Round10)
                            .background(fg.copy(alpha = 0.12f))
                            .border(1.5.dp, fg.copy(alpha = 0.45f), Round10)
                            .tap { c.runAlertAction(a, act) }
                            .padding(horizontal = 16.dp),
                    ) {
                        Txt(act.label, T.label(15.sp), fg)
                    }
                }
                else -> {
                    CenterBox(
                        Modifier.fillMaxHeight(0.58f).widthIn(min = 112.dp).clip(Round10)
                            .background(btnBg)
                            .tap { c.runAlertAction(a, act) }
                            .padding(horizontal = 18.dp),
                    ) {
                        Txt(act.label, T.label(16.sp), btnFg)
                    }
                }
            }
        }
        CenterBox(
            Modifier.fillMaxHeight(0.58f).widthIn(min = 104.dp).clip(Round10)
                .background(fg.copy(alpha = 0.18f))
                .border(1.dp, fg.copy(alpha = 0.28f), Round10)
                .tap { c.dismissAlert(a) }
                .padding(horizontal = 18.dp),
        ) {
            Txt(if (a.snoozeMs != null) "Later" else "Dismiss", T.label(16.sp), fg)
        }
    }
}

private data class AlertStyle(
    val brush: Brush,
    val border: Color,
    val fg: Color,
    val subFg: Color,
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
        modifier.clip(Round12).frost(p.glassHi)
            .tap { c.voiceDismiss() }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(50)).background(if (v.phase == VoicePhase.LISTENING) p.blush else p.glassHi), contentAlignment = Alignment.Center) {
            MicGlyph(if (v.phase == VoicePhase.LISTENING) p.onBlush else p.ink, 30.dp)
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
                Box(Modifier.fillMaxWidth(0.6f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.glassHi)) {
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
    Column(Modifier.fillMaxSize().frost(Color(0x8C171B1E)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(when (pin.mode) {
                PinMode.SET -> "Choose a Settings PIN (4 to 8 digits)"
                PinMode.CONFIRM -> "Same PIN again"
                PinMode.ENTER -> "Settings PIN"
            }, T.headline(20.sp), p.ink, Modifier.padding(start = 8.dp))
            Txt("●".repeat(pin.entered.length).ifEmpty { " " }, T.reading(26.sp), p.accent)
            Txt(pin.message ?: "", T.body(14.sp), p.rose, Modifier.weight(1f))
            Chip("Cancel", Modifier.width(110.dp).fillMaxHeight(), titleSize = 15) { c.pinCancel() }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            "1234567890".forEach { d ->
                CenterBox(Modifier.weight(1f).fillMaxHeight().clip(Round10).background(p.glass).tap { c.pinDigit(d) }) {
                    Txt(d.toString(), T.reading(34.sp), p.ink)
                }
            }
            CenterBox(Modifier.weight(1.2f).fillMaxHeight().clip(Round10).background(p.glassHi).tap { c.pinBackspace() }) { Txt("Delete", T.label(16.sp), p.ink) }
            CenterBox(Modifier.weight(1.2f).fillMaxHeight().clip(Round10).background(p.accent).tap { c.pinSubmit() }) { Txt("OK", T.headline(20.sp), p.onAccent) }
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
 * Night clock: Sea glass Night, Manrope 300 clock, date, one status line (outside temperature,
 * door, washing), and the now-playing art and title. MainActivity dims the backlight when
 * binary_sensor.baeo_night is on. A full-screen catcher takes the waking touch, so it never
 * presses anything underneath; a knob turn or key press only wakes it too (Controller).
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
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Txt(localTime(now), T.clock(150.sp), p.ink)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt(date, T.headline(22.sp), p.ink)
                if (status.isNotEmpty()) Txt(status, T.body(17.sp), if (door == "door unlocked" || door == "lock jammed") p.rose else p.mute)
            }
            if (playing) {
                // Bigger now playing on the clock (B8 option F): readable from the sofa.
                val tvInput = isTvAudioInput(mp)
                val art = rememberArt(playerArtPath(mp), ha)
                val artMod = Modifier.fillMaxHeight().aspectRatio(if (video) 2f / 3f else 1f)
                Row(Modifier.fillMaxHeight(0.86f).widthIn(max = 560.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (art == null && (video || tvInput)) VideoFallbackPoster(isTvInput = tvInput, modifier = artMod)
                    else ArtTile(art, artMod, mp.attrString("media_title") ?: "Club")
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Txt(mp.attrString("media_title") ?: "", T.headline(24.sp), p.ink, maxLines = 2)
                        Txt((if (video) videoSubtitle(mp) else mp.attrString("media_artist")) ?: "", T.body(17.sp), p.mute)
                    }
                }
            }
        }
        // Catches the waking touch so it doesn't also press something underneath.
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume(); c.wake() }
        })
    }
}
