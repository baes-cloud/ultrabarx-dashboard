package cloud.baes.ultrabar.browser

import androidx.compose.runtime.Immutable

/** A filter chip in the browser's header. [to] replaces the current level (same depth). */
@Immutable
data class HeaderChip(val label: String, val count: String? = null, val selected: Boolean = false, val to: Level? = null, val chip: SearchChip? = null)

/** An item page's big art, title and meta line. */
@Immutable
data class PageInfo(val title: String, val meta: String, val art: ArtReq, val wide: Boolean = false, val note: String? = null)

/**
 * Pure: the tiles, chips and page content for a browser state. The composables only draw what
 * this returns, and the knob moves over the same lists, so both are tested here without a screen.
 */
object Rows {
    fun setTile(s: SetItem, titleIsEvent: Boolean = false) = Tile(
        key = s.id,
        title = if (titleIsEvent) s.event else s.dj,
        sub = if (titleIsEvent) s.year ?: s.laneShort else s.event,
        tag = s.dur.ifEmpty { null },
        art = ArtReq.SetsItem(s.id, s.event, s.djRaw, s.kind),
        action = TileAction.Open(Level.SetPage(s)),
        play = setTarget(s),
        video = s.video != null,
        playingKey = s.uri,
    )

    fun albumTileOf(a: AlbumItem) = RowsMore.albumTile(a)

    fun setTarget(s: SetItem) = PlayTarget(s.uri, "track", s.dj.ifEmpty { s.event })

    fun albumTarget(a: AlbumItem, startItem: String? = null) = PlayTarget(a.uri, "album", a.shortName, startItem = startItem, album = true)

    private fun sourceTile(key: String, title: String, sub: String, urls: List<String>, to: Level, badge: String? = null) = Tile(
        key = "src:$key", title = title, sub = sub, kind = TileKind.SOURCE,
        art = ArtReq.Collage("collage:$key:${urls.joinToString(",")}", title, urls), action = TileAction.Open(to), badge = badge,
    )

    /** The current level's row. */
    fun row(s: BrowserState): List<Tile> = when (val lv = s.level) {
        Level.Root -> root(s)
        is Level.Sets -> sets(s, lv)
        is Level.DjSets -> s.library.setsBy(lv.dj).map { setTile(it, titleIsEvent = true) }
        is Level.BrandSets -> s.library.byBrand(lv.brand).map { setTile(it) }
        Level.PlayIn -> rooms(s)
        else -> extraRow(s, lv)
    }

    /** Levels added after the shell (MOS, albums, shows, MA, Fresh, search): see [RowsMore]. */
    private fun extraRow(s: BrowserState, lv: Level): List<Tile> = RowsMore.row(s, lv)

    private fun root(s: BrowserState): List<Tile> = buildList {
        val lib = s.library
        val setsUrl = { id: String -> "/art/$id" }
        when (s.setsStatus) {
            SetsStatus.OFFLINE -> add(Tile("sets-offline", "Bæo Sets didn't answer", "Sets, Fresh, MOS, Albums and Shows live on your local Sets server (sets.local:8097).",
                kind = TileKind.MESSAGE, action = TileAction.Retry, selected = true))
            else -> {
                add(sourceTile("sets", "Sets", "${lib.sets.size} sets", lib.newest.take(4).map { setsUrl(it.id) }, Level.Sets()))
                if (s.fresh.items.isNotEmpty()) add(sourceTile("fresh", "Fresh", "${s.fresh.items.size} this week", s.fresh.items.take(4).map { it.thumb }, Level.Fresh,
                    badge = if (s.freshUnseen) "new" else null))
                if (lib.mos.isNotEmpty()) add(sourceTile("mos", "MOS", "${lib.mos.size} albums", lib.mos.take(4).map { setsUrl(it.id) }, Level.Mos()))
                if (lib.albums.isNotEmpty()) add(sourceTile("albums", "Albums", "${lib.albums.size} albums", lib.albumsNewest.filter { !it.isMos }.take(4).map { setsUrl(it.id) }, Level.Albums()))
                if (lib.shows.isNotEmpty()) add(sourceTile("shows", "Shows", "${lib.shows.size} episodes", lib.showsNewest.take(4).map { setsUrl(it.id) }, Level.Shows))
            }
        }
        val club = s.roomEntity("Club") ?: "media_player.club_2"
        val order = listOf("playlists", "artists", "albums", "radio", HaBrowse.RADIO_BROWSER)
        s.maRoot?.sortedBy { m -> order.indexOf(m.contentId).let { if (it < 0) 99 else it } }?.forEach { m ->
            val (title, sub) = when (m.contentId) {
                "playlists" -> "Playlists" to "MA library"
                "artists" -> "Artists" to "MA library"
                "albums" -> "MA Albums" to "MA library"
                "radio" -> "Radio" to "MA stations"
                HaBrowse.RADIO_BROWSER -> "Radio" to "Radio Browser"
                else -> m.title to "MA"
            }
            add(Tile("ma:${m.contentId}", title, sub, kind = TileKind.SOURCE, art = ArtReq.Ma(m, entity = club),
                action = TileAction.Open(Level.Ma(title, club, m.contentId, m.contentType))))
        }
        if (s.sonosUp) add(Tile("sonos:fav", "Favourites", "Sonos", kind = TileKind.SOURCE,
            art = ArtReq.Collage("collage:sonos", "Favourites", emptyList()),
            action = TileAction.Open(Level.Ma("Favourites", "media_player.club", "", "favorites", sonos = true))))
    }

