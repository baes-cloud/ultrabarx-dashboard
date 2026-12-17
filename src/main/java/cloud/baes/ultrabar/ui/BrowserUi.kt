package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.browser.Art
import cloud.baes.ultrabar.browser.ArtReq
import cloud.baes.ultrabar.browser.ArtResult
import cloud.baes.ultrabar.browser.ArtStep
import cloud.baes.ultrabar.browser.BrowserState
import cloud.baes.ultrabar.browser.GeneratedArt
import cloud.baes.ultrabar.browser.Level
import cloud.baes.ultrabar.browser.MediaBrowser
import cloud.baes.ultrabar.browser.PageAction
import cloud.baes.ultrabar.browser.Rows
import cloud.baes.ultrabar.browser.Tile
import cloud.baes.ultrabar.browser.TileKind
import cloud.baes.ultrabar.core.Controller

private val Round50 = RoundedCornerShape(50)
private val HeaderH = 44.dp
private val Gap = 8.dp
private val Scrim = Color(0xE6121E24)
private val OnScrim = Color(0xFFEDF2EF)

/**
 * The media browser in the Media page's panel (B10): a header (back or close, crumbs, filter chips,
 * the room chip, voice search) over one row of tiles, or an item page (art, title, meta, actions).
 */
@Composable
fun BrowserPanel(b: MediaBrowser, s: BrowserState, c: Controller, playingId: String?) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Gap)) {
        if (s.level.isPage) {
            ItemPage(b, s, c)
        } else {
            BrowserHeader(b, s, c)
            Box(Modifier.fillMaxWidth().weight(1f)) {
                TileRow(b, s, playingId)
                s.letter?.let { LetterBubble(it, Modifier.align(Alignment.Center)) }
            }
        }
    }
}

@Composable
private fun SquareButton(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = LocalPalette.current.ink, bg: Color = LocalPalette.current.raised, onClick: () -> Unit) {
    Box(modifier.size(HeaderH).clip(CircleShape).background(bg).tap(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
    }
}

@Composable
private fun BrowserHeader(b: MediaBrowser, s: BrowserState, c: Controller, modifier: Modifier = Modifier, showChips: Boolean = true) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().height(HeaderH), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.atRoot) SquareButton(Icons.Rounded.Close) { c.closeBrowser() }
        else SquareButton(Icons.Rounded.ArrowBackIosNew) { c.touch(); b.back() }
        Crumbs(b, s, c)
        val chips = if (showChips) Rows.chips(s) else emptyList()
        LazyRow(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            itemsIndexed(chips, key = { _, h -> h.label }) { _, h ->
                Box(Modifier.fillMaxHeight().clip(Round50).background(if (h.selected) p.selected else p.raised)
                    .tap { c.touch(); h.to?.let(b::replace); h.chip?.let(b::searchChip) }
                    .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(h.label, T.label(15.sp, if (h.selected) FontWeight.ExtraBold else FontWeight.SemiBold), if (h.selected) p.onSelected else p.ink)
                        h.count?.let { Txt(" $it", T.body(13.sp), if (h.selected) p.onSelected.copy(alpha = 0.78f) else p.mute) }
                    }
                }
            }
        }
        // Fresh plays nothing (keep first), so no room to pick there.
        if (s.level !is Level.Fresh && s.level !is Level.FreshPage) RoomChip(b, s, c)
        // Press and hold to search by voice, like the small top key; let go when done.
        if (b.voiceSearch != null) Box(Modifier.size(HeaderH).clip(CircleShape).background(if (s.listening) p.blush else p.raised)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    c.touch(); b.startVoiceSearch()
                    waitForUpOrCancellation()
                    b.voiceStop()
                }
            }, contentAlignment = Alignment.Center) {
            MicGlyph(if (s.listening) p.onBlush else p.ink, 20.dp)
        }
    }
}

