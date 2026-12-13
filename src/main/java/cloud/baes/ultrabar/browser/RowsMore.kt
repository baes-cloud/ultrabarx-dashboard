package cloud.baes.ultrabar.browser

/** Rows for the levels beyond the shell: MOS, albums, shows, MA and Sonos, Fresh, search (B10 steps 4 to 6). */
object RowsMore {
    fun row(s: BrowserState, lv: Level): List<Tile> = when (lv) {
        is Level.Mos -> mos(s.library, lv.filter).map { albumTile(it, mos = true) }
        is Level.Albums -> (if (lv.az) s.library.albums.sortedBy { it.album.lowercase() } else s.library.albumsNewest).map { albumTile(it) }
        Level.Shows -> s.library.showsNewest.map { Rows.setTile(it) }
        is Level.Ma -> ma(s, lv)
        Level.Fresh -> s.fresh.items.map { f ->
            Tile(f.id, f.title, listOf(f.channel, f.dur).filter { it.isNotEmpty() }.joinToString(" · "), tag = f.tag, kind = TileKind.WIDE,
                art = ArtReq.Fresh(f.id, f.title, f.thumb), action = TileAction.Open(Level.FreshPage(f)))
        }
        is Level.Search -> SearchRows.row(s, lv)
        else -> emptyList()
    }

    /** MOS wall filters: Annuals, Sessions, AU, UK. */
    fun mos(lib: SetsLibrary, f: MosFilter): List<AlbumItem> = lib.mos.filter {
        when (f) {
            MosFilter.All -> true
            MosFilter.Annuals -> "annual" in it.album.lowercase()
            MosFilter.Sessions -> "session" in it.album.lowercase()
            MosFilter.AU -> it.edition == "AU"
            MosFilter.UK -> it.edition == "UK"
        }
    }

    fun albumTile(a: AlbumItem, mos: Boolean = false) = Tile(
        key = a.id,
        title = a.shortName,
        sub = if (mos) listOfNotNull(a.edition, "${a.tracks} tracks").joinToString(" · ") else a.artist,
        art = ArtReq.SetsAlbum(a.id, a.album),
        action = TileAction.Open(Level.AlbumPage(a, if (mos) "MOS" else "Albums")),
        play = Rows.albumTarget(a),
        playingKey = a.uri,
    )

    private fun ma(s: BrowserState, lv: Level.Ma): List<Tile> {
        if (!s.ma.containsKey(lv.key)) return emptyList() // loading
        val node = s.ma[lv.key] ?: return listOf(Tile("ma-failed", "Music Assistant didn't answer", "Through HA, on ${lv.entity}.",
            kind = TileKind.MESSAGE, action = TileAction.None, selected = true))
        val parentArt = node.item.thumbnail
        val tiles = node.children.map { maTile(it, lv.entity, lv.sonos, parentArt) }
        return if (node.truncated) tiles + Tile("ma-more", "Showing the first ${HaBrowse.MAX_ROWS}", "Search finds the rest.", kind = TileKind.HEAD) else tiles
    }

    fun maTile(c: BrowseItem, entity: String, sonos: Boolean = false, parentArt: String? = null): Tile {
        val art = if (sonos) ArtReq.Sonos(c) else ArtReq.Ma(c, parentArt, entity)
        val target = maTarget(c, sonos)
        val (title, sub) = c.title.split(" - ", limit = 2).let { if (it.size == 2 && (c.isAlbum || c.isTrack || sonos)) it[1] to it[0] else c.title to subFor(c) }
        val action = when {
            // Albums and playlists open a page (art, actions, tracks); artists and folders drill in.
            c.canExpand && (c.isAlbum || c.isPlaylist) -> TileAction.Open(Level.MaPage(c, entity, parentArt, sonos))
            c.canExpand -> TileAction.Open(Level.Ma(c.title, entity, c.contentId, c.contentType, sonos))
            target != null -> TileAction.Play(target)
            else -> TileAction.None
        }
        return Tile("ma:${c.contentId}", title, sub, art = art, action = action,
            play = target?.takeIf { action !is TileAction.Play }, playingKey = c.contentId, kind = TileKind.ITEM)
    }

