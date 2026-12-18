package cloud.baes.ultrabar.plex

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder

/** A video library section on the Plex server (Movies, TV, MTV, etc.). */
@Immutable
data class PlexSection(val key: String, val title: String, val type: String)

/** One film, TV show, season, episode or music video from Plex. */
@Immutable
data class PlexEntry(
    val key: String,
    val type: String,
    val title: String,
    val subtitle: String,
    val thumb: String?,
    val watched: Boolean = false,
    val resume: Boolean = false,
    val wideThumb: Boolean = false,
    val badge: String? = null,
    val parentKey: String? = null,
    /** How far in, 0 to 1, when Plex says (films and episodes part watched). */
    val progress: Float? = null,
) {
    val playable: Boolean get() = type == "movie" || type == "episode" || type == "clip"
}

/** Library sort and filter chips, matching the Astrion remote 1:1. */
enum class PlexSort(val label: String, val query: String, val alphabetical: Boolean) {
    TITLE("A–Z", "sort=titleSort", alphabetical = true),
    ADDED("Recently added", "sort=addedAt:desc", alphabetical = false),
    UNWATCHED("Unwatched", "unwatched=1&sort=titleSort", alphabetical = true),
}

/** Home shelves matching Astrion's PlexCard rows. */
enum class PlexShelf(val label: String) {
    ON_DECK("On Deck"),
    NEW_TV("New TV"),
    ADDED_TV("Added TV"),
    ADDED_MOVIES("Added Movies");

    fun path(sections: List<PlexSection>): String {
        val tv = sections.firstOrNull { it.type == "show" }?.key ?: "2"
        val movies = sections.firstOrNull { it.type == "movie" }?.key ?: "1"
        return when (this) {
            ON_DECK -> "/library/onDeck"
            NEW_TV -> "/library/sections/$tv/newest"
            ADDED_TV -> "/library/sections/$tv/recentlyAdded"
            ADDED_MOVIES -> "/library/sections/$movies/recentlyAdded"
        }
    }
}

/** URL builders, deep links and JSON parsers for Plex Media Server. */
object PlexUrl {
    val DEFAULT_SECTIONS = listOf(
        PlexSection("1", "Movies", "movie"),
        PlexSection("2", "TV", "show"),
        PlexSection("4", "MTV", "movie"),
    )

    /** [host] + [path], with `X-Plex-Token` appended when set. */
    fun url(host: String, token: String, path: String): String {
        val base = host.trim().trimEnd('/')
        val sep = if ('?' in path) "&" else "?"
        return base + path + if (token.isBlank()) "" else "${sep}X-Plex-Token=$token"
    }

    /** Server-scaled poster or episode still, so the bar decodes no more than it draws. */
    fun thumbUrl(host: String, token: String, thumb: String, widthPx: Int, heightPx: Int): String {
        val inner = URLEncoder.encode(thumb, "UTF-8")
        return url(host, token, "/photo/:/transcode?width=$widthPx&height=$heightPx&minSize=1&upscale=1&url=$inner")
    }

    /**
     * Exact Astrion cold-TV Plex deep link over ADB: wakes the Streamer, fires CEC One Touch Play
     * so the TV switches to the Streamer's HDMI input, then launches Plex straight into [ratingKey]
     * at its stored resume offset.
     */
    fun deepLink(machineId: String, ratingKey: String): String =
        "input keyevent KEYCODE_WAKEUP; sleep 1; cmd hdmi_control onetouchplay; " +
            "am start -a android.intent.action.VIEW " +
            "-d 'plex://server://$machineId/com.plexapp.plugins.library/library/metadata/$ratingKey'"

    fun emptyMessage(host: String, error: String?): String = when {
        host.isBlank() || "YOUR_" in host -> "Set your Plex server URL in Settings > Plex"
        error != null -> "Can't reach Plex (${host.substringAfter("://")}: $error)"
        else -> "Nothing to show here yet"
    }
}

/** Pure JSON parsers for Plex's `MediaContainer` payloads. */
object PlexParse {
    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun mc(o: JsonObject?): JsonObject? = o?.get("MediaContainer") as? JsonObject

    fun machineId(o: JsonObject?): String? = mc(o)?.s("machineIdentifier")

    fun totalSize(o: JsonObject?): Int? = mc(o)?.s("totalSize")?.toIntOrNull()
        ?: mc(o)?.s("size")?.toIntOrNull()

