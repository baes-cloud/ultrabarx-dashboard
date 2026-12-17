package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.AppTile
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.core.fmtTemp
import cloud.baes.ultrabar.core.stopLabel
import cloud.baes.ultrabar.ha.EntityMap
import kotlin.math.roundToInt

private val Gap = 8.dp

// ---- Media ---------------------------------------------------------------------------------

@Composable
fun MediaPage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    val playing = e[E.PLAYER]?.state == "playing"
    val b = c.browser
    val bs = b?.state?.collectAsState()?.value
    if (b != null && bs != null && bs.open && ui.pickIndex == null) {
        val playingId = (E.MA_PLAYERS + E.PLAYER).firstNotNullOfOrNull { id -> e[id]?.takeIf { it.state == "playing" }?.attrString("media_content_id") }
        BrowserPanel(b, bs, c, playingId)
        return
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
        if (ui.pickIndex != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("Playlists", T.headline(20.sp), p.ink)
                Spacer(Modifier.width(12.dp))
                Txt("Turn to choose, press to play, hold to close", T.body(15.sp), p.mute)
            }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            // B10: Sets first (opens the browser at Sets > Newest), then the mixes.
            if (b != null && bs != null && ui.pickIndex == null) SetsTile(b, bs, Modifier.weight(1f).fillMaxHeight()) { c.openBrowser(cloud.baes.ultrabar.browser.Level.Sets()) }
            E.MIXES.forEachIndexed { i, m ->
                MixTile(m.name, Modifier.weight(1f).fillMaxHeight(), playing = ui.lastMix == i && playing,
                    picked = ui.pickIndex == i) { c.playMix(i) }
            }
        }
        if (ui.pickIndex == null) {
            Row(Modifier.fillMaxWidth().weight(0.74f), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                E.ROOMS.forEachIndexed { i, r ->
                    val joined = c.roomJoined(i, e)
                    val volFrac = c.roomVolume(i, e)?.toFloat()
                    val vol = volFrac?.let { (it * 100).roundToInt() }
                    Chip(
                        r.name,
                        Modifier.weight(1f).fillMaxHeight(),
                        sub = if (joined) (vol?.let { v -> "vol $v" } ?: "joined") else "join",
                        look = if (joined) ChipLook.SELECTED else ChipLook.PLAIN,
                        titleSize = 18,
                        icon = BarIcons.speaker,
                        level = if (joined) volFrac else null,
                    ) { c.toggleRoom(i) }
                }
                if (b != null) Chip("Library", Modifier.weight(1f).fillMaxHeight(), sub = "browse all",
                    titleSize = 18, icon = Icons.Rounded.LibraryMusic) { c.openBrowser() }
            }
        }
    }
}

/**
 * A mix shortcut: its cover fills the tile (MixArt, or a Sea glass gradient with a music icon
 * when there is none), the name big on a crisp dark bottom band. Playing = accent frame and
 * a "Playing" pill; picked in the Playlists picker = a light frame.
 */
@Composable
fun MixTile(name: String, modifier: Modifier, playing: Boolean, picked: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val art = MixArt.res(name)
    Box(
        modifier.clip(Round14).background(p.surface)
            .then(when {
                picked -> Modifier.border(2.5.dp, p.ink, Round14)
                playing -> Modifier.border(2.dp, p.accent, Round14)
                else -> Modifier
            })
            .tap(onClick = onClick),
    ) {
        if (art != null) {
            Image(painterResource(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            GeneratedTile(name, Modifier.fillMaxSize())
        }
        // Deep bottom scrim band so the mix name stays crisp over busy artwork.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.34f to Color.Transparent, 0.72f to Color(0xC214191D), 1f to Color(0xF014191D)),
            ),
        )
        Txt(name, T.headline(Sz.title), Color(0xFFEDF2EF), Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 8.dp, bottom = 7.dp), minSize = Sz.titleMin)
        if (playing) {
            Box(Modifier.align(Alignment.TopStart).padding(7.dp).clip(RoundedCornerShape(50)).background(p.accent).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Txt("Playing", T.label(11.sp, FontWeight.ExtraBold), p.onAccent)
            }
        }
    }
}

// ---- Climate -------------------------------------------------------------------------------

private val HVAC = listOf("off" to "Off", "cool" to "Cool", "heat" to "Heat", "fan_only" to "Fan", "dry" to "Dry")
private val FAN = listOf("low" to "Low", "medium" to "Med", "high" to "High", "auto" to "Auto")

