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
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.DarkMode
import cloud.baes.ultrabar.core.Page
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

/**
 * Media (v1.2.0, Bae 2026-12-18): Library first, then the favourite mixes, in one big row; under
 * it a slim rooms strip: BÆOLINK (music follows you), the four rooms (tap to join or leave, the
 * volume shows when joined) and Unjoin all. The direct Sets tile is gone: Sets lives in Library.
 */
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
            if (b != null && ui.pickIndex == null) {
                LibraryTile(Modifier.weight(1f).fillMaxHeight()) { c.openBrowser() }
            }
            E.MIXES.forEachIndexed { i, m ->
                MixTile(m.name, Modifier.weight(1f).fillMaxHeight(), playing = ui.lastMix == i && playing,
                    picked = ui.pickIndex == i) { c.playMix(i) }
            }
        }
        if (ui.pickIndex == null) RoomsStrip(e, c, Modifier.fillMaxWidth().height(50.dp))
    }
}

/** BÆOLINK toggle, room join pills and Unjoin all, one slim row. */
@Composable
private fun RoomsStrip(e: EntityMap, c: Controller, modifier: Modifier) {
    val p = LocalPalette.current
    val link = e[E.MUSIC_FOLLOWS]?.isOn == true
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        // BÆOLINK: the Astrion Zones card's wordmark toggle, small.
        Row(
            Modifier.fillMaxHeight().clip(Round12).background(p.mist).tap { c.toggleBaeoLink() }.padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            androidx.compose.foundation.text.BasicText(
                baeoWordmark("BÆOLINK"),
                style = T.wordmark(14.sp).copy(color = if (p.night) p.bg else p.ink),
                maxLines = 1,
            )
            MiniSwitch(link, onTrack = if (p.night) p.bg else p.accent, onKnob = if (p.night) p.accent else p.onAccent)
        }
        E.ROOMS.forEachIndexed { i, r ->
            val joined = c.roomJoined(i, e)
            val vol = c.roomVolume(i, e)?.let { (it * 100).roundToInt() }
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(Round12)
                    .background(if (joined) p.selected else p.surface)
                    .tapOrHold(onClick = { c.toggleRoom(i) }, onLongClick = { c.openRoomVolume(i) })
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(BarIcons.speaker, null, Modifier.size(17.dp), tint = if (joined) p.onSelected else p.mute)
                Txt(r.short, T.label(17.sp, FontWeight.Bold), if (joined) p.onSelected else p.ink, Modifier.weight(1f), minSize = 13.sp)
                Txt(if (joined) (vol?.toString() ?: "on") else "Join", T.label(15.sp, FontWeight.SemiBold), if (joined) p.onSelected else p.mute)
            }
        }
        Row(
            Modifier.fillMaxHeight().clip(Round12).background(p.blush).tap { c.unjoinAll() }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(BarIcons.unjoin, null, Modifier.size(18.dp), tint = p.onBlush)
            Txt("Unjoin all", T.label(15.sp, FontWeight.Bold), p.onBlush)
        }
    }
}

/**
 * Library (Bae, 2026-12-18): harbour tile with a crate of records drawn behind the name, three
 * vinyl discs fanned out of their sleeves, so it reads as "the whole collection", not one mix.
 */
@Composable
fun LibraryTile(modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val fg = p.onAccent
    Box(modifier.clip(Round12).background(p.harbour).tap(onClick = onClick)) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawRecordCrate(p) }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 8.dp, bottom = 11.dp)) {
            Txt("Library", T.label(19.sp, FontWeight.Bold), fg, minSize = 14.sp)
            Txt("Browse all", T.body(15.sp).copy(fontWeight = FontWeight.SemiBold), fg.copy(alpha = 0.85f), minSize = 12.sp)
        }
    }
}

