package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.AppTile
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.core.fmtTemp
import cloud.baes.ultrabar.ha.EntityMap
import kotlin.math.roundToInt

/*
 * The pages, each drawn straight on the 1424 x 280 canvas (with Bae's changes
 * of 2026-12-18). Left tiles sit on seven columns of 100, 16 apart, from 24 to 820.
 */

private fun col(i: Int) = 24 + 116 * i

// ---- Media ---------------------------------------------------------------------------------

/** Media: where it plays on top, then Library and the shortcuts. The player is beside it ([NowPlaying]). */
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
    if (ui.pickIndex != null) {
        Row(Modifier.at(24, 86, 796, 28), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt("Playlists", T.title(), p.ink)
            Txt("Turn to choose, press to play, hold to close", T.small(), p.mute)
        }
    } else Zones(e, c)
    if (b != null && ui.pickIndex == null) LibraryTile(Modifier.at(col(0), 140, 100, 128)) { c.openBrowser() }
    E.MIXES.forEachIndexed { i, m ->
        MixTile(m.name, Modifier.at(col(i + 1), 140, 100, 128), playing = ui.lastMix == i && playing, picked = ui.pickIndex == i) { c.playMix(i) }
    }
}

/** BÆOLINK (music follows you), the four rooms as one track where any number can be lit, and Unjoin. */
@Composable
private fun Zones(e: EntityMap, c: Controller) {
    val p = LocalPalette.current
    Row(
        Modifier.at(24, 76, 160, 48).clip(Round12).background(p.raised).tap { c.toggleBaeoLink() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    ) {
        Txt("BÆOLINK", T.wordmark(13.sp).copy(fontWeight = FontWeight.Bold, letterSpacing = 0.12.em), p.ink)
        MiniSwitch(e[E.MUSIC_FOLLOWS]?.isOn == true)
    }
    Track(Modifier.at(200, 76, 504, 48), ground = true) {
        E.ROOMS.forEachIndexed { i, r ->
            val joined = c.roomJoined(i, e)
            val vol = c.roomVolume(i, e)?.let { (it * 100).roundToInt() }
            Segment(joined, onClick = { c.toggleRoom(i) }, onLongClick = { c.openRoomVolume(i) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(r.short, T.name(joined), if (joined) p.onInk else p.ink)
                    if (joined && vol != null) Txt("$vol", T.name(true), p.onInk)
                }
            }
        }
    }
    Box(Modifier.at(720, 76, 100, 48).clip(Round12).background(p.grey).tap { c.unjoinAll() }, contentAlignment = Alignment.Center) {
        IconLabel("Unjoin", BarIcons.unjoin)
    }
}

/** Library: a crate of records in a fine outline on the page itself, "the whole collection" next to the covers. */
@Composable
fun LibraryTile(modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.clip(Round12).border(1.25.dp, p.ink.copy(alpha = 0.30f), Round12).tap(onClick = onClick)) {
        Canvas(Modifier.align(Alignment.TopCenter).padding(top = 24.dp).size(84.dp, 46.dp)) { drawRecordCrate(p) }
        Txt("Library", T.name(), p.ink, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp))
    }
}

/** Three records standing up out of a crate, coloured labels showing, centred in the canvas. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRecordCrate(p: Palette) {
    val r = minOf(size.width * 0.235f, size.height / 2.3f)
    val vinyl = if (p.night) Color(0xFF46535A) else Color(0xFF121E24)
    val labels = listOf(p.blush, Color(0xFFE3E5B0), p.mist)
    val top = (size.height - r * 2.3f) / 2
    for (k in 0 until 3) {
        val c = Offset(size.width / 2 + r * 0.95f * (k - 1), top + r + r * 0.10f * (k % 2))
        drawCircle(vinyl, r, c)
        for (g in 1..3) drawCircle(Color.White.copy(alpha = 0.14f), r * (0.46f + 0.15f * g), c, style = Stroke(width = r * 0.035f))
        drawCircle(labels[k], r * 0.36f, c)
        drawCircle(vinyl, r * 0.07f, c)
    }
    // The crate's front, with a hand slot.
    val cw = r * 4.1f; val left = (size.width - cw) / 2; val crateTop = top + r * 1.22f; val ch = r * 1.08f
    drawRoundRect(if (p.night) p.harbour else Color(0xFF2F3E4C), topLeft = Offset(left, crateTop), size = Size(cw, ch),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r * 0.18f))
    drawRoundRect((if (p.night) p.bg else Color.White).copy(alpha = if (p.night) 0.45f else 0.24f), topLeft = Offset(left + cw * 0.32f, crateTop + ch * 0.32f),
        size = Size(cw * 0.36f, ch * 0.22f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(ch * 0.11f))
}

/** A small on/off switch. Display only; its key is the target. */
@Composable
fun MiniSwitch(on: Boolean) {
    val p = LocalPalette.current
    Box(
        Modifier.size(40.dp, 24.dp).clip(RoundPill).background(if (on) p.accent else p.wellPanel).padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(18.dp).clip(CircleShape).background(if (on) p.onAccent else p.mute)) }
}

