package cloud.baes.ultrabar.browser

import androidx.compose.runtime.Immutable

/** One level of the browser's stack. [crumb] is what the header shows for it. */
@Immutable
sealed interface Level {
    val crumb: String
    /** Item pages show big art and actions instead of a row of tiles. */
    val isPage: Boolean get() = false
    /** A-Z lists: a fast knob turn jumps a letter per detent. */
    val alphabetical: Boolean get() = false

    data object Root : Level { override val crumb get() = "Library" }
    data class Sets(val filter: SetsFilter = SetsFilter.Newest) : Level {
        override val crumb get() = "Sets"
        override val alphabetical get() = filter == SetsFilter.ByDj
    }
    data class DjSets(val dj: String) : Level { override val crumb get() = dj }
    data class BrandSets(val brand: String) : Level { override val crumb get() = brand }
    data class SetPage(val set: SetItem) : Level {
        override val crumb get() = set.dj
        override val isPage get() = true
    }
    data class Mos(val filter: MosFilter = MosFilter.All) : Level { override val crumb get() = "MOS" }
    data class Albums(val az: Boolean = false) : Level {
        override val crumb get() = "Albums"
        override val alphabetical get() = az
    }
    data class AlbumPage(val album: AlbumItem, val from: String = "Albums") : Level {
        override val crumb get() = album.album
        override val isPage get() = true
    }
    data object Shows : Level { override val crumb get() = "Shows" }
    data object Fresh : Level { override val crumb get() = "Fresh" }
    data class FreshPage(val item: FreshItem) : Level {
        override val crumb get() = item.channel
        override val isPage get() = true
    }
    /** An MA (or Sonos favourites) browse level. */
    data class Ma(val title: String, val entity: String, val id: String, val type: String, val sonos: Boolean = false) : Level {
        override val crumb get() = title
        val key get() = "$entity|$id|$type"
        override val alphabetical get() = id == "artists" || id == "albums"
    }
    /** A playable MA item with children (album, playlist): art, actions and its tracks. */
    data class MaPage(val item: BrowseItem, val entity: String, val parentArt: String? = null, val sonos: Boolean = false) : Level {
        override val crumb get() = item.title.split(" - ", limit = 2).last()
        override val isPage get() = true
        val key get() = "$entity|${item.contentId}|${item.contentType}"
    }
    data class Search(val query: String, val chip: SearchChip = SearchChip.All) : Level { override val crumb get() = "“$query”" }
    data object Listening : Level { override val crumb get() = "Search" }
    data object PlayIn : Level { override val crumb get() = "Play in" }
}

enum class SetsFilter(val label: String, val lane: String? = null) {
    Newest("Newest"), ByDj("By DJ"),
    Disco("Disco & House", "Disco, Nu-disco & House"), Melodic("Melodic", "Melodic Techno & Progressive"),
    Circuit("Circuit", "Circuit & Vocal Trance"), Festival("Festival", "Festival Mainstage"),
    Brands("Brands"),
}

enum class MosFilter(val label: String) { All("All"), Annuals("Annuals"), Sessions("Sessions"), AU("AU"), UK("UK") }

enum class SearchChip(val label: String) { All("All"), Sets("Sets"), Albums("Albums"), Shows("Shows"), Artists("Artists"), Streaming("Streaming") }

enum class TileKind { SOURCE, ITEM, WIDE, HEAD, ROOM, MESSAGE, TRACK }

/** What MA (or Sonos) plays: HA `music_assistant.play_media` data, or Sonos `media_player.play_media`. */
@Immutable
data class PlayTarget(
    val mediaId: String,
    val mediaType: String,
    val label: String,
    val startItem: String? = null,
    /** Sonos favourites play on media_player.club through the Sonos integration, not MA. */
    val sonos: Boolean = false,
    /** Albums always in order. */
    val album: Boolean = false,
)

@Immutable
sealed interface TileAction {
    data class Open(val level: Level) : TileAction
    data class Play(val target: PlayTarget) : TileAction
    data class Room(val name: String) : TileAction
    data class Chip(val chip: SearchChip) : TileAction
    data object Retry : TileAction
    data object None : TileAction
}

/** One tile in the browser's row. Everything is formatted already: the composable only draws it. */
@Immutable
data class Tile(
    val key: String,
    val title: String,
    val sub: String? = null,
    /** Top-left tag: duration ("1 h 30"), a Fresh reason, "new". */
    val tag: String? = null,
    val art: ArtReq? = null,
    val kind: TileKind = TileKind.ITEM,
    val action: TileAction = TileAction.None,
    /** The corner play button (Play now straight away). */
    val play: PlayTarget? = null,
    /** Paired video exists (camera mark on the tag). */
    val video: Boolean = false,
    val enabled: Boolean = true,
    /** Accent fill (Play in: the room picked; MESSAGE tiles: warn edge). */
    val selected: Boolean = false,
    /** Matches what is playing now (accent frame + "playing"). */
    val playingKey: String? = null,
    /** Badge, apple: "10 fresh", "new". */
    val badge: String? = null,
)

/** A button on an item page. */
@Immutable
data class PageAction(val label: String, val kind: Kind, val target: PlayTarget? = null) {
    enum class Kind { PLAY_NOW, PLAY_NEXT, ADD, KEEP, SKIP }
}
