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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.unit.dp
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
            Row(Modifier.fillMaxWidth().weight(0.72f), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                E.ROOMS.forEachIndexed { i, r ->
                    val joined = c.roomJoined(i, e)
                    // Joined: the room's own volume as the second line (B8 option G).
                    val vol = c.roomVolume(i, e)?.let { v -> (v * 100).roundToInt() }
                    Chip(r.name, Modifier.weight(1f).fillMaxHeight(), sub = if (joined) (vol?.let { v -> "vol $v" } ?: "joined") else "join",
                        look = if (joined) ChipLook.SELECTED else ChipLook.PLAIN, icon = BarIcons.speaker) { c.toggleRoom(i) }
                }
                if (b != null) Chip("Library", Modifier.weight(1f).fillMaxHeight(), sub = "browse all", outlined = false,
                    icon = androidx.compose.material.icons.Icons.Rounded.LibraryMusic) { c.openBrowser() }
            }
        }
    }
}

/**
 * A mix shortcut: its cover fills the tile (MixArt, or a Sea glass gradient with a music icon
 * when there is none), the name big on a dark scrim at the bottom. Playing = accent frame and
 * a "playing" tag; picked in the Playlists picker = a light frame.
 */
@Composable
fun MixTile(name: String, modifier: Modifier, playing: Boolean, picked: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val art = MixArt.res(name)
    Box(
        modifier.clip(Round10).background(p.glass)
            .then(when {
                picked -> Modifier.border(3.dp, p.ink, Round10)
                playing -> Modifier.border(3.dp, p.accent, Round10)
                else -> Modifier
            })
            .tap(onClick = onClick),
    ) {
        if (art != null) {
            Image(painterResource(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            GeneratedTile(name, Modifier.fillMaxSize())
        }
        // Scrim so the name reads on any cover.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xE6121E24))))
        Txt(name, T.headline(Sz.title), Color(0xFFEDF2EF), Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 8.dp, bottom = 7.dp), minSize = Sz.titleMin)
        if (playing) {
            Box(Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(50)).background(p.accent).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Txt("playing", T.label(12.sp), p.onAccent)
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
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        SetpointDial(sp, pending = ui.setpoint != null, modeLabel(mode), Modifier.fillMaxHeight().aspectRatio(1f))
        Column(Modifier.width(150.dp)) {
            Txt(inside?.let { fmtTemp(it) } ?: "--", T.reading(56.sp), p.ink)
            Spacer(Modifier.height(4.dp))
            Txt("inside", T.body(16.sp), p.mute)
            Txt(modeLabel(mode), T.label(16.sp), p.mute, minSize = 12.sp)
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                HVAC.forEach { (k, label) ->
                    Chip(label, Modifier.weight(1f).fillMaxHeight(), look = if (mode == k) ChipLook.SELECTED else ChipLook.PLAIN,
                        icon = BarIcons.hvac[k]) { c.setHvac(k) }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                FAN.forEach { (k, label) ->
                    // The fan-bars glyph says "fan", so the words are just the speed.
                    Chip(label, Modifier.weight(1f).fillMaxHeight(),
                        look = if (fan == k) ChipLook.SELECTED else ChipLook.PLAIN, icon = BarIcons.fan[k]) { c.setFan(k) }
                }
                Chip("Balcony", Modifier.weight(1f).fillMaxHeight(), sub = if (balconyOpen) "open" else "shut",
                    look = if (balconyOpen) ChipLook.LIT else ChipLook.PLAIN, icon = BarIcons.balcony)
            }
        }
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
            drawArc(p.glassHi, 135f, 270f, false, o, s, style = Stroke(stroke, cap = StrokeCap.Round))
            if (sp != null) drawArc(if (pending) p.sea else p.accent, 135f, 270f * frac, false, o, s, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (sp != null) {
                Txt(fmtTemp(sp), T.reading(38.sp), p.ink)
                Txt("set", T.body(15.sp), p.mute)
            } else {
                Txt(mode, T.headline(24.sp), p.mute, minSize = 14.sp)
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
                    Modifier.weight(1f).fillMaxWidth().clip(Round10)
                        // B12: the selected blind (what the knob moves) is a glass zone with an
                        // accent hairline; the other sits bare on the field.
                        .background(if (sel) p.glass else Color.Transparent)
                        .then(if (sel) Modifier.border(1.5.dp, p.accent.copy(alpha = 0.7f), Round10) else Modifier)
                        .tap { c.selectBlind(i) }
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // The blind's name as a tile of its own, glyph and all, like every other tile.
                    Box(Modifier.width(118.dp).fillMaxHeight().clip(RoundedCornerShape(8.dp))) {
                        BarIcons.blind[b.name]?.let { TileGlyph(it, p.ink) }
                        Column(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 4.dp)) {
                            Txt(b.name, T.label(Sz.title), p.ink)
                            Txt(when {
                                moving -> "moving"
                                cur == null -> "unavailable"
                                else -> "${stopLabel(cur).lowercase()}${if (cur in 1..99) " open" else ""}"
                            }, T.body(Sz.sub), p.mute, minSize = 12.sp)
                        }
                    }
                    E.BLIND_STOPS.forEach { s ->
                        val atStop = cur != null && kotlin.math.abs(cur - s) <= 12 && E.BLIND_STOPS.minByOrNull { kotlin.math.abs(it - cur) } == s
                        val isTarget = target == s
                        Box(
                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                                .background(if (atStop) p.accent else p.glass)
                                .then(if (isTarget) Modifier.border(2.dp, p.ink, RoundedCornerShape(8.dp)) else Modifier)
                                .tap { c.setBlind(i, s) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Txt(stopLabel(s), T.label(20.sp), if (atStop) p.onAccent else p.ink, minSize = 15.sp)
                        }
                    }
                }
            }
        }
        Column(Modifier.width(176.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Gap)) {
            Chip("Open all", Modifier.weight(1f).fillMaxWidth(), icon = BarIcons.blindsOpen) { c.openBlinds() }
            Chip("Close all", Modifier.weight(1f).fillMaxWidth(), icon = BarIcons.blindsClosed) { c.closeBlinds() }
        }
    }
}

// ---- Lights --------------------------------------------------------------------------------

@Composable
fun LightsPage(e: EntityMap, ui: UiState, c: Controller) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            E.LAMPS.forEachIndexed { i, l ->
                val st = e[l.light]
                val on = st?.isOn == true
                val pct = st?.attrDouble("brightness")?.let { (it * 100 / 255).roundToInt() }
                Chip(l.name, Modifier.weight(1f).fillMaxHeight(),
                    sub = when { st == null || st.isUnavailable -> "unavailable"; on -> pct?.let { "$it%" } ?: "on"; else -> "off" },
                    look = if (on) ChipLook.LIT else ChipLook.PLAIN, icon = BarIcons.lamp[l.name],
                    level = if (on && pct != null) pct / 100f else null,
                    onLongClick = { c.openLight(i) }) { c.toggleLamp(i) }
            }
            Chip("All off", Modifier.weight(1f).fillMaxHeight(), look = ChipLook.OFF, icon = BarIcons.allOff) { c.lightsOff() }
        }
        Row(Modifier.weight(0.8f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            E.SCENES.forEachIndexed { i, s ->
                // No "selected" scene (B8 option B): the bar only knew what it last pressed, not what is on.
                Chip(s.name, Modifier.weight(if (s.name.length > 6) 1.3f else 1f).fillMaxHeight(),
                    icon = BarIcons.scene[s.name]) { c.scene(i) }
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
    val lock = e[E.LOCK]?.state
    val auto = e[E.AUTOMATIONS]?.isOn == true
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            E.TV_ACTIONS.forEachIndexed { i, a ->
                val lit = i == 0 && tvOn
                val isPlex = a.name == "Plex"
                Chip(a.name, Modifier.weight(1f).fillMaxHeight(),
                    sub = when {
                        i == 0 -> if (tvOn) "knob: ${settings.tvVolumeTarget.short}" else "off"
                        isPlex && px != null -> "open · hold browse"
                        else -> null
                    },
                    look = if (lit) ChipLook.LIT else ChipLook.PLAIN,
                    icon = BarIcons.tv[a.name],
                    onLongClick = if (isPlex && px != null) ({ c.openPlex() }) else null) { c.tvPress(a.button, a.name) }
            }
        }
        Row(Modifier.weight(0.72f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            Chip("Lock", Modifier.weight(1f).fillMaxHeight(),
                sub = when (lock) { "locked" -> "locked"; "unlocked" -> "unlocked"; null -> "unavailable"; else -> lock },
                look = if (lock == "unlocked" || lock == "jammed") ChipLook.WARN else ChipLook.PLAIN, icon = BarIcons.lock) { c.lockDoor() }
            HoldButton("Unlock", "hold", E.UNLOCK_HOLD_MS, Modifier.weight(1f).fillMaxHeight(), icon = BarIcons.unlock) { c.unlockDoorFromScreenHold() }
            Chip("Auto lights", Modifier.weight(1f).fillMaxHeight(), sub = if (auto) "on" else "paused",
                look = if (auto) ChipLook.SELECTED else ChipLook.PLAIN, icon = BarIcons.automations) { c.toggleAutomations() }
            if (px != null) {
                Chip("Plex Library", Modifier.weight(1.15f).fillMaxHeight(), sub = "On Deck · Movies · TV",
                    icon = androidx.compose.material.icons.Icons.Rounded.VideoLibrary) { c.openPlex() }
            }
        }
    }
}

// ---- Apps ----------------------------------------------------------------------------------

/** Installed-app lookup and launch, behind an interface so screenshots can fake it. */
interface AppsGateway {
    fun installed(t: AppTile): Boolean
    fun icon(t: AppTile): ImageBitmap?
    fun launch(t: AppTile): Boolean
}

@Composable
fun AppsPage(apps: List<AppTile>, gw: AppsGateway, c: Controller) {
    val p = LocalPalette.current
    // Only installed apps (B8 option C); Settings still lists every package.
    val shown = apps.filter { gw.installed(it) }
    if (shown.isEmpty()) {
        CenterBox(Modifier.fillMaxSize()) { Txt("No apps installed yet: set packages in Settings", T.label(18.sp), p.mute) }
        return
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        shown.forEach { t ->
            val ok = true
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(Round10).background(p.glass)
                    .tap(ok) { c.wake(); if (!gw.launch(t)) c.toast("Couldn't open ${t.label}") }
                    .alpha(if (ok) 1f else 0.42f)
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val icon = if (ok) gw.icon(t) else null
                if (icon != null) Image(icon, t.label, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
                else Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(p.sea), contentAlignment = Alignment.Center) {
                    Txt(t.label.take(1), T.headline(24.sp), p.onAccent)
                }
                Spacer(Modifier.height(8.dp))
                Txt(t.label, T.label(20.sp), p.ink, minSize = Sz.titleMin)
            }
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

