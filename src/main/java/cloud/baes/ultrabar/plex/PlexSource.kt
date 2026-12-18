package cloud.baes.ultrabar.plex

import androidx.compose.runtime.Immutable
import cloud.baes.ultrabar.browser.SetsApi
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.core.UrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Immutable
data class PlexPage(val items: List<PlexEntry>, val total: Int = items.size, val error: String? = null)

/** What [PlexBrowser] reads from Plex: [PlexApi] on the real LAN, [DemoPlexSource] in demo/tests. */
interface PlexSource {
    val configured: Boolean
    val hostLabel: String
    suspend fun machineId(): String?
    suspend fun sections(): List<PlexSection>?
    suspend fun shelf(path: String, shelfStyle: Boolean, limit: Int = 20): PlexPage
    suspend fun library(section: String, sort: PlexSort, start: Int, size: Int): PlexPage
    suspend fun children(ratingKey: String): List<PlexEntry>?
    suspend fun search(query: String, limit: Int = 12): Pair<List<Pair<String, List<PlexEntry>>>, String?>
    fun thumbUrl(thumb: String, widthPx: Int, heightPx: Int): String?
}

/** Direct LAN/HTTPS Plex Media Server client. Plain HTTP is restricted to LAN hosts by [UrlPolicy]. */
class PlexApi(private val settings: () -> Settings) : PlexSource {
    companion object {
        val http by lazy { SetsApi.http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build() }
        val json = Json { ignoreUnknownKeys = true }
    }

    private fun host(): String = settings().plexUrl.trim().trimEnd('/')
    private fun token(): String = settings().plexToken.trim()

    override val configured: Boolean get() = host().isNotBlank() && UrlPolicy.problem(host()) == null
    override val hostLabel: String get() = host()

    private class Got(val json: JsonObject?, val error: String?)

    private suspend fun get(path: String): Got = withContext(Dispatchers.IO) {
        val h = host()
        if (h.isBlank()) return@withContext Got(null, "not configured")
        UrlPolicy.problem(h)?.let { return@withContext Got(null, "unsafe URL") }
        val u = PlexUrl.url(h, token(), path)
        try {
            http.newCall(Request.Builder().url(u).header("Accept", "application/json").build()).execute().use { r ->
                if (!r.isSuccessful) return@use Got(null, "HTTP ${r.code}")
                val body = r.body?.string() ?: return@use Got(null, "empty reply")
                val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                if (obj == null) Got(null, "not JSON") else Got(obj, null)
            }
        } catch (_: IOException) {
            Got(null, "unreachable")
        }
    }

    override suspend fun machineId(): String? = PlexParse.machineId(get("/identity").json)

    override suspend fun sections(): List<PlexSection>? {
        val got = get("/library/sections")
        return got.json?.let(PlexParse::sections)?.takeIf { it.isNotEmpty() }
    }

    override suspend fun shelf(path: String, shelfStyle: Boolean, limit: Int): PlexPage {
        val sep = if ('?' in path) "&" else "?"
        val got = get("$path${sep}X-Plex-Container-Start=0&X-Plex-Container-Size=$limit")
        val items = PlexParse.entries(got.json, shelfStyle = shelfStyle)
        return PlexPage(items, PlexParse.totalSize(got.json) ?: items.size, got.error)
    }

    override suspend fun library(section: String, sort: PlexSort, start: Int, size: Int): PlexPage {
        val got = get("/library/sections/$section/all?${sort.query}&X-Plex-Container-Start=$start&X-Plex-Container-Size=$size")
        val items = PlexParse.entries(got.json, shelfStyle = false)
        val total = PlexParse.totalSize(got.json) ?: items.size
        return PlexPage(items, total, got.error)
    }

    override suspend fun children(ratingKey: String): List<PlexEntry>? =
        get("/library/metadata/$ratingKey/children").json?.let { PlexParse.entries(it, shelfStyle = false) }

    override suspend fun search(query: String, limit: Int): Pair<List<Pair<String, List<PlexEntry>>>, String?> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val got = get("/hubs/search?query=$q&limit=$limit")
        return PlexParse.searchHubs(got.json) to got.error
    }

    override fun thumbUrl(thumb: String, widthPx: Int, heightPx: Int): String? {
        val h = host()
        if (h.isBlank() || UrlPolicy.problem(h) != null) return null
        return PlexUrl.thumbUrl(h, token(), thumb, widthPx, heightPx)
    }
}

/** Offline demo Plex library so Demo mode and screenshot tests show realistic Plex browsing with zero network calls. */
object DemoPlexSource : PlexSource {
    override val configured: Boolean = true
    override val hostLabel: String = "demo-plex"