/** A mix shortcut: its cover under an even dark veil, the name in the middle. Playing = a fine accent outline, picked with the knob = a light one. */
@Composable
fun MixTile(name: String, modifier: Modifier, playing: Boolean, picked: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val art = MixArt.res(name)
    Box(
        modifier.clip(Round12)
            .then(if (picked) Modifier.border(2.5.dp, p.ink, Round12) else if (playing) Modifier.border(2.dp, Color(0xFF8CBDB5), Round12) else Modifier)
            .tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) Image(painterResource(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else GeneratedTile(name, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Color(0x800E1214)))
        Txt(name, T.cover(), Color.White, Modifier.padding(horizontal = 6.dp), minSize = 14.sp)
    }
}

// ---- Climate + blinds ----------------------------------------------------------------------

private val HVAC = listOf("off" to "Off", "cool" to "Cool", "heat" to "Heat", "fan_only" to "Fan", "dry" to "Dry")
private val FAN = listOf("low" to "Low", "medium" to "Med", "high" to "High", "auto" to "Auto")

/**
 * Climate in a panel, the blinds on the page beside it, all on the same two rows. The knob turns
 * whatever was touched last: the setpoint (Page.CLIMATE) or the picked blind (Page.BLINDS), whose
 * title then carries the accent dot.
 */
@Composable
fun ClimatePage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    val ac = e[E.CLIMATE]
    val mode = ac?.state ?: "unavailable"
    val fan = ac?.attrString("fan_mode")
    Plate(Modifier.at(24, 76, 796, 192).clip(Round16).tap { c.focusClimate() })
    SetpointDial(ui.setpoint ?: ac?.attrDouble("temperature"), ac?.attrDouble("current_temperature"), pending = ui.setpoint != null, mode, Modifier.at(40, 92, 160, 160))
    Eyebrow("Mode", Modifier.at(276, 92))
    Segmented(HVAC.map { (k, l) -> l to BarIcons.hvac[k] }, HVAC.indexOfFirst { it.first == mode }.takeIf { it >= 0 }, Modifier.at(276, 116, 528, 48)) { c.setHvac(HVAC[it].first) }
    Eyebrow("Fan speed", Modifier.at(276, 180))
    Segmented(FAN.map { it.second to null }, FAN.indexOfFirst { it.first == fan }.takeIf { it >= 0 }, Modifier.at(276, 204, 424, 48)) { c.setFan(FAN[it].first) }
    // A reading, not a control, so no well.
    val open = e[E.BALCONY_DOOR]?.isOn == true
    Eyebrow("Balcony", Modifier.at(720, 180))
    Row(Modifier.at(720, 204, 84, 48), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BarIcon(BarIcons.door, 18, if (open) p.rose else p.mute)
        Txt(if (open) "Open" else "Shut", T.name(open), if (open) p.rose else p.ink)
    }

    E.BLINDS.forEachIndexed { i, b -> BlindRow(i, b, 92 + 88 * i, e, ui, c, knob = ui.page == Page.BLINDS && ui.selectedBlind == i) }
    Txt("ALL BLINDS", T.section().copy(textAlign = TextAlign.Center, letterSpacing = 0.10.em), p.mute, Modifier.at(1284, 92, 120, 16))
    WellKey("Open", BarIcons.blindsOpen, Modifier.at(1288, 116, 112, 48), ground = true) { c.openBlinds() }
    WellKey("Close", BarIcons.blindsClosed, Modifier.at(1288, 204, 112, 48), ground = true) { c.closeBlinds() }
}