@Composable
fun ClimatePage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    val ac = e[E.CLIMATE]
    val sp = ui.setpoint ?: ac?.attrDouble("temperature")
    val inside = ac?.attrDouble("current_temperature")
    val mode = ac?.state ?: "unavailable"
    val fan = ac?.attrString("fan_mode")
    val balconyOpen = e[E.BALCONY_DOOR]?.isOn == true
    val active = mode != "off" && mode != "unavailable"
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        // Card 1: Dial + indoor temperature reading inside a single tonal card.
        Row(
            Modifier.fillMaxHeight().clip(Round16).background(p.surface)
                .padding(start = 12.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SetpointDial(sp, pending = ui.setpoint != null, modeLabel(mode), Modifier.fillMaxHeight().aspectRatio(1f))
            Column(Modifier.width(126.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt("INSIDE", T.label(11.sp, FontWeight.ExtraBold).copy(letterSpacing = 0.14.em), p.mute)
                Txt(inside?.let { fmtTemp(it) } ?: "--", T.reading(46.sp), p.ink)
                Spacer(Modifier.height(2.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (active) p.selected else p.raised)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Txt(modeLabel(mode), T.label(13.sp, FontWeight.Bold), if (active) p.onSelected else p.mute)
                }
            }
        }
        // Card 2: Mode & Fan matrix + Balcony status in one opaque container (Astrion Gunmetal active).
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(Round16).background(p.surface).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                HVAC.forEach { (k, label) ->
                    ClimateModeBtn(label, BarIcons.hvac[k], selected = mode == k, Modifier.weight(1f).fillMaxHeight()) { c.setHvac(k) }
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                FAN.forEach { (k, label) ->
                    ClimateModeBtn(label, BarIcons.fan[k], selected = fan == k, Modifier.weight(1f).fillMaxHeight()) { c.setFan(k) }
                }
                // Balcony door sensor pill: warm blush when open, calm raised graphite when shut (never yellow).
                Column(
                    Modifier.weight(1.1f).fillMaxHeight().clip(Round12)
                        .background(if (balconyOpen) p.blush else p.raised)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(BarIcons.balcony, null, Modifier.size(19.dp), tint = if (balconyOpen) p.onBlush else p.mute)
                    Column {
                        Txt("Balcony", T.label(15.sp, FontWeight.Bold), if (balconyOpen) p.onBlush else p.ink, minSize = 12.sp)
                        Txt(if (balconyOpen) "Open" else "Shut", T.body(12.sp), if (balconyOpen) p.onBlush.copy(alpha = 0.8f) else p.mute)
                    }
                }
            }
        }
    }
}

@Composable
private fun ClimateModeBtn(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val bg = if (selected) p.selected else p.raised
    val fg = if (selected) p.onSelected else p.ink
    val ic = if (selected) p.accent else p.mute
    Column(
        modifier.clip(Round12).background(bg).tap(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(19.dp), tint = ic)
        else Spacer(Modifier.size(19.dp))
        Txt(label, T.label(16.sp, if (selected) FontWeight.ExtraBold else FontWeight.SemiBold), fg, minSize = 13.sp)
    }
}

private fun modeLabel(mode: String) = HVAC.firstOrNull { it.first == mode }?.second ?: mode.replaceFirstChar { it.uppercase() }

/** The setpoint ring; with no setpoint (Fan, Off) it shows the mode word instead of a dash. */
@Composable
private fun SetpointDial(sp: Double?, pending: Boolean, mode: String, modifier: Modifier) {
    val p = LocalPalette.current
    val frac = sp?.let { ((it - E.SETPOINT_MIN) / (E.SETPOINT_MAX - E.SETPOINT_MIN)).toFloat().coerceIn(0f, 1f) } ?: 0f
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
            val stroke = 11.dp.toPx()
            val inset = stroke / 2
            val s = Size(size.minDimension - stroke, size.minDimension - stroke)
            val o = Offset((size.width - s.width) / 2, (size.height - s.height) / 2).let { if (it.x < inset) Offset(inset, inset) else it }
            drawArc(p.raised, 135f, 270f, false, o, s, style = Stroke(stroke, cap = StrokeCap.Round))
            if (sp != null) drawArc(if (pending) p.sea else p.accent, 135f, 270f * frac, false, o, s, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (sp != null) {
                Txt(fmtTemp(sp), T.reading(36.sp), p.ink)
                Txt("SET", T.label(11.sp, FontWeight.ExtraBold).copy(letterSpacing = 0.12.em), p.mute)
            } else {
                Txt(mode, T.headline(22.sp), p.mute, minSize = 14.sp)
            }
        }
    }
}

// ---- Blinds --------------------------------------------------------------------------------