    private fun subFor(c: BrowseItem): String? = when {
        c.isArtist -> "artist"
        c.isPlaylist -> "playlist"
        c.mediaClass == "directory" -> null
        else -> null
    }

    fun maTarget(c: BrowseItem, sonos: Boolean, startItem: String? = null): PlayTarget? {
        if (!c.canPlay) return null
        val label = c.title.split(" - ", limit = 2).last()
        return if (sonos) PlayTarget(c.contentId, c.contentType, label, sonos = true)
        else PlayTarget(c.contentId, c.maType, label, startItem = startItem, album = c.isAlbum)
    }

    fun chips(s: BrowserState, lv: Level): List<HeaderChip> = when (lv) {
        is Level.Mos -> MosFilter.entries.map { f -> HeaderChip(f.label, selected = f == lv.filter, to = Level.Mos(f)) }
        is Level.Albums -> listOf(HeaderChip("Newest", selected = !lv.az, to = Level.Albums(false)), HeaderChip("A-Z", selected = lv.az, to = Level.Albums(true)))
        is Level.Search -> SearchRows.chips(s, lv)
        else -> emptyList()
    }

    fun pageInfo(s: BrowserState, lv: Level): PageInfo? = when (lv) {
        is Level.AlbumPage -> {
            val a = lv.album
            val n = s.tracks[a.uri]?.size ?: a.tracks
            PageInfo(a.shortName, listOfNotNull(a.artist, a.edition, a.year, "$n tracks · in order").joinToString(" · "), ArtReq.SetsAlbum(a.id, a.album))
        }
        is Level.MaPage -> {
            val node = s.ma[lv.key]
            val n = node?.children?.size
            val kind = when { lv.item.isPlaylist -> "Playlist"; lv.item.isAlbum -> "Album"; else -> lv.item.mediaClass.replaceFirstChar { it.uppercase() } }
            val by = lv.item.artistPart
            PageInfo(lv.item.title.split(" - ", limit = 2).last(), listOfNotNull(kind, by, n?.let { "$it tracks" + if (lv.item.isAlbum) " · in order" else "" }).joinToString(" · "),
                if (lv.sonos) ArtReq.Sonos(lv.item) else ArtReq.Ma(lv.item, lv.parentArt, lv.entity))
        }
        is Level.FreshPage -> {
            val f = lv.item
            PageInfo(f.title, listOfNotNull(f.channel, f.dur.ifEmpty { null }, f.tag).joinToString(" · "), ArtReq.Fresh(f.id, f.title, f.thumb), wide = true)
        }
        else -> null
    }

    fun pageActions(s: BrowserState, lv: Level): List<PageAction> = when (lv) {
        is Level.AlbumPage -> Rows.playActions(Rows.albumTarget(lv.album), "Play album")
        is Level.MaPage -> maTarget(lv.item, lv.sonos)?.let { Rows.playActions(it, if (lv.item.isAlbum) "Play album" else "Play now") }.orEmpty()
            .let { if (lv.sonos) it.take(1) else it }
        is Level.FreshPage -> listOf(PageAction("Keep", PageAction.Kind.KEEP), PageAction("Skip", PageAction.Kind.SKIP))
        else -> emptyList()
    }

    fun trackTargets(s: BrowserState, lv: Level): List<PlayTarget> = when (lv) {
        is Level.AlbumPage -> s.tracks[lv.album.uri].orEmpty().map { t -> Rows.albumTarget(lv.album, startItem = t.uri(lv.album.uri)) }
        is Level.MaPage -> if (lv.sonos) emptyList() else s.ma[lv.key]?.children.orEmpty().filter { it.canPlay }.mapNotNull { t -> maTarget(lv.item, false, startItem = t.contentId) }
        else -> emptyList()
    }

    fun trackCards(s: BrowserState, lv: Level): List<Tile> = when (lv) {
        is Level.AlbumPage -> s.tracks[lv.album.uri].orEmpty().mapIndexed { i, t ->
            Tile("t:${t.rel}", "${i + 1}  ${t.title}", t.artist, kind = TileKind.TRACK, playingKey = t.uri(lv.album.uri))
        }
        is Level.MaPage -> if (lv.sonos) emptyList() else s.ma[lv.key]?.children.orEmpty().filter { it.canPlay }.mapIndexed { i, t ->
            val parts = t.title.split(" - ", limit = 2)
            Tile("t:${t.contentId}", "${i + 1}  ${parts.last()}", parts.takeIf { it.size == 2 }?.first(), kind = TileKind.TRACK, playingKey = t.contentId)
        }
        else -> emptyList()
    }
}