/** What it's set to, filling the ring; what it is inside, in the gap and as the dot on the same scale. */
@Composable
private fun SetpointDial(sp: Double?, inside: Double?, pending: Boolean, mode: String, modifier: Modifier) {
    val p = LocalPalette.current
    fun frac(t: Double) = ((t - E.SETPOINT_MIN) / (E.SETPOINT_MAX - E.SETPOINT_MIN)).toFloat().coerceIn(0f, 1f)
    val off = mode == "off" || mode == "unavailable"
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            ring(p.ringTrack, if (pending) p.sea else p.accent, if (off) null else sp?.let(::frac))
            if (inside != null) {
                val r = (size.minDimension - 8.dp.toPx()) / 2
                val a = Math.toRadians((135f + 270f * frac(inside)).toDouble())
                val at = Offset(center.x + r * kotlin.math.cos(a).toFloat(), center.y + r * kotlin.math.sin(a).toFloat())
                drawCircle(p.surface, 7.dp.toPx(), at)
                drawCircle(p.ink, 4.dp.toPx(), at)
            }
        }
        Txt(
            sp?.let { fmtTemp(it) } ?: "--", T.number(60).copy(textAlign = TextAlign.Center), if (off || sp == null) p.mute else p.ink,
            Modifier.align(Alignment.Center).absoluteNudge(4).width(132.dp), minSize = 40.sp,
        )
        if (inside != null) Row(Modifier.align(Alignment.BottomCenter).height(18.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Txt("Inside", T.small(), p.mute)
            Txt(fmtTemp(inside), T.small(FontWeight.Bold), p.ink)
        }
    }
}

/** The degree sign hangs off to the right, so the digits look centred only when pushed back. */
private fun Modifier.absoluteNudge(x: Int) = this.then(Modifier.at(x, -2))

/** One blind: its name, then the stops. Where it is gets words only when no stop is lit. */
@Composable
private fun BlindRow(i: Int, b: E.Blind, y: Int, e: EntityMap, ui: UiState, c: Controller, knob: Boolean) {
    val p = LocalPalette.current
    val cur = c.blindOpenPct(i)
    val moving = e[b.cover]?.state.let { it == "opening" || it == "closing" }
    val stops = E.BLIND_STOPS
    val at = cur?.let { c0 -> stops.minByOrNull { kotlin.math.abs(it - c0) }?.takeIf { kotlin.math.abs(it - c0) <= 12 } }
    val chosen = (ui.blindTargets[i] ?: at)?.let { stops.indexOf(it) }?.takeIf { it >= 0 }
    Box(Modifier.at(868, y - 8, 388, 32).clip(Round8).tap { c.selectBlind(i) }) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (knob) Box(Modifier.size(6.dp).clip(CircleShape).background(p.accent))
            Eyebrow(b.name, color = if (knob) p.accent else null)
        }
        val where = when { moving -> "Moving"; cur == null -> "Unavailable"; chosen == null -> "$cur%"; else -> null }
        if (where != null) Txt(where, T.small(), p.mute, Modifier.align(Alignment.CenterEnd))
    }
    Segmented(stops.map { stopShort(it) to null }, chosen, Modifier.at(868, y + 24, 388, 48), ground = true) { c.selectBlind(i); c.setBlind(i, stops[it]) }
}

private fun stopShort(openPct: Int): String = when (openPct) { 0 -> "Shut"; 100 -> "Open"; else -> "$openPct" }

// ---- Lights --------------------------------------------------------------------------------

/**
 * A scene pill's ground: its colour washed into the card colour by Day (pastels, so the sea glass
 * "Bae" scene doesn't vanish into the sea glass ground) and into the ground at Night.
 */
internal fun sceneTint(col: Color, p: Palette): Color =
    if (p.night) androidx.compose.ui.graphics.lerp(p.bg, col, 0.26f) else androidx.compose.ui.graphics.lerp(p.surface, col, 0.34f)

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
 * Lights: the Club on the left, scenes over its lamps with Club off last, and the other rooms in a
 * panel. Tap = on/off, hold = the light on its own; Bedroom, Bathroom and Office turn off what's on there.
 */
