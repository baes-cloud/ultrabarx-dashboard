package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.browser.GeneratedArt
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.plex.PlexBrowser
import cloud.baes.ultrabar.plex.PlexEntry
import cloud.baes.ultrabar.plex.PlexLevel
import cloud.baes.ultrabar.plex.PlexShelf
import cloud.baes.ultrabar.plex.PlexSort
import cloud.baes.ultrabar.plex.PlexState
import cloud.baes.ultrabar.plex.PlexUrl

private val PlexOnScrim = Color(0xFFEDF2EF)

/**
 * Plex browser panel on the TV tab (B14): full Astrion remote parity adapted to the left 2/3
 * of the 1424 x 280 bar (leaving Now Playing pinned on the right).
 *
 *  - Root: On Deck + New TV / Added TV / Added Movies shelves + direct Movies / TV / MTV library pills
 *  - Library: 2:3 vertical posters, A-Z / Recently added / Unwatched chips, watched ticks, paging
 *  - Show: Season chips (auto-starts on first unwatched season) + 16:9 episode still cards
 *  - Search: Live typed search AND Whisper voice STT search, grouped into Movies / TV shows / Episodes / MTV
 */
@Composable
fun PlexPanel(px: PlexBrowser, s: PlexState, c: Controller) {
    val p = LocalPalette.current
    PlexControls(px, s, c)
    run {
        Box(Modifier.at(468, 92, 932, 160).clip(RailClip)) {
            when (val lv = s.level) {
                PlexLevel.Listening -> PlexListeningPanel(px, Modifier.fillMaxSize())
                is PlexLevel.Shelves -> PlexEntryRow(
                    px = px,
                    levelKey = lv,
                    entries = s.shelves[lv.shelf]?.items.orEmpty(),
                    focus = s.focus,
                    loading = s.loadingKey == "shelf:${lv.shelf.name}",
                    error = s.shelves[lv.shelf]?.error,
                    emptyText = PlexUrl.emptyMessage(px.source().hostLabel, s.shelves[lv.shelf]?.error),
                    onRetry = { px.refreshCurrent() },
                    onTap = { c.touch(); px.openEntry(it) },
                )
                is PlexLevel.Library -> {
                    val page = s.libraries[lv.pageKey]
                    PlexEntryRow(
                        px = px,
                        levelKey = lv,
                        entries = page?.items.orEmpty(),
                        focus = s.focus,
                        loading = s.loadingKey == lv.pageKey && (page == null || page.items.isEmpty()),
                        error = page?.error,
                        emptyText = if (page?.error != null) PlexUrl.emptyMessage(px.source().hostLabel, page.error) else "Nothing in ${lv.section.title}",
                        onNearEnd = { px.loadMoreLibrary(lv) },
                        onRetry = { px.refreshCurrent() },
                        onTap = { c.touch(); px.openEntry(it) },
                    )
                }
                is PlexLevel.Show -> {
                    val seasons = s.seasons[lv.key]
                    val picked = s.pickedSeason[lv.key] ?: 0
                    val season = seasons?.getOrNull(picked)
                    val eps = season?.let { s.episodes[it.key] }
                    val err = s.showErrors[lv.key]
                    PlexEntryRow(
                        px = px,
                        levelKey = lv to picked,
                        entries = eps.orEmpty(),
                        focus = s.focus,
                        loading = err == null && (seasons == null || (season != null && eps == null)),
                        error = err,
                        emptyText = err ?: "No episodes",
                        onRetry = { px.refreshCurrent() },
                        onTap = { c.touch(); px.openEntry(it) },
                    )
                }
                is PlexLevel.Search -> PlexSearchRow(px, s, c)
            }
            s.letter?.let { ch ->
                Box(Modifier.align(Alignment.Center).size(92.dp).clip(Round12).background(p.accent), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Text(
                        ch.toString(),
                        style = TextStyle(fontFamily = Syne, fontWeight = FontWeight.ExtraBold, fontSize = 54.sp, color = p.onAccent),
                    )
                }
            }
            s.playStatus?.let { msg ->
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 6.dp).clip(RoundPill).background(p.accent)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BarIcon(BarIcons.play, 14, p.onAccent)
                    Txt(msg, T.small(FontWeight.Bold), p.onAccent)
                }
            }
        }
    }
}