/**
 * Voice search results: Bæo Sets first (sets, albums, shows), then MA's library (artists, albums,
 * playlists); streaming hits only under the Streaming chip. Group head tiles split the row under All.
 */
object SearchRows {
    private fun head(key: String, label: String, n: Int) = Tile("head:$key", label, "$n", kind = TileKind.HEAD,
        action = TileAction.Chip(when (key) { "sets" -> SearchChip.Sets; "albums" -> SearchChip.Albums; "shows" -> SearchChip.Shows; "artists" -> SearchChip.Artists; else -> SearchChip.All }))

    private fun clubEntity(s: BrowserState) = s.roomEntity("Club") ?: "media_player.club_2"

    private fun sets(s: BrowserState, r: SearchResults): List<Tile> {
        val hits = r.sets?.sets.orEmpty()
        // Every hit the same DJ: the event is the interesting part.
        val oneDj = hits.size > 1 && hits.map { it.dj }.distinct().size == 1
        return hits.map { Rows.setTile(it, titleIsEvent = oneDj) }
    }
    private fun albums(s: BrowserState, r: SearchResults): List<Tile> =
        r.sets?.albums.orEmpty().map { a -> Rows.albumTileOf(a) } + r.ma.orEmpty().filter { it.isAlbum }.map { RowsMore.maTile(it, clubEntity(s)) }
    private fun shows(r: SearchResults): List<Tile> = r.sets?.shows.orEmpty().map { Rows.setTile(it) }
    private fun artists(s: BrowserState, r: SearchResults): List<Tile> = r.ma.orEmpty().filter { it.isArtist }.map { RowsMore.maTile(it, clubEntity(s)) }
    private fun otherMa(s: BrowserState, r: SearchResults): List<Tile> = r.ma.orEmpty().filter { !it.isArtist && !it.isAlbum }.map { RowsMore.maTile(it, clubEntity(s)) }
    private fun streaming(s: BrowserState, r: SearchResults): List<Tile> = r.streaming.orEmpty().map { RowsMore.maTile(it, clubEntity(s)) }

    fun row(s: BrowserState, lv: Level.Search): List<Tile> {
        val r = s.search[lv.query] ?: return emptyList()
        return when (lv.chip) {
            SearchChip.Sets -> sets(s, r)
            SearchChip.Albums -> albums(s, r)
            SearchChip.Shows -> shows(r)
            SearchChip.Artists -> artists(s, r)
            SearchChip.Streaming -> streaming(s, r)
            SearchChip.All -> buildList {
                fun group(key: String, label: String, t: List<Tile>) { if (t.isNotEmpty()) { add(head(key, label, t.size)); addAll(t) } }
                group("sets", "Sets", sets(s, r))
                group("albums", "Albums", albums(s, r))
                group("shows", "Shows", shows(r))
                group("artists", "Artists", artists(s, r))
                group("ma", "Music Assistant", otherMa(s, r))
            }
        }
    }

    fun chips(s: BrowserState, lv: Level.Search): List<HeaderChip> {
        val r = s.search[lv.query] ?: SearchResults()
        fun c(chip: SearchChip, n: Int?) = HeaderChip(chip.label, n?.toString(), selected = lv.chip == chip, chip = chip)
        // Empty groups get no chip (the one picked stays, so it can be tapped off).
        fun n(chip: SearchChip, count: Int) = if (count > 0 || lv.chip == chip) c(chip, count) else null
        return listOfNotNull(
            c(SearchChip.All, null),
            n(SearchChip.Sets, sets(s, r).size),
            n(SearchChip.Albums, albums(s, r).size),
            n(SearchChip.Shows, shows(r).size),
            n(SearchChip.Artists, artists(s, r).size),
            c(SearchChip.Streaming, null),
        )
    }

    /** Still waiting on one of the two searches. */
    fun pending(s: BrowserState, lv: Level.Search): Boolean = s.search[lv.query]?.let { it.sets == null || !it.done } ?: true
}
