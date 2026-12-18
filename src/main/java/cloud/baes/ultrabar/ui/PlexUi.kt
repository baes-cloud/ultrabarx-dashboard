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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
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
import androidx.compose.ui.graphics.vector.ImageVector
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

private val PlexHeaderH = 44.dp
private val PlexGap = 8.dp
private val PlexPill = RoundedCornerShape(50)
private val PlexScrim = Color(0xEB121E24)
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
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(PlexGap)) {
        PlexHeader(px, s, c)
        Box(Modifier.fillMaxWidth().weight(1f)) {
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
                    Modifier.align(Alignment.TopCenter).padding(top = 6.dp).clip(PlexPill).background(p.accent)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp), tint = p.onAccent)
                    Txt(msg, T.label(14.sp, FontWeight.ExtraBold), p.onAccent)
                }
            }
        }
    }
}

/**
 * The TV page with the browser closed (v1.2.0): On Deck as posters, plus Library and Search.
 * Tapping a poster opens the browser and plays it (films, episodes) or opens the show.
 */
@Composable
fun PlexPreview(px: PlexBrowser, s: PlexState, c: Controller) {
    LaunchedEffect(Unit) { px.preload() }
    val page = s.shelves[PlexShelf.ON_DECK]
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(PlexGap)) {
        Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Eyebrow("Plex · On Deck", Modifier.weight(1f))
            SmallPill("Library", Icons.Rounded.Movie) { c.openPlex() }
            SmallPill("Search", Icons.Rounded.Search) { c.openPlex(PlexLevel.Search()) }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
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
}

@Composable
private fun PlexHeader(px: PlexBrowser, s: PlexState, c: Controller) {
    val p = LocalPalette.current
    val lv = s.level
    Row(Modifier.fillMaxWidth().height(PlexHeaderH), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.atRoot) PlexSquareBtn(Icons.Rounded.Close) { c.closePlex() }
        else PlexSquareBtn(Icons.Rounded.ArrowBackIosNew) { c.touch(); px.back() }

        when (lv) {
            is PlexLevel.Shelves -> {
                LazyRow(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // On Deck + Libraries (Movies, TV, MTV) + Recent shelves — one tap from the TV tab!
                    item(key = "on_deck") {
                        PlexPillChip("On Deck", selected = lv.shelf == PlexShelf.ON_DECK) { c.touch(); px.selectShelf(PlexShelf.ON_DECK) }
                    }
                    itemsIndexed(s.sections, key = { _, sec -> "sec-${sec.key}" }) { _, sec ->
                        PlexPillChip(sec.title, selected = false, icon = sectionIcon(sec.type, sec.title)) {
                            c.touch(); px.openSection(sec)
                        }
                    }
                    item(key = "new_tv") {
                        PlexPillChip("New TV", selected = lv.shelf == PlexShelf.NEW_TV) { c.touch(); px.selectShelf(PlexShelf.NEW_TV) }
                    }
                    item(key = "added_tv") {
                        PlexPillChip("Added TV", selected = lv.shelf == PlexShelf.ADDED_TV) { c.touch(); px.selectShelf(PlexShelf.ADDED_TV) }
                    }
                    item(key = "added_movies") {
                        PlexPillChip("Added Movies", selected = lv.shelf == PlexShelf.ADDED_MOVIES) { c.touch(); px.selectShelf(PlexShelf.ADDED_MOVIES) }
                    }
                }
            }
            is PlexLevel.Library -> {
                val total = s.libraries[lv.pageKey]?.total
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(lv.section.title, T.headline(20.sp), p.ink, Modifier.widthIn(max = 170.dp))
                    if (total != null && total > 0) Txt("$total", T.body(14.sp), p.mute)
                }
                LazyRow(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(PlexSort.entries, key = { _, sort -> sort.name }) { _, sort ->
                        PlexPillChip(sort.label, selected = lv.sort == sort) { c.touch(); px.selectSort(sort) }
                    }
                }
            }
            is PlexLevel.Show -> {
                val seasons = s.seasons[lv.key].orEmpty()
                val picked = s.pickedSeason[lv.key] ?: 0
                Txt(lv.title, T.headline(20.sp), p.ink, Modifier.widthIn(max = 260.dp))
                LazyRow(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(seasons, key = { _, sn -> sn.key }) { i, sn ->
                        PlexPillChip(sn.title, selected = i == picked) { c.touch(); px.selectSeason(lv.key, i) }
                    }
                }
            }
            is PlexLevel.Search -> {
                val focus = remember { FocusRequester() }
                val kb = LocalSoftwareKeyboardController.current
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(PlexPill).background(p.surface)
                        .border(1.dp, p.line, PlexPill).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = p.accent)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (s.searchQuery.isEmpty()) Txt("Search films, shows, episodes…", T.body(16.sp), p.mute.copy(alpha = 0.7f))
                        BasicTextField(
                            value = s.searchQuery,
                            onValueChange = { c.touch(); px.updateQuery(it) },
                            singleLine = true,
                            textStyle = T.label(16.sp).copy(color = p.ink),
                            cursorBrush = SolidColor(p.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { kb?.hide(); px.runSearch(s.searchQuery) }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    if (s.searchQuery.isNotEmpty()) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(p.glass).tap { c.touch(); px.updateQuery("") }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, null, Modifier.size(16.dp), tint = p.ink)
                        }
                    }
                }
            }
            PlexLevel.Listening -> {
                Txt("Voice search Plex", T.headline(20.sp), p.ink, Modifier.weight(1f))
            }
        }

        if (lv !is PlexLevel.Search) {
            PlexSquareBtn(Icons.Rounded.Search) { c.touch(); px.openSearch() }
        }
        if (px.voiceSearch != null) {
            Box(
                Modifier.size(PlexHeaderH).clip(CircleShape).background(if (s.listening) p.blush else p.raised)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            c.touch(); px.startVoiceSearch()
                            waitForUpOrCancellation()
                            px.voiceStop()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                MicGlyph(if (s.listening) p.onBlush else p.ink, 20.dp)
            }
        }
    }
}