@Composable
private fun Crumbs(b: MediaBrowser, s: BrowserState, c: Controller) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The level above (tap = there), then this one. Deeper ones stay out of the way.
        if (s.stack.size >= 2) {
            val i = s.stack.size - 2
            Txt(s.stack[i].crumb, T.body(17.sp), p.mute, Modifier.tap { c.touch(); b.crumb(i) }.padding(horizontal = 4.dp, vertical = 8.dp))
            Txt("›", T.body(17.sp), p.mute.copy(alpha = 0.6f), Modifier.padding(horizontal = 2.dp))
        }
        // On a set page the DJ's name is the crumb: tap it for their sets.
        val lv = s.level
        val tapDj = if (lv is Level.SetPage && lv.set.kind == "set") Modifier.tap { c.touch(); b.go(Level.DjSets(lv.set.dj)) } else Modifier
        Txt(s.level.crumb, T.headline(20.sp), p.ink, tapDj.padding(start = 4.dp, end = 4.dp).widthIn(max = 300.dp))
    }
}

@Composable
private fun RoomChip(b: MediaBrowser, s: BrowserState, c: Controller) {
    val p = LocalPalette.current
    val (room, extra) = Rows.roomChip(s)
    val open = s.level == Level.PlayIn
    Row(Modifier.fillMaxHeight().clip(Round50).background(if (open) p.selected else p.raised)
        .tap { c.touch(); b.openPlayIn() }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val fg = if (open) p.onSelected else p.ink
        Icon(Icons.Rounded.Speaker, null, Modifier.size(18.dp), tint = if (open) p.accent else p.mute)
        Spacer(Modifier.width(6.dp))
        Txt(room, T.label(15.sp, FontWeight.SemiBold), fg)
        extra?.let { Txt(" $it", T.body(13.sp), if (open) fg.copy(alpha = 0.78f) else p.mute) }
    }
}

