package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.ha.EntityMap
import cloud.baes.ultrabar.ha.HaApi
import kotlinx.coroutines.delay
import java.time.OffsetDateTime

/**
 * The player, on the right of Media: art, title, artist, progress, transport, and the Club's
 * volume (tap for the dials) and queue. Flat panel; while the volume changes, the Club's dial
 * takes the art's place.
 */
@Composable
fun NowPlaying(e: EntityMap, ui: UiState, c: Controller, ha: HaApi, art: ArtImages? = rememberArt(playerArtPath(E.shownPlayer(e)), ha)) {
    val p = LocalPalette.current
    val mp = E.shownPlayer(e)
    val video = E.isVideo(mp)
    val tvInput = isTvAudioInput(mp)
    val state = mp?.state ?: "unavailable"
    val playing = state == "playing"
    val title = mp?.attrString("media_title")
    val artist = if (video) videoSubtitle(mp) else mp?.attrString("media_artist") ?: mp?.attrString("media_album_name")

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(playing) { while (playing) { delay(1000); now = System.currentTimeMillis() } }
    val duration = mp?.attrDouble("media_duration")
    val pos = mp?.attrDouble("media_position")?.let { base ->
        val at = mp.attrString("media_position_updated_at")?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
        if (playing && at != null) base + (now - at) / 1000.0 else base
    }
    val frac = if (duration != null && duration > 0 && pos != null) (pos / duration).toFloat().coerceIn(0f, 1f) else 0f

    Plate(Modifier.at(852, 76, 548, 192))
    // Films and shows keep the poster's own shape (B13), so the words move left to it.
    val artW = if (video && !ui.volumeShown) 107 else 160
    val x = 868 + artW + 24
    val w = 1384 - x
    if (ui.volumeShown) ClubDial(ui, c, Modifier.at(868, 76, 160, 192))
    else {
        val b = c.browser
        val artMod = Modifier.at(868, 92, artW, 160)
        if (art == null && (video || tvInput)) VideoFallbackPoster(isTvInput = tvInput, modifier = artMod)
        else if (art == null && b != null && title != null) ArtImage(b, cloud.baes.ultrabar.browser.ArtReq.Titled(listOfNotNull(artist, title).joinToString(" - ")), artMod)
        else ArtTile(art, artMod, title ?: "Club")
    }
    Column(Modifier.at(x, 90, w, 84)) {
        Txt(title ?: when (state) { "unavailable" -> "Club speaker unavailable"; else -> "Nothing playing" }, T.title(), p.ink, maxLines = 2)
        if (artist != null) Txt(artist, T.small(), p.mute, Modifier.padding(top = 2.dp))
    }
    Box(Modifier.at(x, 180, w, 3).clip(RoundPill).background(p.ringTrack)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(p.accent))
    }
    RoundKey(BarIcons.prev, Modifier.at(x, 204), "Previous") { c.mediaCall("media_previous_track", "Previous") }
    RoundKey(if (playing) BarIcons.pause else BarIcons.play, Modifier.at(x + 56, 204), if (playing) "Pause" else "Play", primary = true) { c.playPause() }
    RoundKey(BarIcons.next, Modifier.at(x + 112, 204), "Next") { c.mediaCall("media_next_track", "Next") }
    val queue = !video && !tvInput
    Box(
        Modifier.at(if (queue) 1244 else 1300, 204, 84, 48).clip(RoundPill).background(if (ui.volumeShown) p.on else p.raised).tap { c.volumeGroupTap() },
        contentAlignment = Alignment.Center,
    ) {
        val fg = if (ui.volumeShown) p.onInk else p.ink
        IconLabel(c.clubVolumePct()?.toString() ?: "--", BarIcons.volume, fg = fg, iconTint = if (ui.volumeShown) p.onIcon else p.mute)
    }
    // Up next: the Astrion remotes' list button.
    if (queue) RoundKey(BarIcons.queue, Modifier.at(1336, 204), "Up next", on = ui.queueShown) { c.toggleQueue() }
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
    if (art != null) Image(art.sharp, null, modifier.clip(Round8), contentScale = ContentScale.Crop)
    else GeneratedTile(title, modifier.clip(Round8))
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
    val icon = if (isTvInput) BarIcons.tv["TV on"]!! else BarIcons.tv["Plex"]!!
    Box(
        modifier.clip(Round8).background(Brush.verticalGradient(listOf(Color(0xFF2A4F5F), Color(0xFF16242B)))),
        contentAlignment = Alignment.Center,
    ) {
        BarIcon(icon, if (isTvInput) 52 else 40, Color(0xFF8CBDB5))
    }
}

/** Where the player's art comes from: HA's picture, else the bundled cover of the mix playing. */
fun playerArtPath(mp: cloud.baes.ultrabar.ha.EntityState?): String? = MixArt.artPath(
    mp?.attrString("entity_picture"), mp?.attrString("media_content_id"), mp?.attrString("media_album_name"), mp?.attrString("media_title"),
)

/** Album art from HA (token only sent to HA itself), or the gradient tile. */
@Composable
fun Art(path: String?, ha: HaApi, modifier: Modifier = Modifier) = ArtTile(rememberArt(path, ha), modifier)
