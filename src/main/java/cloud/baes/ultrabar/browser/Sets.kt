package cloud.baes.ultrabar.browser

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Bæo Sets (LAN music library service, http://sets.local:8097): models and display formatting.
 * Everything the tiles show is worked out here once, when the library is parsed, never per frame.
 */

/** A DJ set or a radio show episode. [uri] is the MA filesystem URI Sets itself sends to MA. */
@Immutable
data class SetItem(
    val id: String,
    val kind: String, // "set" or "show"
    val path: String,
    val rawTitle: String,
    val djRaw: String,
    val brand: String,
    val lane: String,
    val date: String,
    val durSec: Int,
    val video: String?,
    val uri: String,
    val mtime: Long,
) {
    val dj: String = Fmt.niceName(djRaw)
    /** "Glitterbox, Ministry of Sound, London": no "DJ @", no "(2026-00-00)". Shows: the episode name. */
    val event: String = if (kind == "show") Fmt.episode(path, rawTitle) else Fmt.cleanEvent(rawTitle, djRaw)
    val dur: String = Fmt.dur(durSec)
    val year: String? = Fmt.year(date)
    val laneShort: String? = Fmt.laneShort(lane)
    val art: String get() = "/art/$id"
}

@Immutable
data class AlbumItem(
    val id: String,
    val folder: String,
    val album: String,
    val artist: String,
    val date: String,
    val genre: String,
    val tracks: Int,
    val uri: String,
) {
    val isMos: Boolean get() = artist.equals("Ministry of Sound", ignoreCase = true)
    /** "AU" / "UK" from "(AU)", "(UK, MOSA052L)" and the like, or null. */
    val edition: String? = Regex("""\((AU|UK|US|EU)\b""").find(album)?.groupValues?.get(1)
    /** The album name without its edition bracket: "The Annual 2026". */
    val shortName: String = album.replace(Regex("""\s*\((AU|UK|US|EU)\b[^)]*\)"""), "").trim().ifEmpty { album }
    val year: String? = Fmt.year(date)
}

@Immutable
data class SetsLibrary(
    val sets: List<SetItem>,
    val shows: List<SetItem>,
    val albums: List<AlbumItem>,
    val built: Long,
    val lanes: List<String>,
) {
    /** Newest first, by when the file landed on the NAS (what Bæo Sets calls "Newest"). */
    val newest: List<SetItem> by lazy { sets.sortedByDescending { it.mtime } }
    val showsNewest: List<SetItem> by lazy { shows.sortedWith(compareByDescending<SetItem> { it.path.substringAfterLast('/').take(10) }.thenByDescending { it.mtime }) }
    val djs: List<String> by lazy { sets.map { it.dj }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() } }
    val brands: List<String> by lazy { sets.map { it.brand }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val mos: List<AlbumItem> by lazy { albums.filter { it.isMos }.sortedByDescending { it.date } }
    val albumsNewest: List<AlbumItem> by lazy { albums.sortedByDescending { it.date } }
    fun setsBy(dj: String): List<SetItem> = newest.filter { it.dj.equals(dj, ignoreCase = true) }
    fun inLane(lane: String): List<SetItem> = newest.filter { it.lane == lane }
    fun byBrand(brand: String): List<SetItem> = newest.filter { it.brand == brand }

    companion object { val EMPTY = SetsLibrary(emptyList(), emptyList(), emptyList(), 0, emptyList()) }
}

/** A Fresh pick: a YouTube upload the scorer liked this week. Not playable until kept and filed. */
@Immutable
data class FreshItem(
    val id: String,
    val title: String,
    val durSec: Int,
    val channel: String,
    val url: String,
    val why: List<String>,
    val source: String,
) {
    /** YouTube's 320 x 180 thumbnail, the browser's only internet fetch. */
    val thumb: String get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
    val dur: String = Fmt.dur(durSec)
    val tag: String? = why.firstOrNull()?.replace(" in the library", "")
}

@Immutable
data class FreshFeed(val built: Long, val week: String, val pool: Int, val items: List<FreshItem>) {
    companion object { val EMPTY = FreshFeed(0, "", 0, emptyList()) }
}

/** One track of a Sets album (`/api/tracks`), in play order. */
@Immutable
data class SetsTrack(val rel: String, val title: String, val artist: String, val durSec: Int, val art: String?) {
    /** MA's filesystem track URI for this file, for `start_item`. */
    fun uri(albumUri: String): String = albumUri.substringBefore("://album/") + "://track/" + rel
}

@Immutable
data class SetsSearch(val sets: List<SetItem>, val shows: List<SetItem>, val albums: List<AlbumItem>) {
    val total: Int get() = sets.size + shows.size + albums.size
}

/** Pure parsing of the Sets API's JSON (tested against ../b10-media-browser/fixtures). */
object SetsParse {
    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull ?: ""
    private fun JsonObject.strOrNull(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.num(k: String): Long = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: 0L
    private fun JsonObject.arr(k: String): List<JsonObject> = (this[k] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    fun set(o: JsonObject, kind: String? = null) = SetItem(
        id = o.str("id"), kind = kind ?: o.str("kind").ifEmpty { "set" }, path = o.str("path"), rawTitle = o.str("title"),
        djRaw = o.str("dj"), brand = o.str("brand"), lane = o.str("lane"), date = o.str("date"), durSec = o.num("dur").toInt(),
        video = o.strOrNull("video"), uri = o.str("uri"), mtime = o.num("mtime"),
    )

    fun album(o: JsonObject) = AlbumItem(
        id = o.str("id"), folder = o.str("folder"), album = o.str("album"), artist = o.str("artist"), date = o.str("date"),
        genre = o.str("genre"), tracks = o.num("tracks").toInt(), uri = o.str("uri"),
    )

    fun library(text: String): SetsLibrary {
        val o = json.parseToJsonElement(text) as JsonObject
        return SetsLibrary(
            sets = o.arr("sets").map { set(it, "set") }.filter { it.id.isNotEmpty() },
            shows = o.arr("shows").map { set(it, "show") }.filter { it.id.isNotEmpty() },
            albums = o.arr("albums").map(::album).filter { it.id.isNotEmpty() },
            built = o.num("built"),
            lanes = (o["lanes"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
        )
    }

    fun fresh(text: String): FreshFeed {
        val o = json.parseToJsonElement(text) as JsonObject
        return FreshFeed(
            built = o.num("built"), week = o.str("week"), pool = o.num("pool").toInt(),
            items = o.arr("items").map { i ->
                FreshItem(
                    id = i.str("id"), title = i.str("title"), durSec = i.num("dur").toInt(), channel = i.str("channel"),
                    url = i.str("url"), why = (i["why"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                    source = i.str("source"),
                )
            }.filter { it.id.isNotEmpty() },
        )
    }

    fun tracks(text: String): List<SetsTrack> {
        val o = json.parseToJsonElement(text) as JsonObject
        return o.arr("tracks").map { t ->
            SetsTrack(t.str("rel"), t.str("title").ifEmpty { t.str("rel").substringAfterLast('/') }, t.str("artist"), t.num("dur").toInt(), t.strOrNull("art"))
        }
    }

    fun search(text: String): SetsSearch {
        val o = json.parseToJsonElement(text) as JsonObject
        return SetsSearch(o.arr("sets").map { set(it, "set") }, o.arr("shows").map { set(it, "show") }, o.arr("albums").map(::album))
    }

    fun parseOrNull(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()
}

/** Display formatting shared by the browser's tiles and pages. */
object Fmt {
    /** "1 h 30" from an hour, else "45 min". */
    fun dur(sec: Int): String {
        if (sec <= 0) return ""
        val m = sec / 60
        return if (m >= 60) "${m / 60} h ${"%02d".format(Locale.US, m % 60)}" else "${m.coerceAtLeast(1)} min"
    }

    /** "2026" from "2026", "20261105" or "2026-11-05"; null for "0000" or nothing. */
    fun year(date: String): String? = date.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) && it != "0000" }

    /** Shouted names ("PURPLE DISCO MACHINE") in title case; anything with digits or short stays as it is. */
    fun niceName(s: String): String {
        val t = s.trim()
        if (t.length <= 4 || t != t.uppercase(Locale.ROOT) || t.none(Char::isLetter)) return t
        return t.split(' ').joinToString(" ") { w ->
            if (w.any(Char::isDigit) || w.length <= 2) w else w.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    private val TRAILING_DATE = Regex("""\s*\((\d{4})-(\d{2})-(\d{2})\)\s*$""")

    /** "DJ @ Event, City (2026-00-00)" -> "Event, City". */
    fun cleanEvent(title: String, dj: String): String {
        var t = title.replace(TRAILING_DATE, "").trim()
        val at = t.indexOf(" @ ")
        if (at >= 0) t = t.substring(at + 3).trim()
        else if (dj.isNotBlank() && t.startsWith(dj, ignoreCase = true)) t = t.substring(dj.length).trimStart(' ', '-', '@').trim()
        return niceName(t.ifEmpty { title })
    }

    /** A show's episode from its file name ("2020-08-22 - All Day I Dream.mp3"), else its date. */
    fun episode(path: String, title: String): String {
        val stem = path.substringAfterLast('/').substringBeforeLast('.')
        val m = Regex("""^(\d{4}-\d{2}-\d{2})\s*-\s*(.+)$""").find(stem)
        val name = m?.groupValues?.get(2)?.trim()
        if (!name.isNullOrBlank() && !name.equals(title, ignoreCase = true)) return name
        val d = m?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return d?.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)) ?: stem
    }

    fun laneShort(lane: String): String? = when {
        lane.isBlank() -> null
        lane.startsWith("Disco") -> "Disco & House"
        lane.startsWith("Melodic") -> "Melodic"
        lane.startsWith("Circuit") -> "Circuit"
        lane.startsWith("Festival") -> "Festival"
        else -> lane
    }

    /** "Fri 11 Dec" from a Sets `built` epoch second. */
    fun day(epochSec: Long): String = java.time.Instant.ofEpochSecond(epochSec).atZone(java.time.ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))

    /** First letter for A-Z jumps: digits and symbols share "#". */
    fun letter(s: String): Char = s.trim().firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'
}