@Composable
private fun TileRow(b: MediaBrowser, s: BrowserState, playingId: String?) {
    val row = remember(s) { Rows.row(s) }
    val list = rememberLazyListState()
    LaunchedEffect(s.stack.size, s.level) { list.scrollToItem(0) }
    LaunchedEffect(s.focus) { if (s.focus in row.indices) list.animateScrollToItem((s.focus - 1).coerceAtLeast(0)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        if (s.level == Level.Listening) {
            ListeningPanel(b, Modifier.fillMaxSize())
            return@BoxWithConstraints
        }
        if (row.isEmpty()) {
            EmptyRow(s, Modifier.fillMaxSize())
            return@BoxWithConstraints
        }
        LazyRow(Modifier.fillMaxSize(), state = list, horizontalArrangement = Arrangement.spacedBy(Gap)) {
            itemsIndexed(row, key = { _, t -> t.key }, contentType = { _, t -> t.kind }) { i, t ->
                val w = when (t.kind) {
                    TileKind.SOURCE -> h * 1.14f
                    TileKind.WIDE -> h * 16f / 9f
                    TileKind.ROOM -> 170.dp
                    TileKind.MESSAGE -> 520.dp
                    TileKind.HEAD -> 96.dp
                    else -> h
                }
                BrowserTile(b, t, Modifier.width(w).fillMaxHeight(), focused = i == s.focus && b.knobUsed,
                    playing = t.playingKey != null && playingId != null && (playingId == t.playingKey || playingId.endsWith(t.playingKey)),
                    queued = t.key in s.queued) { b.tap(i) }
            }
        }
    }
}

@Composable
private fun EmptyRow(s: BrowserState, modifier: Modifier) {
    val p = LocalPalette.current
    Box(modifier.clip(Round10).background(p.glass), contentAlignment = Alignment.Center) {
        val lv = s.level
        val msg = when {
            lv is Level.Search -> if (cloud.baes.ultrabar.browser.SearchRows.pending(s, lv)) "Searching for “${lv.query}”…" else "Nothing for “${lv.query}”. Hold the mic to try again."
            s.setsStatus == cloud.baes.ultrabar.browser.SetsStatus.LOADING || lv is Level.Ma -> "Loading…"
            else -> "Nothing here"
        }
        Txt(msg, T.body(18.sp), p.mute)
    }
}

/** One tile: its art fills it (generated tile until the art arrives, and when there is none), words on a scrim. */
@Composable
fun BrowserTile(b: MediaBrowser, t: Tile, modifier: Modifier, focused: Boolean = false, playing: Boolean = false, queued: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    when (t.kind) {
        TileKind.ROOM -> {
            Chip(t.title, modifier.then(if (focused) Modifier.border(3.dp, p.ink, Round10) else Modifier), sub = t.sub,
                look = if (t.selected) ChipLook.SELECTED else ChipLook.PLAIN, enabled = t.enabled, icon = Icons.Rounded.Speaker, onClick = onClick)
            return
        }
        TileKind.HEAD -> {
            // Splits search results into groups; tap = that group's chip.
            Column(modifier.clip(Round10).background(p.glassHi).tap(onClick = onClick).padding(10.dp), verticalArrangement = Arrangement.Bottom) {
                Txt(t.title, T.label(17.sp), p.ink, maxLines = 2, minSize = 13.sp)
                t.sub?.let { Txt(it, T.body(15.sp), p.mute) }
            }
            return
        }
        TileKind.MESSAGE -> {
            Row(
                modifier.clip(Round14).background(p.blush)
                    .then(if (focused) Modifier.border(2.5.dp, p.ink, Round14) else Modifier)
                    .tap(onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(p.onBlush), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(24.dp), tint = p.blush)
                }
                Column {
                    Txt(t.title, T.label(Sz.title), p.onBlush)
                    t.sub?.let { Txt(it, T.body(Sz.sub), p.onBlush.copy(alpha = 0.8f), maxLines = 2) }
                    Txt("Tap to try again", T.label(Sz.sub), p.onBlush)
                }
            }
            return
        }
        else -> {}
    }
    Box(modifier.clip(Round14).background(p.surface)
        .then(when {
            focused -> Modifier.border(2.5.dp, p.ink, Round14)
            playing -> Modifier.border(2.dp, p.accent, Round14)
            else -> Modifier
        })
        .alpha(if (t.enabled) 1f else 0.45f)
        .tap(onClick = onClick)) {
        t.art?.let { ArtImage(b, it, Modifier.fillMaxSize()) } ?: GeneratedTile(t.title, Modifier.fillMaxSize())
        // Clean opaque dark bottom strip so collage titles never clash with bright artwork.
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Color(0xEB181F24))
                .padding(horizontal = 9.dp, vertical = 6.dp),
        ) {
            val big = t.kind == TileKind.SOURCE
            Txt(t.title, T.headline(if (big) 19.sp else 16.sp), OnScrim, maxLines = if (big) 1 else 2, minSize = 13.sp)
            t.sub?.let { Txt(it, T.body(13.sp), OnScrim.copy(alpha = 0.78f)) }
        }
        val tag = when {
            playing -> "playing"
            queued -> "queued"
            else -> t.badge ?: t.tag
        }
        if (tag != null) {
            val accent = playing || queued || t.badge != null || t.kind == TileKind.WIDE
            Row(Modifier.align(Alignment.TopStart).padding(6.dp).clip(Round50)
                .background(when { playing || queued -> p.accent; t.badge != null -> p.apple; t.kind == TileKind.WIDE -> p.mist; else -> Color(0xCC121E24) })
                .padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val fg = if (accent) Color(0xFF12201E) else OnScrim
                if (t.video && !accent) { Icon(Icons.Rounded.Videocam, null, Modifier.size(14.dp), tint = fg); Spacer(Modifier.width(4.dp)) }
                Txt(tag, T.label(13.sp), fg)
            }
        }
        if (t.play != null) {
            Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(34.dp).clip(Round50).background(Color(0xB3121E24))
                .tap { b.playCorner(t) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = OnScrim)
            }
        }
    }
}

/**
 * Art for a tile or page through the fallback chain: own, parent, embedded, artist, generated.
 * A URL that fails to load moves on to the next step; the generated tile shows meanwhile.
 */
@Composable
fun ArtImage(b: MediaBrowser, req: ArtReq, modifier: Modifier, crop: Boolean = true) {
    BoxWithConstraints(modifier.clip(Round10)) {
        val d = LocalDensity.current
        val wPx = with(d) { maxWidth.roundToPx() }.coerceIn(48, 512)
        val hPx = with(d) { maxHeight.roundToPx() }.coerceIn(48, 512)
        val res = androidx.compose.ui.platform.LocalContext.current.resources
        var img by remember(req.key, wPx, hPx) { mutableStateOf(peek(b, req, wPx, hPx)) }
        LaunchedEffect(req.key, wPx, hPx) {
            if (img != null) return@LaunchedEffect
            val tried = HashSet<ArtStep>()
            while (true) {
                val r: ArtResult = b.art.resolve(req, tried)
                if (r.art is Art.Generated) break
                val loaded = load(b, r.art, wPx, hPx)
                if (loaded != null) { img = loaded; break }
                tried += r.step
                if (r.step == ArtStep.GENERATED) break
            }
        }
        val i = img
        if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
        else GeneratedTile(req.title, Modifier.fillMaxSize(), glyph = true)
    }
}