/** Posters run out under the panel's right edge, which shows there are more. */
private val RailClip = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)

/** The TV page with the browser closed: On Deck as posters, and the ways in to the rest. Tap a poster to play it (or open the show). */
@Composable
fun PlexPreview(px: PlexBrowser, s: PlexState, c: Controller) {
    LaunchedEffect(Unit) { px.preload() }
    val page = s.shelves[PlexShelf.ON_DECK]
    Eyebrow("On Deck", Modifier.at(468, 92))
    PillKey("Library", BarIcons.film, Modifier.at(468, 148, 108, 48)) { c.openPlex() }
    PillKey("Search", BarIcons.search, Modifier.at(468, 204, 108, 48)) { c.openPlex(PlexLevel.Search()) }
    Box(Modifier.at(600, 92, 800, 160).clip(RailClip)) {
        PlexEntryRow(
            px = px,
            levelKey = "preview",
            entries = page?.items.orEmpty(),
            focus = -1,
            loading = px.source().configured && (page == null || s.loadingKey == "shelf:${PlexShelf.ON_DECK.name}"),
            error = page?.error,
            emptyText = PlexUrl.emptyMessage(px.source().hostLabel, page?.error),
            onRetry = { px.preload(force = true) },
            onTap = { c.openPlex(); px.openEntry(it) },
        )
    }
}

/** The browser's controls, where the TV buttons were: back, title, search and voice, then what this level can pick. */
@Composable
private fun PlexControls(px: PlexBrowser, s: PlexState, c: Controller) {
    val p = LocalPalette.current
    val lv = s.level
    if (s.atRoot) RoundKey(BarIcons.close, Modifier.at(24, 92), "Close") { c.closePlex() }
    else RoundKey(BarIcons.back, Modifier.at(24, 92), "Back") { c.touch(); px.back() }

    val voice = px.voiceSearch != null
    val searchable = lv !is PlexLevel.Search
    val total = (lv as? PlexLevel.Library)?.let { s.libraries[it.pageKey]?.total }?.takeIf { it > 0 }
    Row(Modifier.at(88, 102, if (searchable) 220 else 276, 28), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(when (lv) {
            is PlexLevel.Shelves -> "Plex"
            is PlexLevel.Library -> lv.section.title
            is PlexLevel.Show -> lv.title
            is PlexLevel.Search -> "Search"
            PlexLevel.Listening -> "Voice search"
        }, T.title(), p.ink, Modifier.weight(1f, fill = false), minSize = 16.sp)
        if (total != null) Txt("$total", T.small(), p.mute, Modifier.padding(bottom = 3.dp))
    }
    if (searchable) RoundKey(BarIcons.search, Modifier.at(if (voice) 316 else 372, 92), "Search") { c.touch(); px.openSearch() }
    if (voice) Box(
        Modifier.at(372, 92, 48, 48).clip(CircleShape).background(if (s.listening) p.blush else p.raised).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                c.touch(); px.startVoiceSearch()
                waitForUpOrCancellation()
                px.voiceStop()
            }
        },
        contentAlignment = Alignment.Center,
    ) { MicGlyph(if (s.listening) p.onBlush else p.ink) }

    when (lv) {
        is PlexLevel.Shelves -> {
            LazyRow(Modifier.at(24, 148, 396, 48).clip(RoundPill), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "on_deck") { PlexChip("On Deck", lv.shelf == PlexShelf.ON_DECK) { c.touch(); px.selectShelf(PlexShelf.ON_DECK) } }
                itemsIndexed(s.sections, key = { _, sec -> "sec-${sec.key}" }) { _, sec -> PlexChip(sec.title, false) { c.touch(); px.openSection(sec) } }
            }
            LazyRow(Modifier.at(24, 204, 396, 48).clip(RoundPill), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(PlexShelf.NEW_TV to "New TV", PlexShelf.ADDED_TV to "Added TV", PlexShelf.ADDED_MOVIES to "Added films").forEach { (shelf, label) ->
                    item(key = shelf.name) { PlexChip(label, lv.shelf == shelf) { c.touch(); px.selectShelf(shelf) } }
                }
            }
        }
        is PlexLevel.Library -> {
            Eyebrow("Sort", Modifier.at(24, 180))
            Segmented(
                PlexSort.entries.map { (when (it) { PlexSort.TITLE -> "A to Z"; PlexSort.ADDED -> "Recent"; PlexSort.UNWATCHED -> "Unwatched" }) to null },
                PlexSort.entries.indexOf(lv.sort), Modifier.at(24, 204, 396, 48), ground = true, weights = listOf(1f, 1.1f, 1.3f),
            ) { c.touch(); px.selectSort(PlexSort.entries[it]) }
        }
        is PlexLevel.Show -> {
            val seasons = s.seasons[lv.key].orEmpty()
            val picked = s.pickedSeason[lv.key] ?: 0
            if (seasons.isNotEmpty()) Eyebrow("Seasons", Modifier.at(24, 180))
            LazyRow(Modifier.at(24, 204, 396, 48).clip(RoundPill), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(seasons, key = { _, sn -> sn.key }) { i, sn -> PlexChip(sn.title, i == picked) { c.touch(); px.selectSeason(lv.key, i) } }
            }
        }
        is PlexLevel.Search -> PlexSearchField(px, s, c)
        PlexLevel.Listening -> {}
    }
}