/** A record crate in the top of the tile: three records standing up out of a crate, coloured labels showing. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRecordCrate(p: Palette) {
    val w = size.width; val h = size.height
    val r = (w * 0.21f).coerceAtMost(h * 0.16f)
    val vinyl = Color(0xFF121E24)
    val labels = listOf(p.blush, Color(0xFFE3E5B0), p.mist)
    val crateTop = h * 0.10f + r * 1.25f
    for (k in 0 until 3) {
        val c = androidx.compose.ui.geometry.Offset(w * (0.30f + 0.20f * k), h * 0.10f + r + r * 0.10f * (k % 2))
        drawCircle(vinyl, r, c)
        for (g in 1..3) drawCircle(Color.White.copy(alpha = 0.12f), r * (0.52f + 0.14f * g), c,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.03f))
        drawCircle(labels[k], r * 0.36f, c)
        drawCircle(vinyl, r * 0.07f, c)
    }
    // The crate's front, with a hand slot.
    val left = w * 0.10f; val cw = w * 0.80f; val ch = r * 1.05f
    drawRoundRect(Color(0xFF2F3E4C), topLeft = androidx.compose.ui.geometry.Offset(left, crateTop),
        size = androidx.compose.ui.geometry.Size(cw, ch), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r * 0.18f))
    drawRoundRect(Color.White.copy(alpha = 0.22f), topLeft = androidx.compose.ui.geometry.Offset(left + cw * 0.32f, crateTop + ch * 0.30f),
        size = androidx.compose.ui.geometry.Size(cw * 0.36f, ch * 0.22f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(ch * 0.11f))
}

/** A small on/off switch (Astrion BÆOLINK card): accent track when on. Display only; the row is the target. */
@Composable
fun MiniSwitch(on: Boolean, onTrack: Color? = null, onKnob: Color? = null) {
    val p = LocalPalette.current
    Box(
        Modifier.width(38.dp).height(22.dp).clip(RoundedCornerShape(50)).background(if (on) (onTrack ?: p.accent) else p.raised).padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(if (on) (onKnob ?: p.onAccent) else p.mute))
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
        modifier.clip(Round12).background(p.surface)
            .then(when {
                picked -> Modifier.border(2.5.dp, p.ink, Round12)
                playing -> Modifier.border(2.5.dp, p.accent, Round12)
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
                Brush.verticalGradient(0.40f to Color.Transparent, 0.74f to Color(0xB0121E24), 1f to Color(0xE6121E24)),
            ),
        )
        Txt(name, T.headline(20.sp), Color(0xFFEDF2EF), Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 8.dp, bottom = 8.dp), minSize = Sz.titleMin)
        if (playing) {
            Box(Modifier.align(Alignment.TopStart).padding(7.dp).clip(RoundedCornerShape(50)).background(p.accent).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Txt("Playing", T.label(11.sp, FontWeight.ExtraBold), p.onAccent)
            }
        }
    }
}

// ---- Climate + blinds ----------------------------------------------------------------------

private val HVAC = listOf("off" to "Off", "cool" to "Cool", "heat" to "Heat", "fan_only" to "Fan", "dry" to "Dry")
private val FAN = listOf("low" to "Low", "medium" to "Med", "high" to "High", "auto" to "Auto")

/**
 * Climate and the blinds on one full-width page (v1.2.0, Bae): the aircon card on the left
 * (setpoint ring, inside temperature, mode and fan as Astrion segmented controls) and the blinds
 * card on the right. The knob turns whatever was touched last: the setpoint (Page.CLIMATE) or the
 * picked blind (Page.BLINDS); the focused card carries a thin accent edge and a "knob" hint.
 */