private fun peek(b: MediaBrowser, req: ArtReq, w: Int, h: Int): ImageBitmap? {
    val r = b.art.cached(req) ?: return null
    val t = b.thumbs ?: return null
    return when (val a = r.art) {
        is Art.Url -> t.peek(a.url, w, h)
        is Art.Mosaic -> t.peek("mosaic:" + a.urls.joinToString("|"), w, h)
        else -> null
    }
}

private suspend fun load(b: MediaBrowser, a: Art, w: Int, h: Int): ImageBitmap? {
    val t = b.thumbs ?: return null
    return when (a) {
        is Art.Url -> t.load(a.url, w, h)
        is Art.Mosaic -> t.loadMosaic(a.urls, w, h)
        is Art.Res -> MixArt.res(a.name)?.let { t.loadRes(it, w, h) }
        is Art.Generated -> null
    }
}

/**
 * The tile for anything with no art anywhere (Bae, 2026-12-12: every item gets art): a Sea glass
 * gradient picked from the title, its initial big in Syne, and a faint music glyph.
 */
@Composable
fun GeneratedTile(title: String, modifier: Modifier = Modifier, glyph: Boolean = true) {
    val (a, z) = remember(title) { GeneratedArt.colors(title) }
    BoxWithConstraints(modifier.background(Brush.linearGradient(listOf(Color(a), Color(z))))) {
        val s = minOf(maxWidth, maxHeight)
        if (glyph) Icon(Icons.Rounded.MusicNote, null, Modifier.align(Alignment.TopEnd).padding(6.dp).size(s * 0.3f), tint = OnScrim.copy(alpha = 0.18f))
        androidx.compose.material3.Text(
            GeneratedArt.initial(title), Modifier.align(Alignment.Center).padding(bottom = s * 0.12f),
            style = TextStyle(fontFamily = Syne, fontWeight = FontWeight.ExtraBold, fontSize = (s.value * 0.42f).sp, color = OnScrim.copy(alpha = 0.55f)),
        )
    }
}

/** Voice search, mic open (frame 11): blush mic, level bars, what to do. */
@Composable
private fun ListeningPanel(b: MediaBrowser, modifier: Modifier) {
    val p = LocalPalette.current
    val level = b.micLevel?.collectAsState()?.value ?: 0f
    Row(modifier.clip(Round10).background(p.glass).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(72.dp).clip(Round50).background(p.blush), contentAlignment = Alignment.Center) { MicGlyph(p.onBlush, 34.dp) }
        Spacer(Modifier.width(18.dp))
        Row(Modifier.height(64.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            val shape = listOf(0.35f, 0.6f, 0.85f, 1f, 0.75f, 0.5f, 0.3f)
            shape.forEach { k -> Box(Modifier.width(7.dp).height((10 + 54 * (level * k).coerceIn(0f, 1f)).dp).clip(Round50).background(p.blush)) }
        }
        Spacer(Modifier.width(22.dp))
        Txt("Listening…", T.headline(24.sp), p.ink)
    }
}

@Composable
private fun LetterBubble(ch: Char, modifier: Modifier) {
    val p = LocalPalette.current
    Box(modifier.size(96.dp).clip(Round12).background(p.accent), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Text(ch.toString(), style = TextStyle(fontFamily = Syne, fontWeight = FontWeight.ExtraBold, fontSize = 56.sp, color = p.onAccent))
    }
}

// ---- item pages ----------------------------------------------------------------------------