private fun sectionIcon(type: String, title: String): ImageVector = when {
    title.equals("MTV", ignoreCase = true) || "music" in title.lowercase() -> Icons.Rounded.MusicVideo
    type == "show" -> Icons.Rounded.Tv
    else -> Icons.Rounded.Movie
}

@Composable
private fun PlexSquareBtn(icon: ImageVector, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.size(PlexHeaderH).clip(CircleShape).background(p.raised).tap(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = p.ink)
    }
}

@Composable
private fun PlexPillChip(label: String, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    val fg = if (selected) p.onSelected else p.ink
    Row(
        Modifier.fillMaxHeight().clip(PlexPill).background(if (selected) p.selected else p.raised)
            .tap(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = if (selected) p.accent else p.mute)
        Txt(label, T.label(15.sp, if (selected) FontWeight.ExtraBold else FontWeight.SemiBold), fg)
    }
}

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
                CenterBox(Modifier.fillMaxSize().clip(Round10).background(p.glass)) {
                    Txt("Loading Plex…", T.body(17.sp), p.mute)
                }
            }
            entries.isEmpty() -> {
                Row(
                    Modifier.fillMaxSize().clip(Round10).background(if (error != null) p.blush else p.glass)
                        .tap { if (error != null) onRetry() }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (error != null) Icon(Icons.Rounded.Refresh, null, Modifier.size(26.dp), tint = p.onBlush)
                    Column {
                        Txt(emptyText, T.label(17.sp), if (error != null) p.onBlush else p.mute, maxLines = 2)
                        if (error != null) Txt("Tap to retry", T.body(13.sp), p.onBlush.copy(alpha = 0.8f))
                    }
                }
            }
            else -> {
                LazyRow(Modifier.fillMaxSize(), state = list, horizontalArrangement = Arrangement.spacedBy(PlexGap)) {
                    itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                        val w = if (e.wideThumb) (h * 1.48f).coerceAtLeast(210.dp) else (h * 2f / 3f).coerceAtLeast(98.dp)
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
            q.length < 2 -> CenterBox(Modifier.fillMaxSize().clip(Round10).background(p.glass)) {
                Txt("Type a film, show or episode name, or hold the mic to speak", T.body(16.sp), p.mute)
            }
            s.searchBusy && groups == null -> CenterBox(Modifier.fillMaxSize().clip(Round10).background(p.glass)) {
                Txt("Searching Plex for “$q”…", T.body(17.sp), p.mute)
            }
            s.searchError != null && groups.isNullOrEmpty() -> CenterBox(Modifier.fillMaxSize().clip(Round10).background(p.blush).tap { px.runSearch(q) }) {
                Txt("Can't reach Plex (${s.searchError}) · tap to retry", T.label(16.sp), p.onBlush)
            }
            groups.isNullOrEmpty() -> CenterBox(Modifier.fillMaxSize().clip(Round10).background(p.glass)) {
                Txt("Nothing found for “$q”", T.body(17.sp), p.mute)
            }
            else -> {
                LazyRow(Modifier.fillMaxSize(), state = list, horizontalArrangement = Arrangement.spacedBy(PlexGap)) {
                    itemsIndexed(flat, key = { _, slot -> slot.key }) { _, slot ->
                        when (slot) {
                            is SearchSlot.Head -> {
                                Column(
                                    Modifier.width(98.dp).fillMaxHeight().clip(Round10).background(p.glassHi)
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.Bottom,
                                ) {
                                    Txt(slot.title.uppercase(), T.label(13.sp, FontWeight.ExtraBold), p.accent, maxLines = 1, minSize = 10.sp)
                                    Txt("${slot.count}", T.body(13.sp), p.mute)
                                }
                            }
                            is SearchSlot.Item -> {
                                val e = slot.entry
                                val w = if (e.wideThumb) (h * 1.48f).coerceAtLeast(210.dp) else (h * 2f / 3f).coerceAtLeast(98.dp)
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

/** One Plex movie/show 2:3 poster tile or 16:9 episode still card with watched tick & resume pill. */
@Composable
private fun PlexMediaTile(px: PlexBrowser, e: PlexEntry, modifier: Modifier, focused: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .clip(Round14)
            .background(p.surface)
            .then(if (focused) Modifier.border(2.5.dp, p.ink, Round14) else Modifier)
            .tap(onClick = onClick),
    ) {
        PlexPosterImage(px, e, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.42f to Color.Transparent, 0.78f to Color(0xCC14191D), 1f to Color(0xF514191D)),
            ),
        )

        // Top-left tag: compact play icon + badge on narrow 2:3 posters so it never collides
        // with the top-right WatchedMark; full "S1E3 · Resume" on 16:9 wide episode stills.
        val compactResumeBadge = e.resume && e.badge != null && !e.wideThumb
        val topTag = when {
            compactResumeBadge -> e.badge
            e.resume && e.badge != null -> "${e.badge} · Resume"
            e.resume -> "Resume"
            e.badge != null -> e.badge
            else -> null
        }
        if (topTag != null) {
            val pillFg = if (e.resume) p.onAccent else PlexOnScrim
            Row(
                Modifier.align(Alignment.TopStart)
                    .padding(start = 6.dp, top = 6.dp, end = if (e.watched) 30.dp else 6.dp)
                    .clip(PlexPill)
                    .background(if (e.resume) p.accent else Color(0xCC121E24))
                    .padding(horizontal = if (compactResumeBadge) 6.dp else 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (compactResumeBadge) Icon(Icons.Rounded.PlayArrow, null, Modifier.size(12.dp), tint = pillFg)
                Txt(topTag, T.label(11.sp, FontWeight.ExtraBold), pillFg)
            }
        }

        // Top-right watched tick matching Astrion's WatchedMark.
        if (e.watched) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).clip(CircleShape).background(Color(0xA6121E24)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = p.accent)
            }
        }

        Column(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 7.dp)) {
            Txt(e.title, T.headline(if (e.wideThumb) 16.sp else 14.sp), PlexOnScrim, maxLines = 2, minSize = 12.sp)
            if (e.subtitle.isNotBlank() && e.subtitle != e.badge) {
                Txt(e.subtitle, T.body(13.sp).copy(fontWeight = FontWeight.SemiBold), PlexOnScrim.copy(alpha = 0.90f), maxLines = 1)
            }
        }
    }
}

@Composable
private fun PlexPosterImage(px: PlexBrowser, e: PlexEntry, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val wPx = with(d) { maxWidth.roundToPx() }.coerceIn(64, 512)
        val hPx = with(d) { maxHeight.roundToPx() }.coerceIn(64, 512)
        val url = remember(e.thumb, wPx, hPx) { e.thumb?.let { px.source().thumbUrl(it, wPx, hPx) } }
        var bmp by remember(url, wPx, hPx) { mutableStateOf<ImageBitmap?>(url?.let { px.thumbs?.peek(it, wPx, hPx) }) }
        LaunchedEffect(url, wPx, hPx) {
            if (bmp == null && url != null) px.thumbs?.load(url, wPx, hPx)?.let { bmp = it }
        }
        val img = bmp
        if (img != null) {
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            PlexFallbackPoster(e.title, e.type, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PlexFallbackPoster(title: String, type: String, modifier: Modifier) {
    val (a, z) = remember(title) { GeneratedArt.colors(title) }
    val glyph = if (type == "show" || type == "episode") Icons.Rounded.Tv else Icons.Rounded.Movie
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
    Row(modifier.clip(Round10).background(p.glass).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(68.dp).clip(PlexPill).background(p.blush), contentAlignment = Alignment.Center) { MicGlyph(p.onBlush, 32.dp) }
        Spacer(Modifier.width(18.dp))
        Row(Modifier.height(60.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(0.35f, 0.6f, 0.85f, 1f, 0.75f, 0.5f, 0.3f).forEach { k ->
                Box(Modifier.width(7.dp).height((10 + 50 * (level * k).coerceIn(0f, 1f)).dp).clip(PlexPill).background(p.blush))
            }
        }
        Spacer(Modifier.width(20.dp))
        Txt("Listening for Plex…", T.headline(22.sp), p.ink)
    }
}