@Composable
fun LightsPage(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    Eyebrow("Scenes", Modifier.at(24, 92))
    Row(Modifier.at(120, 76, 700, 48), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        E.SCENES.forEachIndexed { i, s ->
            val tone = sceneDotColor(s.name, p.accent)
            Row(
                Modifier.fillMaxHeight().clip(RoundPill).background(sceneTint(tone, p)).tap { c.scene(i) }.padding(start = 18.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(16.dp).clip(CircleShape).background(tone))
                Txt(s.name, T.name(), p.ink)
            }
        }
    }
    for (i in 0 until E.CLUB_LAMPS) LampKey(i, e, c, Modifier.at(col(i), 140, 100, 128))
    DiscKey("Club off", BarIcons.power, null, Modifier.at(col(6), 140, 100, 128), ground = p.grey, strong = true) { c.lightsOff() }

    Plate(Modifier.at(852, 76, 548, 192))
    Eyebrow("Rooms", Modifier.at(868, 92))
    Row(Modifier.at(868, 124, 516, 128), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val m = Modifier.weight(1f).fillMaxHeight()
        for (i in E.CLUB_LAMPS until E.LAMPS.size) LampKey(i, e, c, m)
        E.LIGHT_AREAS.forEachIndexed { i, a ->
            DiscKey(a.name, BarIcons.area[a.name], if (a.lights.any { e[it]?.isOn == true }) p.lightOn else null, m,
                gone = a.lights.all { e[it]?.isUnavailable != false }) { c.areaLightsOff(i) }
        }
    }
}

@Composable
private fun LampKey(i: Int, e: EntityMap, c: Controller, modifier: Modifier) {
    val p = LocalPalette.current
    val l = E.LAMPS[i]
    val st = e[l.light]
    DiscKey(
        l.name, BarIcons.lamp[l.name],
        if (st?.isOn == true) litColor(st.attrDoubleList("hs_color").orEmpty(), p.lightOn) else null,
        modifier,
        ground = if (i < E.CLUB_LAMPS) p.raised else null,
        gone = st == null || st.isUnavailable,
        onLongClick = { c.openLight(i) },
    ) { c.toggleLamp(i) }
}

/**
 * What colour a lit lamp's icon takes: the lamp's own when it is clearly a colour, the house
 * yellow for whites and anything between orange and yellow (no orange in Sea glass).
 */
internal fun litColor(hs: List<Double>, yellow: Color): Color {
    val (h, sat) = if (hs.size >= 2) hs[0] to hs[1] else return yellow
    return if (sat < 30 || h in 8.0..65.0) yellow else Color.hsv((h % 360).toFloat(), 0.62f, 0.96f)
}

// ---- TV ------------------------------------------------------------------------------------

/**
 * TV: the two Serifs, the speaker and the apps on the left, Plex in its panel. Opening the Plex
 * browser swaps the left side for its controls, so the posters never move or shrink.
 */
@Composable
fun TvPage(e: EntityMap, ui: UiState, c: Controller, @Suppress("UNUSED_PARAMETER") settings: Settings = Settings()) {
    val px = c.plex
    val ps = px?.state?.collectAsState()?.value
    val browsing = px != null && ps != null && ps.open && ui.pickIndex == null
    if (!browsing) TvButtons(e, px != null, c)
    if (px != null && ps != null) {
        Plate(Modifier.at(452, 76, 948, 192))
        if (browsing) PlexPanel(px, ps, c) else PlexPreview(px, ps, c)
    }
}

/** The Astrion remote's coloured key for each app, so the two match (blue, red and yellow, 2026-12-18). */
private val remoteKey = mapOf("ABC" to Color(0xFF3D7BE0), "BBC" to Color(0xFFD93A4A), "Plex" to Color(0xFFF2C744))

/** Lit = on. The pictures are the real things: Samsung's Serif twice (the bedroom's is smaller) and a Sonos. */
@Composable
private fun TvButtons(e: EntityMap, plex: Boolean, c: Controller) {
    val p = LocalPalette.current
    val club = E.clubTvOn(e)
    val bed = E.bedTvOn(e)
    val sound = isTvAudioInput(E.shownPlayer(e))
    TvThing("Club TV", 24, club, gone = e[E.TV]?.isUnavailable != false, { drawSerif(112.dp.toPx(), club, p) }) { c.toggleClubTv() }
    TvThing("Bed TV", 166, bed, gone = E.BED_TV.all { e[it]?.isUnavailable != false }, { drawSerif(92.dp.toPx(), bed, p) }) { c.toggleBedTv() }
    TvThing("TV sound", 308, sound, gone = false, { drawSonos(sound, p) }) { c.sonosTvUngroup() }
    listOf("ABC", "BBC", "Plex").forEachIndexed { i, name ->
        val key = remoteKey.getValue(name)
        Box(
            Modifier.at(24 + 142 * i, 204, 112, 48).clip(Round12).border(1.dp, p.ink.copy(alpha = if (p.night) 0.16f else 0.22f), Round12)
                .tapOrHold(onClick = { c.tvPress(E.TV_ACTIONS.first { it.name == name }.button, name) }, onLongClick = if (plex && name == "Plex") ({ c.openPlex() }) else null)
                .drawBehind { val w = 4.dp.toPx(); drawRect(key, Offset(0f, size.height - w), Size(size.width, w)) }
                .padding(bottom = 3.dp),
            contentAlignment = Alignment.Center,
        ) { Txt(name, T.cover().copy(fontSize = 20.sp, lineHeight = 26.sp), p.ink) }
    }
}