@Composable
private fun ItemPage(b: MediaBrowser, s: BrowserState, c: Controller) {
    val p = LocalPalette.current
    val info = Rows.pageInfo(s) ?: return
    val actions = Rows.pageActions(s)
    val tracks = Rows.trackCards(s)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ArtImage(b, info.art, Modifier.fillMaxHeight().aspectRatio(if (info.wide) 16f / 9f else 1f))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BrowserHeader(b, s, c, showChips = false)
            Txt(info.title, T.headline(24.sp), p.ink, minSize = 18.sp)
            Txt(info.meta, T.body(16.sp), p.mute)
            info.note?.let { Txt(it, T.body(14.sp), p.mute) }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().height(if (tracks.isEmpty()) 52.dp else 46.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEachIndexed { i, a ->
                    ActionButton(a, Modifier.fillMaxHeight(), focused = b.knobUsed && s.focus == i, queued = a.kind != PageAction.Kind.PLAY_NOW && a.target != null && pageQueued(s)) {
                        c.touch(); b.pageAction(a)
                    }
                }
                if (tracks.isNotEmpty()) {
                    val list = rememberLazyListState()
                    val fi = s.focus - actions.size
                    LaunchedEffect(fi) { if (fi >= 0) list.animateScrollToItem((fi - 1).coerceAtLeast(0)) }
                    LazyRow(Modifier.weight(1f).fillMaxHeight(), state = list, horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(start = 4.dp)) {
                        itemsIndexed(tracks, key = { _, t -> t.key }) { i, t ->
                            TrackCard(t, Modifier.width(150.dp).fillMaxHeight(), focused = b.knobUsed && i == fi) { c.touch(); b.playTrack(i) }
                        }
                    }
                }
            }
        }
    }
}

private fun pageQueued(s: BrowserState): Boolean = when (val l = s.level) {
    is Level.SetPage -> l.set.id in s.queued
    is Level.AlbumPage -> l.album.id in s.queued
    is Level.MaPage -> l.item.contentId in s.queued
    else -> false
}

@Composable
private fun ActionButton(a: PageAction, modifier: Modifier, focused: Boolean, queued: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val primary = a.kind == PageAction.Kind.PLAY_NOW || a.kind == PageAction.Kind.KEEP
    val bg = if (primary) p.accent else p.glassHi
    val fg = if (primary) p.onAccent else p.ink
    val icon = when (a.kind) {
        PageAction.Kind.PLAY_NOW -> Icons.Rounded.PlayArrow
        PageAction.Kind.PLAY_NEXT -> Icons.Rounded.PlaylistPlay
        PageAction.Kind.ADD -> Icons.Rounded.PlaylistAdd
        PageAction.Kind.KEEP -> Icons.Rounded.Check
        PageAction.Kind.SKIP -> Icons.Rounded.Close
    }
    Row(modifier.clip(Round10).background(bg).then(if (focused) Modifier.border(3.dp, p.ink, Round10) else Modifier)
        .tap(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = fg)
        Spacer(Modifier.width(8.dp))
        Txt(a.label, T.label(17.sp), fg)
        if (queued && a.kind == PageAction.Kind.ADD) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = p.accent) }
    }
}

@Composable
private fun TrackCard(t: Tile, modifier: Modifier, focused: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.clip(Round10).background(p.glass).then(if (focused) Modifier.border(3.dp, p.ink, Round10) else Modifier)
        .tap(onClick = onClick).padding(horizontal = 9.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center) {
        Txt(t.title, T.label(14.sp), p.ink)
        t.sub?.let { Txt(it, T.body(12.sp), p.mute) }
    }
}

// ---- the Media page's entry points --------------------------------------------------------

/** The Sets tile, first in the mix row: the four newest covers 2 x 2, "N fresh" when Fresh has news. */
@Composable
fun SetsTile(b: MediaBrowser, s: BrowserState, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val ids = s.library.newest.take(4).map { "/art/${it.id}" }
    Box(modifier.clip(Round14).background(p.surface).tap(onClick = onClick)) {
        if (ids.isNotEmpty()) ArtImage(b, ArtReq.Collage("collage:sets:" + ids.joinToString(","), "Sets", ids), Modifier.fillMaxSize())
        else GeneratedTile("Sets", Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.34f to Color.Transparent, 0.72f to Color(0xC214191D), 1f to Color(0xF014191D)),
            ),
        )
        Txt("Sets", T.headline(Sz.title), OnScrim, Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 8.dp, bottom = 7.dp), minSize = Sz.titleMin)
        if (s.freshUnseen && s.fresh.items.isNotEmpty()) {
            Box(Modifier.align(Alignment.TopStart).padding(7.dp).clip(Round50).background(p.apple).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Txt("${s.fresh.items.size} fresh", T.label(12.sp, FontWeight.ExtraBold), Color(0xFF12201E))
            }
        }
    }
}