@Composable
fun ClimatePage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    val ac = e[E.CLIMATE]
    val sp = ui.setpoint ?: ac?.attrDouble("temperature")
    val inside = ac?.attrDouble("current_temperature")
    val mode = ac?.state ?: "unavailable"
    val fan = ac?.attrString("fan_mode")
    val balconyOpen = e[E.BALCONY_DOOR]?.isOn == true
    val knobOnBlinds = ui.page == Page.BLINDS
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        // Aircon card
        Row(
            Modifier.weight(1.2f).fillMaxHeight().clip(Round16).background(p.surface)
                .then(if (!knobOnBlinds) Modifier.border(1.5.dp, p.accent.copy(alpha = 0.55f), Round16) else Modifier)
                .tap { c.focusClimate() }
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SetpointDial(sp, pending = ui.setpoint != null, modeLabel(mode), Modifier.fillMaxHeight().aspectRatio(1f))
            Column(Modifier.width(118.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Txt("INSIDE", T.eyebrow(), p.mute)
                    Txt(inside?.let { fmtTemp(it) } ?: "--", T.reading(40.sp), p.ink)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (balconyOpen) {
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(p.blush).padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(BarIcons.balcony, null, Modifier.size(14.dp), tint = p.onBlush)
                            Txt("Balcony open", T.label(12.sp, FontWeight.Bold), p.onBlush)
                        }
                    } else {
                        Txt("Balcony shut", T.body(15.sp), p.mute)
                    }
                    if (!knobOnBlinds) KnobHint("knob: setpoint")
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Eyebrow("Mode")
                Segmented(HVAC.map { (k, l) -> l to BarIcons.hvac[k] }, HVAC.indexOfFirst { it.first == mode }.takeIf { it >= 0 },
                    Modifier.fillMaxWidth().weight(1f), textSize = 18.sp) { c.setHvac(HVAC[it].first) }
                Spacer(Modifier.height(2.dp))
                Eyebrow("Fan speed")
                Segmented(FAN.map { (k, l) -> l to BarIcons.fan[k] }, FAN.indexOfFirst { it.first == fan }.takeIf { it >= 0 },
                    Modifier.fillMaxWidth().weight(1f), textSize = 18.sp) { c.setFan(FAN[it].first) }
            }
        }
        BlindsCard(e, ui, c, knobOnBlinds, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun KnobHint(text: String) {
    val p = LocalPalette.current
    Box(Modifier.clip(RoundedCornerShape(50)).background(p.raised).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Txt(text, T.label(13.sp), p.mute)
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
            val stroke = 10.dp.toPx()
            val inset = stroke / 2
            val s = Size(size.minDimension - stroke, size.minDimension - stroke)
            val o = Offset((size.width - s.width) / 2, (size.height - s.height) / 2).let { if (it.x < inset) Offset(inset, inset) else it }
            drawArc(p.raised, 135f, 270f, false, o, s, style = Stroke(stroke, cap = StrokeCap.Round))
            if (sp != null) drawArc(if (pending) p.sea else p.accent, 135f, 270f * frac, false, o, s, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (sp != null) {
                Txt(fmtTemp(sp), T.bigLight(40.sp), p.ink)
                Txt("SET", T.eyebrow(), p.mute)
            } else {
                Txt(mode, T.headline(20.sp), p.mute, minSize = 14.sp)
            }
        }
    }
}

/** The two blinds: name, where it is, and a segmented row of stops; Open all / Close all on top. */
@Composable
private fun BlindsCard(e: EntityMap, ui: UiState, c: Controller, knobOnBlinds: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    Column(
        modifier.clip(Round16).background(p.surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Eyebrow("Blinds", Modifier.weight(1f))
            SmallPill("Open all", BarIcons.blindsOpen, big = true) { c.openBlinds() }
            SmallPill("Close all", BarIcons.blindsClosed, big = true) { c.closeBlinds() }
        }
        E.BLINDS.forEachIndexed { i, b ->
            val cur = c.blindOpenPct(i)
            val target = ui.blindTargets[i]
            val sel = knobOnBlinds && ui.selectedBlind == i
            val moving = e[b.cover]?.state.let { it == "opening" || it == "closing" }
            Row(
                Modifier.weight(1f).fillMaxWidth().clip(Round12)
                    .then(if (sel) Modifier.border(1.5.dp, p.accent.copy(alpha = 0.7f), Round12) else Modifier)
                    .tap { c.selectBlind(i) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.width(132.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(if (sel) p.accent else p.raised), contentAlignment = Alignment.Center) {
                        BarIcons.blind[b.name]?.let { Icon(it, null, Modifier.size(18.dp), tint = if (sel) p.onAccent else p.mute) }
                    }
                    Column {
                        Txt(b.name, T.label(21.sp, FontWeight.Bold), p.ink, minSize = 15.sp)
                        Txt(when {
                            moving -> "Moving"
                            cur == null -> "Unavailable"
                            sel -> "knob · ${stopLabel(cur)}"
                            else -> stopLabel(cur)
                        }, T.body(14.sp).copy(fontWeight = FontWeight.SemiBold), if (sel) p.accent else p.mute, minSize = 11.sp)
                    }
                }
                val stops = E.BLIND_STOPS
                val at = cur?.let { c0 -> stops.minByOrNull { kotlin.math.abs(it - c0) }?.takeIf { kotlin.math.abs(it - c0) <= 12 } }
                Segmented(
                    stops.map { stopShort(it) to null },
                    (target ?: at)?.let { stops.indexOf(it) }?.takeIf { it >= 0 },
                    Modifier.weight(1f).fillMaxHeight(),
                    textSize = 19.sp,
                ) { c.selectBlind(i); c.setBlind(i, stops[it]) }
            }
        }
    }
}

private fun stopShort(openPct: Int): String = when (openPct) { 0 -> "Shut"; 100 -> "Open"; else -> "$openPct" }

/** A small rounded action (Open all, Library, Search): icon + label on `raised`. */
@Composable
fun SmallPill(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier = Modifier, big: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier.fillMaxHeight().clip(RoundedCornerShape(50)).background(p.raised).tap(onClick = onClick)
            .padding(horizontal = if (big) 18.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (big) 8.dp else 6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(if (big) 20.dp else 15.dp), tint = if (big) p.ink else p.mute)
        Txt(label, T.label(if (big) 16.sp else 13.sp, FontWeight.Bold), p.ink)
    }
}