@Composable
private fun PlexSearchField(px: PlexBrowser, s: PlexState, c: Controller) {
    val p = LocalPalette.current
    val focus = remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier.at(24, 204, 396, 48).well(p, Round12, ground = true).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BarIcon(BarIcons.search, 18, p.mute)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (s.searchQuery.isEmpty()) Txt("Film, show or episode", T.name(), p.mute)
            BasicTextField(
                value = s.searchQuery,
                onValueChange = { c.touch(); px.updateQuery(it) },
                singleLine = true,
                textStyle = T.name().copy(color = p.ink),
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { kb?.hide(); px.runSearch(s.searchQuery) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (s.searchQuery.isNotEmpty()) Box(Modifier.size(32.dp).clip(CircleShape).tap { c.touch(); px.updateQuery("") }, contentAlignment = Alignment.Center) {
            BarIcon(BarIcons.close, 18, p.ink, label = "Clear")
        }
    }
}

@Composable
private fun PlexChip(label: String, selected: Boolean, onClick: () -> Unit) = PillKey(label, null, Modifier.fillMaxHeight(), on = selected, onClick = onClick)

@Composable
private fun PlexEntryRow(
    px: PlexBrowser,
    levelKey: Any,
    entries: List<PlexEntry>,
    focus: Int,
    loading: Boolean,
    error: String?,
    emptyText: String,
    onNearEnd: (() -> Unit)? = null,
    onRetry: () -> Unit,
    onTap: (PlexEntry) -> Unit,
) {
    val p = LocalPalette.current
    val list = rememberLazyListState()
    LaunchedEffect(levelKey) { list.scrollToItem(0) }
    LaunchedEffect(focus) { if (px.knobUsed && focus in entries.indices) list.animateScrollToItem((focus - 1).coerceAtLeast(0)) }
    if (onNearEnd != null) {
        val nearEnd by remember(entries.size) {
            derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= entries.size - 8 }
        }
        LaunchedEffect(nearEnd, entries.size) { if (nearEnd && entries.isNotEmpty()) onNearEnd() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        when {
            loading && entries.isEmpty() -> {
                CenterBox(Modifier.fillMaxSize().clip(Round8)) {
                    Txt("Loading Plex…", T.name(), p.mute)
                }
            }
            entries.isEmpty() -> {
                Row(
                    Modifier.fillMaxSize().clip(Round8).background(if (error != null) p.blush else Color.Transparent)
                        .tap { if (error != null) onRetry() }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (error != null) BarIcon(BarIcons.refresh, 24, p.onBlush)
                    Column {
                        Txt(emptyText, T.name(), if (error != null) p.onBlush else p.mute, maxLines = 2)
                        if (error != null) Txt("Tap to retry", T.small(), p.onBlush.copy(alpha = 0.8f))
                    }
                }
            }
            else -> {
                LazyRow(Modifier.fillMaxSize(), state = list, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 16.dp)) {
                    itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                        val w = if (e.wideThumb) h * 1.48f else h * 2f / 3f
                        PlexMediaTile(px, e, Modifier.width(w).fillMaxHeight(), focused = px.knobUsed && i == focus) { onTap(e) }
                    }
                }
            }
        }
    }
}

