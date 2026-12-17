package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.ha.EntityMap
import cloud.baes.ultrabar.ha.HaApi
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import java.time.OffsetDateTime

/**
 * "Vol 32" for the Club alone, "Club 32 · Living Room 26" with grouped rooms (three or more:
 * "Club 32 · 3 rooms"). The knob-turn room dials have the detail.
 */
fun volumeLine(club: Int?, rooms: List<Pair<String, Int?>>): String {
    val c = club?.toString() ?: "--"
    return when {
        rooms.isEmpty() -> "Vol $c"
        rooms.size <= 2 -> "Club $c · " + rooms.joinToString(" · ") { (n, v) -> "$n ${v ?: "--"}" }
        else -> "Club $c · ${rooms.size} rooms"
    }
}

/**
 * Pinned on the right of every page: art, title, group, volume, progress, controls. The whole
 * card sits on the art blurred and darkened into the Night surface (ArtBlur). The volume is a
 * text line now (Bae, 2026-12-11); tap it for the room dials, same as the old Club dial.
 */
@Composable
fun NowPlaying(e: EntityMap, ui: UiState, c: Controller, ha: HaApi, modifier: Modifier = Modifier, art: ArtImages? = rememberArt(playerArtPath(E.shownPlayer(e)), ha)) {
    val p = LocalPalette.current
    val mp = E.shownPlayer(e)
    val video = E.isVideo(mp)
    val tvInput = isTvAudioInput(mp)
    // Films and shows get the poster in its own shape (B13), music and TV audio input keep the square cover.
    val artShape = if (video) 2f / 3f else 1f
    val state = mp?.state ?: "unavailable"
    val playing = state == "playing"
    val title = mp?.attrString("media_title")
    val artist = if (video) videoSubtitle(mp) else mp?.attrString("media_artist") ?: mp?.attrString("media_album_name")
    val rooms = E.ROOMS.indices.filter { c.roomJoined(it, e) }.map { E.ROOMS[it].name to c.roomVolume(it, e)?.let { v -> (v * 100).roundToInt() } }
    val knobOnGroup = ui.volumeShown && ui.volumeRoom == null

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(playing) { while (playing) { delay(1000); now = System.currentTimeMillis() } }
    val duration = mp?.attrDouble("media_duration")
    val pos = mp?.attrDouble("media_position")?.let { base ->
        val at = mp.attrString("media_position_updated_at")?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
        if (playing && at != null) base + (now - at) / 1000.0 else base
    }
    val frac = if (duration != null && duration > 0 && pos != null) (pos / duration).toFloat().coerceIn(0f, 1f) else 0f

    // Bæo Night Now Playing card: opaque mineral slate (#20272C) with a gentle 14% art glow
    // contained inside the card (matching the phone widget's media pill) and circular transport discs.
    Box(
        modifier
            .clip(Round16)
            .background(Color(0xFF20272C))
            .border(1.dp, Color(0xFF323C43), Round16),
    ) {
        if (art != null) {
            Image(
                art.blurred,
                null,
                Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                alpha = 0.22f,
            )
            Box(
                Modifier.matchParentSize().background(
                    Brush.horizontalGradient(
                        0f to Color(0x4020272C),
                        0.55f to Color(0xD920272C),
                        1f to Color(0xFF20272C),
                    ),
                ),
            )
        }
        Row(Modifier.fillMaxSize().padding(11.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            // No picture from HA: video and TV audio input get a dark harbour tile; music uses the art chain.
            val b = c.browser
            if (art == null && (video || tvInput)) VideoFallbackPoster(isTvInput = tvInput, modifier = Modifier.fillMaxHeight().aspectRatio(artShape))
            else if (art == null && b != null && title != null) ArtImage(b, cloud.baes.ultrabar.browser.ArtReq.Titled(listOfNotNull(artist, title).joinToString(" - ")), Modifier.fillMaxHeight().aspectRatio(artShape))
            else ArtTile(art, Modifier.fillMaxHeight().aspectRatio(artShape), title ?: "Club")
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Txt(title ?: when (state) { "unavailable" -> "Club speaker unavailable"; else -> "Nothing playing" }, T.headline(19.sp), p.ink, maxLines = 2)
                    if (artist != null) Txt(artist, T.body(14.sp), p.mute)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (knobOnGroup) p.accent.copy(alpha = 0.20f) else p.raised)
                            .then(if (knobOnGroup) Modifier.border(1.dp, p.accent.copy(alpha = 0.65f), RoundedCornerShape(50)) else Modifier)
                            .tap { c.volumeGroupTap() }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val vc = if (knobOnGroup) p.accent else p.ink
                        Icon(BarIcons.volume, null, Modifier.size(15.dp), tint = if (knobOnGroup) p.accent else p.mute)
                        Spacer(Modifier.width(6.dp))
                        Txt(volumeLine(c.clubVolumePct(), rooms), T.label(13.sp), vc, minSize = 11.sp)
                    }
                }
                Column {
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF343F47))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(p.accent))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CtlButton(Glyph.PREV) { c.mediaCall("media_previous_track", "Previous") }
                        CtlButton(if (playing) Glyph.PAUSE else Glyph.PLAY, primary = true) { c.playPause() }
                        CtlButton(Glyph.NEXT) { c.mediaCall("media_next_track", "Next") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CtlButton(g: Glyph, primary: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    // Circular transport discs matching BÆO HOMO phone widget and Astrion BÆO SOUND.
    Box(
        Modifier.size(if (primary) 48.dp else 42.dp).clip(CircleShape)
            .background(if (primary) p.accent else p.raised).tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MediaGlyph(g, if (primary) p.onAccent else p.ink, if (primary) 19.dp else 17.dp)
    }
}

/** Under a film or show's title: "S2 E5 · Series" for episodes, else the app (Plex). */
fun videoSubtitle(mp: cloud.baes.ultrabar.ha.EntityState?): String? {
    mp ?: return null
    val series = mp.attrString("media_series_title")
    val se = mp.attrString("media_season")?.let { s -> mp.attrString("media_episode")?.let { "S$s E$it" } }
    return listOfNotNull(se, series).joinToString(" · ").ifEmpty { mp.attrString("app_name") ?: "TV" }
}

/** Sharp album art, or the generated tile (gradient from the title, its initial) when there is none. */
@Composable
fun ArtTile(art: ArtImages?, modifier: Modifier = Modifier, title: String = "Club") {
    if (art != null) Image(art.sharp, null, modifier.clip(Round10), contentScale = ContentScale.Crop)
    else GeneratedTile(title, modifier.clip(Round10))
}

/** True when the Sonos speaker itself is playing HDMI/optical TV audio (not a video player with poster art). */
fun isTvAudioInput(mp: cloud.baes.ultrabar.ha.EntityState?): Boolean {
    if (mp == null || E.isVideo(mp)) return false
    return mp.attrString("source").equals("TV", ignoreCase = true) ||
        mp.attrString("media_title").equals("TV", ignoreCase = true)
}

/** Semantic dark harbour tile placeholder when TV input or Plex/Cast video has no artwork yet. */
@Composable
fun VideoFallbackPoster(isTvInput: Boolean = false, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val icon = if (isTvInput) BarIcons.tv["TV on"]!! else BarIcons.tv["Plex"]!!
    Box(
        modifier.clip(Round10).background(Brush.verticalGradient(listOf(Color(0xFF213F4D), Color(0xFF16242B))))
            .border(1.dp, Color.White.copy(alpha = 0.10f), Round10),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(if (isTvInput) 52.dp else 40.dp), tint = p.accent.copy(alpha = 0.78f))
    }
}

/** Where the player's art comes from: HA's picture, else the bundled cover of the mix playing. */
fun playerArtPath(mp: cloud.baes.ultrabar.ha.EntityState?): String? = MixArt.artPath(
    mp?.attrString("entity_picture"), mp?.attrString("media_content_id"), mp?.attrString("media_album_name"), mp?.attrString("media_title"),
)

/** Album art from HA (token only sent to HA itself), or the gradient tile. */
@Composable
fun Art(path: String?, ha: HaApi, modifier: Modifier = Modifier) = ArtTile(rememberArt(path, ha), modifier)