// ---- Lights --------------------------------------------------------------------------------

/**
 * A scene pill's ground: its colour washed into the card colour by Day (pastels, so the sea glass
 * "Bae" scene doesn't vanish into the sea glass ground) and into the ground at Night.
 */
internal fun sceneTint(col: Color, p: Palette): Color =
    if (p.night) androidx.compose.ui.graphics.lerp(p.bg, col, 0.30f) else androidx.compose.ui.graphics.lerp(p.surface, col, 0.40f)

internal fun sceneDotColor(name: String, fallback: Color): Color = when (name.lowercase()) {
    "bae" -> Color(0xFF8CBDB5)
    "white" -> Color(0xFFFFF1D6)
    "tokyo" -> Color(0xFFE0408A)
    "miami" -> Color(0xFF2EC4B6)
    "santorini" -> Color(0xFF4B89F0)
    "soho" -> Color(0xFFD9415A)
    "night" -> Color(0xFF8FB3C2) // Night harbour (was caramel #D9A74A: no orange/brown in Sea glass)
    else -> fallback
}

/**
 * Lights, full width (v1.2.0): one row of lamp tiles (tap = on/off, hold = the light popup),
 * All off at the end, and the scenes as Astrion pills under a SCENES eyebrow.
 */
@Composable
fun LightsPage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            E.LAMPS.forEachIndexed { i, l ->
                val st = e[l.light]
                val on = st?.isOn == true
                val pct = st?.attrDouble("brightness")?.let { (it * 100 / 255).roundToInt() }
                Chip(
                    l.name,
                    Modifier.weight(1f).fillMaxHeight(),
                    sub = when { st == null || st.isUnavailable -> "Unavailable"; on -> pct?.let { "$it%" } ?: "On"; else -> "Off" },
                    look = if (on) ChipLook.LIT else ChipLook.PLAIN,
                    titleSize = 18,
                    icon = BarIcons.lamp[l.name],
                    onLongClick = { c.openLight(i) },
                ) { c.toggleLamp(i) }
            }
            Chip("All off", Modifier.weight(1f).fillMaxHeight(), look = ChipLook.WARN, titleSize = 18, icon = BarIcons.allOff, sub = "Club") { c.lightsOff() }
        }
        Column(Modifier.height(78.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Eyebrow("Scenes · hold a light for brightness and colour")
            // Content-width pills from the left (Bae: "they don't need to fill the row").
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Scenes are not cards (Bae, 2026-12-18): the phone widget's lights pill instead, a
                // fully round pill tinted with the scene's own colour and a solid disc of it, so the
                // row reads as colours to pick, not more lamps.
                E.SCENES.forEachIndexed { i, s ->
                    val col = sceneDotColor(s.name, p.accent)
                    Row(
                        Modifier.fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(sceneTint(col, p))
                            .tap { c.scene(i) }
                            .padding(start = 7.dp, end = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(col))
                        Txt(s.name, T.label(17.sp, FontWeight.Bold), p.ink, minSize = 12.sp)
                    }
                }
            }
        }
    }
}

// ---- TV ------------------------------------------------------------------------------------