/** Grouped search results row (Movies, TV shows, Episodes, MTV), matching Astrion's SearchView. */
@Composable
private fun PlexSearchRow(px: PlexBrowser, s: PlexState, c: Controller) {
    val p = LocalPalette.current
    val q = s.searchQuery.trim()
    val groups = s.searchGroups
    val list = rememberLazyListState()
    val flat = remember(groups) {
        buildList<SearchSlot> {
            var entryIndex = 0
            groups.orEmpty().forEach { (group, items) ->
                add(SearchSlot.Head(group, items.size))
                items.forEach { add(SearchSlot.Item(it, entryIndex++)) }
            }
        }
    }
    LaunchedEffect(groups) { list.scrollToItem(0) }
    LaunchedEffect(s.focus) {
        if (!px.knobUsed) return@LaunchedEffect
        val pos = flat.indexOfFirst { it is SearchSlot.Item && it.entryIndex == s.focus }
        if (pos >= 0) list.animateScrollToItem((pos - 1).coerceAtLeast(0))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        when {
            q.length < 2 -> CenterBox(Modifier.fillMaxSize().clip(Round8)) {
                Txt("Type a film, show or episode name, or hold the mic to speak", T.name(), p.mute)
            }
            s.searchBusy && groups == null -> CenterBox(Modifier.fillMaxSize().clip(Round8)) {
                Txt("Searching Plex for “$q”…", T.name(), p.mute)
            }
            s.searchError != null && groups.isNullOrEmpty() -> CenterBox(Modifier.fillMaxSize().clip(Round8).background(p.blush).tap { px.runSearch(q) }) {
                Txt("Can't reach Plex (${s.searchError}) · tap to retry", T.name(), p.onBlush)
            }
            groups.isNullOrEmpty() -> CenterBox(Modifier.fillMaxSize().clip(Round8)) {
                Txt("Nothing found for “$q”", T.name(), p.mute)
            }
            else -> {
                LazyRow(Modifier.fillMaxSize(), state = list, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 16.dp)) {
                    itemsIndexed(flat, key = { _, slot -> slot.key }) { _, slot ->
                        when (slot) {
                            is SearchSlot.Head -> {
                                Column(
                                    Modifier.width(98.dp).fillMaxHeight().clip(Round8).background(p.raised)
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.Bottom,
                                ) {
                                    Txt(slot.title, T.name(), p.ink, maxLines = 2, minSize = 12.sp)
                                    Txt("${slot.count}", T.small(), p.mute)
                                }
                            }
                            is SearchSlot.Item -> {
                                val e = slot.entry
                                val w = if (e.wideThumb) h * 1.48f else h * 2f / 3f
                                PlexMediaTile(px, e, Modifier.width(w).fillMaxHeight(), focused = px.knobUsed && slot.entryIndex == s.focus) {
                                    c.touch(); px.openEntry(e)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private sealed interface SearchSlot {
    val key: String
    data class Head(val title: String, val count: Int) : SearchSlot { override val key get() = "h-$title" }
    data class Item(val entry: PlexEntry, val entryIndex: Int) : SearchSlot { override val key get() = "i-${entry.key}-$entryIndex" }
}

/**
 * One poster (2:3) or episode still (16:9). Artwork says its own name, so the title shows only on
 * stills and when there is no picture. Part watched = a line along the bottom, watched = a tick.
 */
@Composable
private fun PlexMediaTile(px: PlexBrowser, e: PlexEntry, modifier: Modifier, focused: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.clip(Round8).background(p.raised).then(if (focused) Modifier.border(2.5.dp, p.ink, Round8) else Modifier).tap(onClick = onClick)) {
        val missing = PlexPosterImage(px, e, Modifier.fillMaxSize())
        val titled = missing || e.wideThumb
        if (titled) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color(0xE014191D))))
        if (e.badge != null) Box(
            Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundPill).background(Color(0xB80C0F11)).padding(horizontal = 8.dp, vertical = 2.dp),
        ) { Txt(e.badge.replace("E", " E"), T.small(FontWeight.SemiBold).copy(fontSize = 13.sp, lineHeight = 16.sp), PlexOnScrim) }
        if (e.watched) Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(20.dp).clip(CircleShape).background(Color(0xB80C0F11)), contentAlignment = Alignment.Center,
        ) { BarIcon(BarIcons.tick, 13, Color(0xFF8CBDB5), label = "Watched") }
        if (titled) Column(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 8.dp, bottom = 12.dp)) {
            Txt(e.title, T.small(FontWeight.Bold), PlexOnScrim, maxLines = 3, minSize = 12.sp)
            if (e.wideThumb && e.subtitle.isNotBlank() && e.subtitle != e.badge) Txt(e.subtitle.removeSuffix(" · ${e.badge}"), T.small().copy(fontSize = 13.sp, lineHeight = 16.sp), PlexOnScrim.copy(alpha = 0.85f))
        }
        if (e.resume) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x73000000))) {
            Box(Modifier.fillMaxHeight().then(e.progress?.let { Modifier.fillMaxWidth(it) } ?: Modifier.width(24.dp)).background(Color(0xFF8CBDB5)))
        }
    }
}