    private val demoMovies = listOf(
        PlexEntry("m1", "movie", "Arrival", "2016", "/demo/plex/arrival", watched = true),
        PlexEntry("m2", "movie", "Blade Runner 2049", "2017", "/demo/plex/br2049", watched = true),
        PlexEntry("m3", "movie", "Dune", "1984", "/demo/plex/dune1984", watched = false),
        PlexEntry("m4", "movie", "Dune: Part One", "2021", "/demo/plex/dune1", watched = true),
        PlexEntry("m5", "movie", "Dune: Part Two", "2024", "/demo/plex/dune2", watched = false, resume = true, progress = 0.6f),
        PlexEntry("m6", "movie", "Interstellar", "2014", "/demo/plex/interstellar", watched = true),
        PlexEntry("m7", "movie", "Mad Max: Fury Road", "2015", "/demo/plex/madmax", watched = false),
        PlexEntry("m8", "movie", "Spirited Away", "2001", "/demo/plex/spirited", watched = true),
        PlexEntry("m9", "movie", "The Grand Budapest Hotel", "2014", "/demo/plex/budapest", watched = false),
        PlexEntry("m10", "movie", "Top Gun: Maverick", "2022", "/demo/plex/maverick", watched = true),
    )

    private val demoShows = listOf(
        PlexEntry("s1", "show", "3 Body Problem", "2024 · 8 eps", "/demo/plex/3body", watched = false),
        PlexEntry("s2", "show", "Andor", "2022 · 12 eps", "/demo/plex/andor", watched = true),
        PlexEntry("s3", "show", "Severance", "2022 · 19 eps", "/demo/plex/severance", watched = false),
        PlexEntry("s4", "show", "Silo", "2023 · 20 eps", "/demo/plex/silo", watched = false),
        PlexEntry("s5", "show", "The Bear", "2022 · 28 eps", "/demo/plex/bear", watched = true),
        PlexEntry("s6", "show", "Tiny World", "2020 · 12 eps", "/demo/plex/tinyworld", watched = false),
    )

    private val demoMtv = listOf(
        PlexEntry("v1", "movie", "Daft Punk · Alive 2007", "2007 · MTV", "/demo/plex/daft", watched = true),
        PlexEntry("v2", "movie", "Purple Disco Machine Live", "2024 · MTV", "/demo/plex/pdm", watched = false),
        PlexEntry("v3", "movie", "Rüfüs Du Sol · Joshua Tree", "2020 · MTV", "/demo/plex/rufus", watched = true),
        PlexEntry("v4", "movie", "Kylie · Tension Tour", "2025 · MTV", "/demo/plex/kylie", watched = false),
    )

    private val seasonsByShow = mapOf(
        "s1" to listOf(
            PlexEntry("s1-sn1", "season", "Season 1", "8 eps", "/demo/plex/3body", watched = false),
        ),
        "s3" to listOf(
            PlexEntry("s3-sn1", "season", "Season 1", "9 eps", "/demo/plex/severance", watched = true),
            PlexEntry("s3-sn2", "season", "Season 2", "10 eps", "/demo/plex/severance", watched = false),
        ),
    )

    private val episodesBySeason = mapOf(
        "s1-sn1" to listOf(
            PlexEntry("e101", "episode", "Countdown", "3 Body Problem · S1E1", "/demo/plex/ep1", watched = true, wideThumb = true, badge = "S1E1"),
            PlexEntry("e102", "episode", "Red Coast", "3 Body Problem · S1E2", "/demo/plex/ep2", watched = true, wideThumb = true, badge = "S1E2"),
            PlexEntry("e103", "episode", "Destroyer of Worlds", "3 Body Problem · S1E3", "/demo/plex/ep3", watched = false, resume = true, wideThumb = true, badge = "S1E3"),
            PlexEntry("e104", "episode", "Our Lord", "3 Body Problem · S1E4", "/demo/plex/ep4", watched = false, wideThumb = true, badge = "S1E4"),
            PlexEntry("e105", "episode", "Judgment Day", "3 Body Problem · S1E5", "/demo/plex/ep5", watched = false, wideThumb = true, badge = "S1E5"),
        ),
        "s3-sn1" to listOf(
            PlexEntry("e301", "episode", "Good News About Hell", "Severance · S1E1", "/demo/plex/sev1", watched = true, wideThumb = true, badge = "S1E1"),
            PlexEntry("e302", "episode", "Half Loop", "Severance · S1E2", "/demo/plex/sev2", watched = true, wideThumb = true, badge = "S1E2"),
        ),
        "s3-sn2" to listOf(
            PlexEntry("e311", "episode", "Hello, Ms. Cobel", "Severance · S2E1", "/demo/plex/sev3", watched = false, resume = true, wideThumb = true, badge = "S2E1"),
            PlexEntry("e312", "episode", "Goodbye, Mrs. Selvig", "Severance · S2E2", "/demo/plex/sev4", watched = false, wideThumb = true, badge = "S2E2"),
        ),
    )