/** A drawing standing on the line y 162, with its name under it. The whole column is the target. */
@Composable
private fun TvThing(name: String, x: Int, on: Boolean, gone: Boolean, draw: DrawScope.() -> Unit, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.at(x - 4, 80, 120, 112).clip(Round12).tap(onClick = onClick)) {
        Canvas(Modifier.at(4, 4, 112, 78)) { draw() }
        Txt(name, T.name(), if (on && !gone) p.ink else p.mute, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
    }
}

/**
 * Samsung's Serif from the front: the frame is a capital I, so its top and bottom edges flare out
 * past the sides like a serif, and it stands on slim splayed legs. [w] = its width.
 */
private fun DrawScope.drawSerif(w: Float, on: Boolean, p: Palette) {
    val u = w / 112f
    val h = 62f * u; val leg = 13f * u
    val x0 = (size.width - w) / 2; val y0 = size.height - leg - h
    val shell = if (on) (if (p.night) Color(0xFFD9E2DE) else Color.White) else (if (p.night) Color(0xFF7F8C8B) else Color(0xFFF1F5F3))
    val edge = if (p.night) Color(0xFF12181A) else Color(0xFF33444A)
    // Legs first, so the frame sits on them.
    for (s in listOf(-1, 1)) {
        val lx = size.width / 2 + s * w * 0.33f
        drawLine(if (p.night) shell else edge, Offset(lx, y0 + h - 1), Offset(lx + s * 5f * u, size.height - 1.5f * u), 2.4f * u, StrokeCap.Round)
    }
    val inset = 4.5f * u; val cap = 2.6f * u; val flare = 9f * u
    val l = x0; val r = x0 + w; val t = y0; val b = y0 + h
    val frame = Path().apply {
        moveTo(l, t); lineTo(r, t); lineTo(r, t + cap)
        quadraticTo(r - inset, t + cap, r - inset, t + cap + flare)
        lineTo(r - inset, b - cap - flare)
        quadraticTo(r - inset, b - cap, r, b - cap)
        lineTo(r, b); lineTo(l, b); lineTo(l, b - cap)
        quadraticTo(l + inset, b - cap, l + inset, b - cap - flare)
        lineTo(l + inset, t + cap + flare)
        quadraticTo(l + inset, t + cap, l, t + cap)
        close()
    }
    drawPath(frame, shell)
    if (!p.night) drawPath(frame, edge.copy(alpha = 0.55f), style = Stroke(1f))
    val m = 4.5f * u
    val scr = Rect(l + inset + m, t + cap + m, r - inset - m, b - cap - m)
    if (on) drawRoundRect(Brush.linearGradient(listOf(Color(0xFFA9D3CB), Color(0xFF4F8279)), scr.topLeft, scr.bottomRight), scr.topLeft, scr.size, CornerRadius(1.5f * u))
    else drawRoundRect(Color(0xFF14181B), scr.topLeft, scr.size, CornerRadius(1.5f * u))
}