    fun sections(o: JsonObject?): List<PlexSection> {
        val dirs = mc(o)?.get("Directory") as? JsonArray ?: return emptyList()
        return dirs.mapNotNull { el ->
            val d = el as? JsonObject ?: return@mapNotNull null
            val key = d.s("key") ?: return@mapNotNull null
            val title = d.s("title") ?: return@mapNotNull null
            val type = d.s("type") ?: return@mapNotNull null
            if (type != "movie" && type != "show") return@mapNotNull null
            PlexSection(key, title, type)
        }
    }

    /** Parses library grids, show seasons, and season episodes. */
    fun entries(o: JsonObject?, shelfStyle: Boolean = false): List<PlexEntry> {
        val meta = mc(o)?.get("Metadata") as? JsonArray ?: return emptyList()
        return meta.mapNotNull { (it as? JsonObject)?.let { m -> entry(m, shelfStyle) } }
    }

    fun entry(m: JsonObject, shelfStyle: Boolean = false): PlexEntry? {
        val key = m.s("ratingKey") ?: return null
        val type = m.s("type") ?: "video"
        val leaves = m.s("leafCount")?.toIntOrNull()
        val viewedLeaves = m.s("viewedLeafCount")?.toIntOrNull()
        val watched = when {
            leaves != null && viewedLeaves != null -> leaves > 0 && viewedLeaves >= leaves
            else -> (m.s("viewCount")?.toIntOrNull() ?: 0) > 0
        }
        val resume = (m.s("viewOffset")?.toLongOrNull() ?: 0L) > 0L
        val length = m.s("duration")?.toLongOrNull() ?: 0L
        val progress = if (resume && length > 0) ((m.s("viewOffset")?.toFloatOrNull() ?: 0f) / length).coerceIn(0.02f, 1f) else null
        val se = listOfNotNull(m.s("parentIndex")?.let { "S$it" }, m.s("index")?.let { "E$it" })
            .joinToString("").ifBlank { null }

        if (shelfStyle && type == "episode") {
            return PlexEntry(
                key = key,
                type = type,
                title = m.s("grandparentTitle") ?: m.s("title") ?: "?",
                subtitle = se ?: m.s("title").orEmpty(),
                thumb = m.s("grandparentThumb") ?: m.s("thumb"),
                watched = watched,
                resume = resume,
                progress = progress,
                wideThumb = false,
                badge = se,
                parentKey = m.s("parentRatingKey"),
            )
        }
        if (shelfStyle && type == "season") {
            return PlexEntry(
                key = key,
                type = type,
                title = m.s("parentTitle") ?: m.s("title") ?: "?",
                subtitle = m.s("title").orEmpty(),
                thumb = m.s("parentThumb") ?: m.s("thumb"),
                watched = watched,
                resume = resume,
                progress = progress,
                wideThumb = false,
                parentKey = m.s("parentRatingKey"),
            )
        }

        val subtitle = when (type) {
            "show" -> listOfNotNull(m.s("year"), leaves?.let { "$it ep" + if (it == 1) "" else "s" }).joinToString(" · ")
            "season" -> leaves?.let { "$it ep" + if (it == 1) "" else "s" }.orEmpty()
            "episode" -> listOfNotNull(m.s("grandparentTitle"), se).joinToString(" · ")
            else -> listOfNotNull(m.s("year"), m.s("librarySectionTitle")?.takeIf { it != "Movies" }).joinToString(" · ")
        }
        return PlexEntry(
            key = key,
            type = type,
            title = m.s("title") ?: "?",
            subtitle = subtitle,
            thumb = if (type == "episode") m.s("thumb") ?: m.s("grandparentThumb") else m.s("thumb"),
            watched = watched,
            resume = resume,
            progress = progress,
            wideThumb = type == "episode",
            badge = if (type == "episode") se else null,
            parentKey = m.s("parentRatingKey"),
        )
    }

    /** Parses `/hubs/search` into Astrion's exact groups: Movies, TV shows, Episodes, MTV. */
    fun searchHubs(o: JsonObject?): List<Pair<String, List<PlexEntry>>> {
        val hubs = mc(o)?.get("Hub") as? JsonArray ?: return emptyList()
        val groups = linkedMapOf<String, MutableList<PlexEntry>>()
        hubs.forEach { h ->
            val hub = h as? JsonObject ?: return@forEach
            if (hub.s("type") !in setOf("movie", "show", "episode", "clip")) return@forEach
            (hub["Metadata"] as? JsonArray).orEmpty().forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val e = entry(obj, shelfStyle = false) ?: return@forEach
                val group = when (e.type) {
                    "show" -> "TV shows"
                    "episode" -> "Episodes"
                    else -> obj.s("librarySectionTitle") ?: "Movies"
                }
                groups.getOrPut(group) { mutableListOf() } += e
            }
        }
        return groups.toList()
    }
}