/**
 * TV, full width (v1.2.0, Bae): the TV buttons as small tiles in a block on the left, and the
 * rest of the page is Plex: On Deck posters (tap one to play it on the TV), or the full Plex
 * browser once opened (Library, Search, or the Plex button's hold).
 */
@Composable
fun TvPage(e: EntityMap, ui: UiState, c: Controller, settings: Settings = Settings()) {
    val px = c.plex
    val ps = px?.state?.collectAsState()?.value
    val tvOn = e[E.TV]?.state.let { it != null && it != "off" && it != "unavailable" && it != "standby" }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        TvButtons(tvOn, settings, px != null, c, if (px != null) Modifier.width(330.dp).fillMaxHeight() else Modifier.fillMaxSize())
        if (px != null && ps != null) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (ps.open && ui.pickIndex == null) PlexPanel(px, ps, c) else PlexPreview(px, ps, c)
            }
        }
    }
}

@Composable
private fun TvButtons(tvOn: Boolean, settings: Settings, plex: Boolean, c: Controller, modifier: Modifier) {
    val rows = E.TV_GRID.chunked(2)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Gap)) {
        rows.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                row.forEach { name ->
                    if (name == "TV sound") {
                        SmallTile("TV sound", BarIcons.tvSound, Modifier.weight(1f).fillMaxHeight(), sub = "Sonos to TV") { c.sonosTvUngroup() }
                        return@forEach
                    }
                    val a = E.TV_ACTIONS.first { it.name == name }
                    val isTvOn = a.button == E.TV_ON
                    val isPlex = a.name == "Plex"
                    SmallTile(
                        a.name,
                        BarIcons.tv[a.name],
                        Modifier.weight(1f).fillMaxHeight(),
                        sub = when {
                            isTvOn -> if (tvOn) "On · knob ${settings.tvVolumeTarget.short}" else "Off"
                            isPlex && plex -> "Hold: library"
                            else -> null
                        },
                        look = when {
                            isTvOn && tvOn -> ChipLook.SELECTED
                            a.name == "TV off" -> ChipLook.OFF
                            else -> ChipLook.PLAIN
                        },
                        onLongClick = if (isPlex && plex) ({ c.openPlex() }) else null,
                    ) { c.tvPress(a.button, a.name) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A compact tile: icon disc and name side by side, an optional second line. */
@Composable
fun SmallTile(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    modifier: Modifier,
    sub: String? = null,
    look: ChipLook = ChipLook.PLAIN,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val (bg, fg, subFg) = chipColors(look, p)
    val disc = when (look) {
        ChipLook.SELECTED, ChipLook.ACCENT -> p.onSelected.copy(alpha = 0.18f)
        ChipLook.OFF -> p.blush
        ChipLook.LIT -> p.lightOn
        else -> p.raised
    }
    val discFg = when (look) {
        ChipLook.SELECTED, ChipLook.ACCENT -> p.onSelected
        ChipLook.OFF -> p.onBlush
        ChipLook.LIT -> p.onLightOn
        else -> p.mute
    }
    Row(
        modifier.clip(Round12).background(bg).tapOrHold(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Box(Modifier.size(32.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = discFg)
        }
        Column(Modifier.weight(1f)) {
            Txt(title, T.label(16.sp, FontWeight.Bold), fg, minSize = 12.sp)
            if (sub != null) Txt(sub, T.body(14.sp).copy(fontWeight = FontWeight.SemiBold), subFg, minSize = 11.sp)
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
fun AppsPage(
    e: EntityMap,
    @Suppress("UNUSED_PARAMETER") apps: List<AppTile>,
    gw: AppsGateway,
    c: Controller,
    dayMode: Boolean = true,
    onDayMode: (Boolean) -> Unit = {},
) {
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
        // Day mode (Bae, 2026-12-18): on = Day colours by day, Night after dark (baeo_night);
        // off = Night colours all the time. Same setting as Settings > Bar & Display, kept in prefs.
        Chip(
            "Day mode",
            Modifier.weight(1f).fillMaxHeight(),
            sub = if (dayMode) "On · Night after dark" else "Off · Night all day",
            look = if (dayMode) ChipLook.SELECTED else ChipLook.PLAIN,
            icon = if (dayMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
        ) {
            c.touch()
            onDayMode(!dayMode)
            c.toast(if (dayMode) "Day mode off: Night colours all day" else "Day mode on")
        }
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