@Composable
fun BlindsPage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            E.BLINDS.forEachIndexed { i, b ->
                val cur = c.blindOpenPct(i)
                val target = ui.blindTargets[i]
                val sel = ui.selectedBlind == i
                val moving = e[b.cover]?.state.let { it == "opening" || it == "closing" }
                Row(
                    Modifier.weight(1f).fillMaxWidth().clip(Round14)
                        .background(p.surface)
                        .then(if (sel) Modifier.border(1.5.dp, p.accent.copy(alpha = 0.72f), Round14) else Modifier)
                        .tap { c.selectBlind(i) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Clean circular icon disc + identity (no clipped watermark glyph).
                    Row(Modifier.width(156.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(if (sel) p.accent else p.raised),
                            contentAlignment = Alignment.Center,
                        ) {
                            BarIcons.blind[b.name]?.let {
                                Icon(it, null, Modifier.size(20.dp), tint = if (sel) p.onAccent else p.mute)
                            }
                        }
                        Column {
                            Txt(b.name, T.label(18.sp, FontWeight.Bold), p.ink, minSize = 14.sp)
                            Txt(when {
                                moving -> "moving"
                                cur == null -> "unavailable"
                                else -> "${stopLabel(cur).lowercase()}${if (cur in 1..99) " open" else ""}"
                            }, T.body(13.sp), if (sel) p.accent else p.mute, minSize = 11.sp)
                        }
                    }
                    // Recessed segmented rail with Astrion Gunmetal active stop pill.
                    Row(
                        Modifier.weight(1f).fillMaxHeight().clip(Round10).background(Color(0xFF181E22)).padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        E.BLIND_STOPS.forEach { s ->
                            val atStop = cur != null && kotlin.math.abs(cur - s) <= 12 && E.BLIND_STOPS.minByOrNull { kotlin.math.abs(it - cur) } == s
                            val isTarget = target == s
                            Box(
                                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                                    .background(if (atStop) p.selected else Color.Transparent)
                                    .then(if (isTarget) Modifier.border(1.5.dp, p.accent, RoundedCornerShape(8.dp)) else Modifier)
                                    .tap { c.setBlind(i, s) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Txt(stopLabel(s), T.label(17.sp, if (atStop) FontWeight.ExtraBold else FontWeight.SemiBold), if (atStop) p.onSelected else p.mute, minSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.width(172.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            Chip("Open all", Modifier.weight(1f).fillMaxWidth(), icon = BarIcons.blindsOpen) { c.openBlinds() }
            Chip("Close all", Modifier.weight(1f).fillMaxWidth(), icon = BarIcons.blindsClosed) { c.closeBlinds() }
        }
    }
}

// ---- Lights --------------------------------------------------------------------------------

private fun sceneDotColor(name: String, fallback: Color): Color = when (name.lowercase()) {
    "bae" -> Color(0xFF8CBDB5)
    "white" -> Color(0xFFFFF1D6)
    "tokyo" -> Color(0xFFE0408A)
    "miami" -> Color(0xFF2EC4B6)
    "santorini" -> Color(0xFF4B89F0)
    "soho" -> Color(0xFFD9415A)
    "night" -> Color(0xFF8FB3C2) // Night harbour (was caramel #D9A74A: no orange/brown in Sea glass)
    else -> fallback
}

@Composable
fun LightsPage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            E.LAMPS.forEachIndexed { i, l ->
                val st = e[l.light]
                val on = st?.isOn == true
                val pct = st?.attrDouble("brightness")?.let { (it * 100 / 255).roundToInt() }
                Chip(
                    l.name,
                    Modifier.weight(1f).fillMaxHeight(),
                    sub = when { st == null || st.isUnavailable -> "unavail"; on -> pct?.let { "$it%" } ?: "on"; else -> "off" },
                    look = if (on) ChipLook.LIT else ChipLook.PLAIN,
                    titleSize = 18,
                    icon = BarIcons.lamp[l.name],
                    level = if (on && pct != null) pct / 100f else null,
                    onLongClick = { c.openLight(i) },
                ) { c.toggleLamp(i) }
            }
            Chip("All off", Modifier.weight(1f).fillMaxHeight(), look = ChipLook.OFF, titleSize = 18, icon = BarIcons.allOff) { c.lightsOff() }
        }
        // Astrion-style SCENES eyebrow rule + true pill scene buttons with colour-coded dots.
        Column(Modifier.weight(0.68f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt("SCENES", T.label(11.sp, FontWeight.ExtraBold).copy(letterSpacing = 0.16.em), p.mute)
                Box(Modifier.weight(1f).height(1.dp).background(p.line.copy(alpha = 0.65f)))
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                E.SCENES.forEachIndexed { i, s ->
                    Row(
                        Modifier.weight(if (s.name.length > 6) 1.32f else 1f).fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(p.surface)
                            .border(1.dp, Color(0xFF2E3840), RoundedCornerShape(50))
                            .tap { c.scene(i) }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(sceneDotColor(s.name, p.accent)))
                        Txt(s.name, T.label(16.sp, FontWeight.SemiBold), p.ink, minSize = 12.sp)
                    }
                }
            }
        }
    }
}

// ---- TV ------------------------------------------------------------------------------------

@Composable
fun TvPage(e: EntityMap, ui: UiState, c: Controller, settings: Settings = Settings()) {
    val px = c.plex
    val ps = px?.state?.collectAsState()?.value
    if (px != null && ps != null && ps.open && ui.pickIndex == null) {
        PlexPanel(px, ps, c)
        return
    }
    val tvOn = e[E.TV]?.state.let { it != null && it != "off" && it != "unavailable" && it != "standby" }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        E.TV_ACTIONS.forEachIndexed { i, a ->
            val isTvOn = i == 0
            val isPlex = a.name == "Plex"
            val isTvOff = a.name == "TV off"
            Chip(
                a.name,
                Modifier.weight(1f).fillMaxHeight(),
                sub = null,
                look = when {
                    isTvOn && tvOn -> ChipLook.SELECTED
                    isTvOff -> ChipLook.OFF
                    else -> ChipLook.PLAIN
                },
                icon = BarIcons.tv[a.name],
                topRightHint = when {
                    isTvOn -> if (tvOn) "knob: ${settings.tvVolumeTarget.short}" else "off"
                    isPlex && px != null -> "hold · library"
                    else -> null
                },
                onLongClick = if (isPlex && px != null) ({ c.openPlex() }) else null,
            ) { c.tvPress(a.button, a.name) }
        }
    }
}

// ---- BÆO HUB (Home controls + LineOS escape hatch) -----------------------------------------

/** Installed-app lookup and launch, behind an interface so screenshots can fake it. */
interface AppsGateway {
    fun installed(t: AppTile): Boolean
    fun icon(t: AppTile): ImageBitmap?
    fun launch(t: AppTile): Boolean
}

@Composable
fun AppsPage(e: EntityMap, @Suppress("UNUSED_PARAMETER") apps: List<AppTile>, gw: AppsGateway, c: Controller) {
    val lock = e[E.LOCK]?.state
    val auto = e[E.AUTOMATIONS]?.isOn == true
    val lockTitle = when (lock) {
        "unlocked" -> "Unlocked"
        "jammed" -> "Jammed"
        "locked" -> "Locked"
        null -> "Lock"
        else -> lock.replaceFirstChar { it.uppercase() }
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        Chip(
            lockTitle,
            Modifier.weight(1f).fillMaxHeight(),
            sub = if (lock == "unlocked" || lock == "jammed") "Tap to lock door" else "Front door",
            look = if (lock == "unlocked" || lock == "jammed") ChipLook.WARN else ChipLook.PLAIN,
            icon = BarIcons.lock,
        ) { c.lockDoor() }
        HoldButton(
            "Unlock",
            "hold 1.5 s · front door",
            E.UNLOCK_HOLD_MS,
            Modifier.weight(1f).fillMaxHeight(),
            icon = BarIcons.unlock,
        ) { c.unlockDoorFromScreenHold() }
        Chip(
            "Auto lights",
            Modifier.weight(1f).fillMaxHeight(),
            sub = if (auto) "On" else "Paused",
            look = if (auto) ChipLook.SELECTED else ChipLook.PLAIN,
            icon = BarIcons.automations,
        ) { c.toggleAutomations() }
        Chip(
            "LineOS",
            Modifier.weight(1f).fillMaxHeight(),
            sub = "Bar home",
            look = ChipLook.PLAIN,
            icon = Icons.Rounded.Home,
        ) {
            c.wake()
            if (!gw.launch(AppTile("LineOS", "home"))) c.toast("Couldn't open LineOS")
        }
    }
}

// ---- Settings entry text helper ----

fun connLabel(s: cloud.baes.ultrabar.ha.ConnState): String = when (s) {
    cloud.baes.ultrabar.ha.ConnState.NOT_CONFIGURED -> "HA not set up"
    cloud.baes.ultrabar.ha.ConnState.DEMO -> "Demo house"
    cloud.baes.ultrabar.ha.ConnState.DISCONNECTED -> "Offline"
    cloud.baes.ultrabar.ha.ConnState.CONNECTING -> "Connecting"
    cloud.baes.ultrabar.ha.ConnState.AUTHENTICATING -> "Signing in"
    cloud.baes.ultrabar.ha.ConnState.CONNECTED -> "Connected"
    cloud.baes.ultrabar.ha.ConnState.AUTH_FAILED -> "Token refused"
    cloud.baes.ultrabar.ha.ConnState.ERROR -> "Can't reach HA"
}