/** The artwork, or the gradient tile; returns true while there is no artwork. */
@Composable
private fun PlexPosterImage(px: PlexBrowser, e: PlexEntry, modifier: Modifier): Boolean {
    var missing by remember(e.thumb) { mutableStateOf(e.thumb == null) }
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val wPx = with(d) { maxWidth.roundToPx() }.coerceIn(64, 512)
        val hPx = with(d) { maxHeight.roundToPx() }.coerceIn(64, 512)
        val url = remember(e.thumb, wPx, hPx) { e.thumb?.let { px.source().thumbUrl(it, wPx, hPx) } }
        var bmp by remember(url, wPx, hPx) { mutableStateOf<ImageBitmap?>(url?.let { px.thumbs?.peek(it, wPx, hPx) }) }
        LaunchedEffect(url, wPx, hPx) {
            if (bmp == null && url != null) px.thumbs?.load(url, wPx, hPx)?.let { bmp = it }
            missing = bmp == null
        }
        val img = bmp
        if (img != null) {
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            PlexFallbackPoster(e.title, e.type, Modifier.fillMaxSize())
        }
    }
    return missing
}

@Composable
private fun PlexFallbackPoster(title: String, type: String, modifier: Modifier) {
    val (a, z) = remember(title) { GeneratedArt.colors(title) }
    val glyph = if (type == "show" || type == "episode") BarIcons.screen else BarIcons.film
    BoxWithConstraints(modifier.background(Brush.linearGradient(listOf(Color(a), Color(z))))) {
        val s = minOf(maxWidth, maxHeight)
        Icon(glyph, null, Modifier.align(Alignment.TopEnd).padding(6.dp).size(s * 0.28f), tint = PlexOnScrim.copy(alpha = 0.2f))
        androidx.compose.material3.Text(
            GeneratedArt.initial(title),
            Modifier.align(Alignment.Center).padding(bottom = s * 0.16f),
            style = TextStyle(fontFamily = Syne, fontWeight = FontWeight.ExtraBold, fontSize = (s.value * 0.36f).sp, color = PlexOnScrim.copy(alpha = 0.52f)),
        )
    }
}

@Composable
private fun PlexListeningPanel(px: PlexBrowser, modifier: Modifier) {
    val p = LocalPalette.current
    val level = px.micLevel?.collectAsState()?.value ?: 0f
    Row(modifier.clip(Round8).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(68.dp).clip(RoundPill).background(p.blush), contentAlignment = Alignment.Center) { MicGlyph(p.onBlush, 32.dp) }
        Spacer(Modifier.width(18.dp))
        Row(Modifier.height(60.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(0.35f, 0.6f, 0.85f, 1f, 0.75f, 0.5f, 0.3f).forEach { k ->
                Box(Modifier.width(7.dp).height((10 + 50 * (level * k).coerceIn(0f, 1f)).dp).clip(RoundPill).background(p.blush))
            }
        }
        Spacer(Modifier.width(20.dp))
        Txt("Listening for Plex…", T.title(), p.ink)
    }
}
