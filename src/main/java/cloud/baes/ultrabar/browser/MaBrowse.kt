package cloud.baes.ultrabar.browser

import androidx.compose.runtime.Immutable
import cloud.baes.ultrabar.ha.EntityState
import cloud.baes.ultrabar.ha.HaApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** One row of HA's `media_player/browse_media` (or `search_media`). */
@Immutable
data class BrowseItem(
    val title: String,
    val mediaClass: String,
    val contentType: String,
    val contentId: String,
    val canPlay: Boolean,
    val canExpand: Boolean,
    val thumbnail: String?,
) {
    val isArtist: Boolean get() = mediaClass == "artist"
    val isAlbum: Boolean get() = mediaClass == "album"
    val isPlaylist: Boolean get() = mediaClass == "playlist"
    val isTrack: Boolean get() = mediaClass == "track"
    /** MA library items say "Artist - Album" in the title; the artist half, if there is one. */
    val artistPart: String? get() = title.split(" - ", limit = 2).takeIf { it.size == 2 }?.first()?.trim()
    /** MA's play_media type for this row (album, playlist, artist, track, radio). */
    val maType: String get() = when (mediaClass) { "album", "playlist", "artist", "track" -> mediaClass; "channel" -> "radio"; else -> contentType }
}

@Immutable
data class BrowseNode(val item: BrowseItem, val children: List<BrowseItem>, val notShown: Int, val truncated: Boolean)

/**
 * HA's media browser over the WebSocket, for Music Assistant (`media_player.club_2`) and the Sonos
 * favourites (`media_player.club`). Pure parsing + the root filter here; calls through [HaApi.command].
 */
object HaBrowse {
    /** Each level keeps at most this many rows ("Showing the first 500. Search finds the rest."). */
    const val MAX_ROWS = 500

    /** MA root rows the bar never shows (the remote hides the same set). */
    private val HIDDEN_MA = setOf("tracks", "podcasts", "audiobooks")
    const val RADIO_BROWSER = "media-source://radio_browser"

    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.b(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false

    fun item(o: JsonObject) = BrowseItem(
        title = o.s("title").orEmpty(), mediaClass = o.s("media_class").orEmpty(), contentType = o.s("media_content_type").orEmpty(),
        contentId = o.s("media_content_id").orEmpty(), canPlay = o.b("can_play"), canExpand = o.b("can_expand"),
        thumbnail = o.s("thumbnail")?.takeIf { it.isNotBlank() },
    )

    /** A browse result object (the `result` of the WS reply). */
    fun node(result: JsonElement?): BrowseNode? {
        val o = result as? JsonObject ?: return null
        val kids = (o["children"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::item) }.orEmpty()
        return BrowseNode(item(o), kids.take(MAX_ROWS), (o["not_shown"] as? JsonPrimitive)?.intOrNull ?: 0, kids.size > MAX_ROWS)
    }

    /** `search_media`'s `{result: [...]}`. */
    fun searchResults(result: JsonElement?): List<BrowseItem> =
        ((result as? JsonObject)?.get("result") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::item) }.orEmpty()

    /** MA's root without Tracks/Podcasts/Audiobooks and every media source but Radio Browser; Radio stations only when not empty. */
    fun maRoot(children: List<BrowseItem>, radioStations: Int): List<BrowseItem> = children.filter { c ->
        when {
            c.contentId in HIDDEN_MA -> false
            c.contentId == "radio" -> radioStations > 0
            c.contentId.startsWith("media-source://") -> c.contentId == RADIO_BROWSER
            else -> true
        }
    }

    fun browseMsg(entity: String, id: String?, type: String?): JsonObject = buildJsonObject {
        put("type", "media_player/browse_media")
        put("entity_id", entity)
        if (id != null) put("media_content_id", id)
        if (type != null) put("media_content_type", type)
    }

    suspend fun browse(ha: HaApi, entity: String, id: String? = null, type: String? = null): BrowseNode? =
        node(ha.command(browseMsg(entity, id, type), timeoutMs = 12_000))

    /** MA's own search through HA (`media_player/search_media`: no admin needed, unlike config_entries for music_assistant.search). */
    suspend fun search(ha: HaApi, entity: String, query: String, classes: List<String>? = null): List<BrowseItem>? {
        val r = ha.command(buildJsonObject {
            put("type", "media_player/search_media")
            put("entity_id", entity)
            put("search_query", query)
            if (classes != null) put("media_filter_classes", JsonArray(classes.map { JsonPrimitive(it) }))
        }, timeoutMs = 12_000) ?: return null
        return searchResults(r)
    }
}

/** MA thumbnail URLs: MA's imageproxy only takes size 160, 256 or 512, and size=0 is the original (up to 672 KB). */
object ArtUrls {
    const val TILE = 160
    const val DETAIL = 256

    fun isMaProxy(url: String): Boolean = "/imageproxy/" in url

    fun sized(url: String, size: Int): String {
        if (!isMaProxy(url)) return url
        val s = if (size <= 160) 160 else if (size <= 256) 256 else 512
        return if (Regex("""[?&]size=\d+""").containsMatchIn(url)) url.replace(Regex("""([?&])size=\d+"""), "$1size=$s")
        else url + (if ('?' in url) "&" else "?") + "size=$s"
    }
}

/** A room the browser can play in: [entity] is its Music Assistant player, null = not in MA (shown disabled). */
@Immutable
data class MaRoom(val name: String, val entity: String?)

/**
 * The MA player for each room, found by friendly name + the `mass_player_type` attribute only
 * Music Assistant sets, never by slug: the ids are messy (Office = `media_player.bathroom_2`)
 * and change when MA reloads its Sonos provider. `app_id` can't identify them: while a speaker
 * plays from outside MA it holds that source's name ("The Annual 2026"). MA 2.11 reports Sonos
 * rooms as type "unknown" (2026-12-18), so only groups and lights are ruled out.
 */
object MaRooms {
    val NAMES = listOf("Club", "Living Room", "Bedroom", "Bathroom", "Office")
    /** Seen 2026-12-12; only used to subscribe to their states, never trusted for the mapping. */
    val CANDIDATES get() = cloud.baes.ultrabar.core.E.MA_PLAYERS

    private val NOT_A_ROOM = setOf("group", "light")

    fun isMaPlayer(s: EntityState): Boolean {
        if (!s.entityId.startsWith("media_player.") || s.state == "unavailable") return false
        val type = s.attrString("mass_player_type") ?: return s.attrString("app_id") == "music_assistant"
        return type !in NOT_A_ROOM
    }

    fun resolve(states: Collection<EntityState>): List<MaRoom> {
        val ma = states.filter(::isMaPlayer)
        return NAMES.map { n -> MaRoom(n, ma.filter { it.friendlyName.equals(n, ignoreCase = true) }.minByOrNull { it.entityId.length }?.entityId) }
    }

    fun complete(rooms: List<MaRoom>): Boolean = rooms.count { it.entity != null } >= 4

    /** States out of a `get_states` reply (only the attributes the resolver reads). */
    fun parseStates(result: JsonElement?): List<EntityState> = (result as? JsonArray)?.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = (o["entity_id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        if (!id.startsWith("media_player.")) return@mapNotNull null
        val a = o["attributes"] as? JsonObject ?: JsonObject(emptyMap())
        EntityState(id, (o["state"] as? JsonPrimitive)?.contentOrNull ?: "unknown",
            JsonObject(a.filterKeys { it in setOf("friendly_name", "app_id", "mass_player_type") }))
    }.orEmpty()
}