/** A Sonos One: a soft-cornered box, fine grille all the way round, touch controls and a light on top. */
private fun DrawScope.drawSonos(on: Boolean, p: Palette) {
    val u = 1.dp.toPx()
    val w = 48 * u; val h = 70 * u
    val l = (size.width - w) / 2; val t = size.height - h
    val shell = if (on) (if (p.night) Color(0xFFD9E2DE) else Color.White) else (if (p.night) Color(0xFF7F8C8B) else Color(0xFFF1F5F3))
    val dark = Color(0xFF14181B)
    drawRoundRect(shell, Offset(l, t), Size(w, h), CornerRadius(9 * u))
    if (!p.night) drawRoundRect(Color(0xFF33444A).copy(alpha = 0.55f), Offset(l, t), Size(w, h), CornerRadius(9 * u), style = Stroke(1f))
    // The seam under the touch panel, its three controls, and the light.
    drawLine(dark.copy(alpha = 0.30f), Offset(l + 1, t + 11 * u), Offset(l + w - 1, t + 11 * u), 1f)
    for (k in -1..1) drawCircle(dark.copy(alpha = 0.55f), (if (k == 0) 1.6f else 1.1f) * u, Offset(size.width / 2 + k * 8 * u, t + 5.5f * u))
    // The grille: even rows of pinholes, with the name plate left clear.
    val pitch = 3.2f * u
    var y = t + 15.5f * u
    while (y < t + h - 5 * u) {
        var x = l + 5.2f * u
        while (x <= l + w - 5 * u) {
            val plate = y > t + 35 * u && y < t + 43 * u && x > l + 13 * u && x < l + w - 13 * u
            if (!plate) drawCircle(dark.copy(alpha = 0.42f), 0.85f * u, Offset(x, y))
            x += pitch
        }
        y += pitch
    }
    drawRoundRect(if (on) Color(0xFF1F4F48) else dark.copy(alpha = 0.7f), Offset(size.width / 2 - 8 * u, t + 38 * u), Size(16 * u, 2.4f * u), CornerRadius(1.2f * u))
}

// ---- BÆOHUB (the house's odds and ends + LineOS) -------------------------------------------

/** Installed-app lookup and launch, behind an interface so screenshots can fake it. */
interface AppsGateway {
    fun installed(t: AppTile): Boolean
    fun icon(t: AppTile): ImageBitmap?
    fun launch(t: AppTile): Boolean
}

/** BÆOHUB: the front door in a panel, then the two house settings and the way out to LineOS. */
@Composable
fun AppsPage(
    e: EntityMap,
    @Suppress("UNUSED_PARAMETER") apps: List<AppTile>,
    gw: AppsGateway,
    c: Controller,
    dayMode: Boolean = true,
    onDayMode: (Boolean) -> Unit = {},
) {
    val p = LocalPalette.current
    val lock = e[E.LOCK]?.state
    val open = lock == "unlocked" || lock == "jammed"
    Plate(Modifier.at(24, 76, 396, 192))
    Eyebrow("Front door", Modifier.at(40, 92))
    Row(Modifier.at(40, 116, 364, 48), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BarIcon(if (open) BarIcons.unlock else BarIcons.lock, 24, if (open) p.rose else p.accent)
        Txt(lock?.replaceFirstChar { it.uppercase() } ?: "Not known", T.title(), if (open) p.rose else p.ink)
    }
    if (open) Box(Modifier.at(40, 204, 140, 48).clip(Round12).background(p.blush).tap { c.lockDoor() }, contentAlignment = Alignment.Center) {
        IconLabel("Lock", BarIcons.lock, fg = p.onBlush, chosen = true)
    } else WellKey("Lock", BarIcons.lock, Modifier.at(40, 204, 140, 48)) { c.lockDoor() }
    HoldArea(E.UNLOCK_HOLD_MS, onHeld = { c.unlockDoorFromScreenHold() }, modifier = Modifier.at(196, 204, 208, 48).well(p)) {
        IconLabel("Hold to unlock", BarIcons.unlock, Modifier.align(Alignment.Center))
    }

    Eyebrow("Auto lights", Modifier.at(468, 92))
    val auto = e[E.AUTOMATIONS]?.isOn == true
    Segmented(listOf("On" to null, "Paused" to null), if (auto) 0 else 1, Modifier.at(468, 116, 328, 48), ground = true) { if ((it == 0) != auto) c.toggleAutomations() }
    // Day and Night follows baeo_night; Night only pins Night. Same setting as Settings > Bar & Display.
    Eyebrow("Colours", Modifier.at(468, 180))
    Segmented(listOf("Day and Night" to null, "Night only" to null), if (dayMode) 0 else 1, Modifier.at(468, 204, 328, 48), ground = true) {
        c.touch()
        if ((it == 0) != dayMode) onDayMode(it == 0)
    }
    Eyebrow("Bar home", Modifier.at(868, 92))
    WellKey("LineOS", BarIcons.home, Modifier.at(868, 116, 180, 48), ground = true) {
        c.wake()
        if (!gw.launch(AppTile("LineOS", "home"))) c.toast("Couldn't open LineOS")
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