    private fun sets(s: BrowserState, lv: Level.Sets): List<Tile> {
        val lib = s.library
        return when (lv.filter) {
            SetsFilter.Newest -> lib.newest.map { setTile(it) }
            SetsFilter.ByDj -> lib.djs.map { dj ->
                val theirs = lib.setsBy(dj)
                val first = theirs.first()
                Tile("dj:$dj", dj, "${theirs.size} set" + if (theirs.size == 1) "" else "s",
                    art = ArtReq.SetsItem(first.id, first.event, first.djRaw), action = TileAction.Open(Level.DjSets(dj)))
            }
            SetsFilter.Brands -> lib.brands.map { b ->
                val theirs = lib.byBrand(b)
                val first = theirs.first()
                Tile("brand:$b", b, "${theirs.size} set" + if (theirs.size == 1) "" else "s",
                    art = ArtReq.SetsItem(first.id, first.event, first.djRaw), action = TileAction.Open(Level.BrandSets(b)))
            }
            else -> lib.inLane(lv.filter.lane!!).map { setTile(it) }
        }
    }

    /** Play in: one tile per room, Bathroom disabled ("not in MA"). */
    fun rooms(s: BrowserState): List<Tile> = s.rooms.map { r ->
        val joined = s.joined
        val sub = when {
            r.entity == null -> "not in MA"
            r.name == "Club" -> if (joined.isEmpty()) "alone" else "+ " + joined.joinToString(" + ") + " joined"
            r.name in joined -> "in the Club group"
            else -> "alone"
        }
        Tile("room:${r.name}", r.name, sub, kind = TileKind.ROOM, action = TileAction.Room(r.name), enabled = r.entity != null, selected = r.name == s.room)
    }

    /** "Club +1": the room picked, and how many rooms are grouped with it. */
    fun roomChip(s: BrowserState): Pair<String, String?> =
        s.room to if (s.room == "Club" && s.joined.isNotEmpty()) "+${s.joined.size}" else null

    /** Header filter chips for the level. */
    fun chips(s: BrowserState): List<HeaderChip> = when (val lv = s.level) {
        is Level.Sets -> SetsFilter.entries.filter { it.lane == null || s.library.lanes.contains(it.lane) || s.library.sets.any { x -> x.lane == it.lane } }
            .map { HeaderChip(it.label, selected = it == lv.filter, to = Level.Sets(it)) }
        else -> RowsMore.chips(s, lv)
    }

    // ---- pages -------------------------------------------------------------------------------

    fun pageInfo(s: BrowserState): PageInfo? = when (val lv = s.level) {
        is Level.SetPage -> {
            val x = lv.set
            val more = s.library.setsBy(x.dj).size - 1
            val meta = listOfNotNull(x.year, x.dur.ifEmpty { null }, x.lane.ifEmpty { null }, x.brand.ifEmpty { null }?.takeIf { it !in x.event },
                if (more > 0) "$more more by ${x.dj.split(' ').first()}" else null).joinToString(" · ")
            PageInfo(x.event, meta, ArtReq.SetsItem(x.id, x.event, x.djRaw, x.kind))
        }
        else -> RowsMore.pageInfo(s, lv)
    }

    fun pageActions(s: BrowserState): List<PageAction> = when (val lv = s.level) {
        is Level.SetPage -> playActions(setTarget(lv.set))
        else -> RowsMore.pageActions(s, lv)
    }

    fun playActions(t: PlayTarget, nowLabel: String = "Play now") = listOf(
        PageAction(nowLabel, PageAction.Kind.PLAY_NOW, t),
        PageAction("Play next", PageAction.Kind.PLAY_NEXT, t),
        PageAction("Add to queue", PageAction.Kind.ADD, t),
    )

    /** Track cards on album pages (play the album from that track). */
    fun trackTargets(s: BrowserState): List<PlayTarget> = RowsMore.trackTargets(s, s.level)

    fun trackCards(s: BrowserState): List<Tile> = RowsMore.trackCards(s, s.level)
}