    private val onDeckItems = listOf(
        PlexEntry("m5", "movie", "Dune: Part Two", "2024", "/demo/plex/dune2", watched = false, resume = true, progress = 0.6f),
        PlexEntry("e103", "episode", "3 Body Problem", "S1E3", "/demo/plex/3body", watched = false, resume = true, badge = "S1E3", progress = 0.3f),
        PlexEntry("e311", "episode", "Severance", "S2E1", "/demo/plex/severance", watched = true, resume = true, badge = "S2E1"),
        PlexEntry("m7", "movie", "Mad Max: Fury Road", "2015", "/demo/plex/madmax", watched = false),
        PlexEntry("m9", "movie", "The Grand Budapest Hotel", "2014", "/demo/plex/budapest", watched = false),
        PlexEntry("m1", "movie", "Arrival", "2016", "/demo/plex/arrival", watched = true),
        PlexEntry("m10", "movie", "Top Gun: Maverick", "2022", "/demo/plex/maverick", watched = true),
        PlexEntry("v2", "movie", "Purple Disco Machine Live", "2024 · MTV", "/demo/plex/pdm", watched = false),
    )

    private val extraSearchEpisodes = listOf(
        PlexEntry("e606", "episode", "Dune", "Tiny World · S2E6", "/demo/plex/tinyworld", watched = false, wideThumb = true, badge = "S2E6"),
        PlexEntry("e701", "episode", "The Hidden Hand", "Dune: Prophecy · S1E1", "/demo/plex/dune1", watched = true, wideThumb = true, badge = "S1E1"),
    )

    override suspend fun machineId(): String = "demo-plex-machine"

    override suspend fun sections(): List<PlexSection> = PlexUrl.DEFAULT_SECTIONS

    override suspend fun shelf(path: String, shelfStyle: Boolean, limit: Int): PlexPage {
        val list = when {
            path.endsWith("/onDeck") -> onDeckItems
            path.contains("/sections/2/") -> demoShows
            else -> demoMovies.reversed()
        }.take(limit)
        return PlexPage(list, list.size)
    }

    override suspend fun library(section: String, sort: PlexSort, start: Int, size: Int): PlexPage {
        val base = when (section) {
            "2" -> demoShows
            "4" -> demoMtv
            else -> demoMovies
        }
        val filtered = when (sort) {
            PlexSort.TITLE -> base.sortedBy { it.title.removePrefix("The ") }
            PlexSort.ADDED -> base.reversed()
            PlexSort.UNWATCHED -> base.filter { !it.watched }
        }
        val page = filtered.drop(start).take(size)
        return PlexPage(page, filtered.size)
    }

    override suspend fun children(ratingKey: String): List<PlexEntry> =
        seasonsByShow[ratingKey]
            ?: episodesBySeason[ratingKey]
            ?: listOf(PlexEntry("$ratingKey-e1", "episode", "Episode 1", "S1E1", "/demo/plex/$ratingKey", wideThumb = true, badge = "S1E1"))

    override suspend fun search(query: String, limit: Int): Pair<List<Pair<String, List<PlexEntry>>>, String?> {
        val q = query.trim().lowercase()
        val groups = mutableListOf<Pair<String, List<PlexEntry>>>()
        val movies = demoMovies.filter { q in it.title.lowercase() }
        if (movies.isNotEmpty()) groups += "Movies" to movies.take(limit)
        val shows = demoShows.filter { q in it.title.lowercase() }
        if (shows.isNotEmpty()) groups += "TV shows" to shows.take(limit)
        val eps = (episodesBySeason.values.flatten() + extraSearchEpisodes).filter {
            q in it.title.lowercase() || q in it.subtitle.lowercase()
        }
        if (eps.isNotEmpty()) groups += "Episodes" to eps.take(limit)
        val mtv = demoMtv.filter { q in it.title.lowercase() }
        if (mtv.isNotEmpty()) groups += "MTV" to mtv.take(limit)
        return groups to null
    }

    override fun thumbUrl(thumb: String, widthPx: Int, heightPx: Int): String = thumb
}
