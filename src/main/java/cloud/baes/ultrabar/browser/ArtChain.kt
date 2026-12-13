package cloud.baes.ultrabar.browser

import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Immutable
import cloud.baes.ultrabar.ha.HaApi
import cloud.baes.ultrabar.ui.MixArt
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Every item gets art (Bae, 2026-12-12). What a tile draws, in the order it is tried:
 *  1. OWN: the item's own thumbnail (MA image, Sonos/Plex thumbnail, Sets cover);
 *  2. PARENT: a track's album art; an album's artist image; a playlist's 2x2 mosaic of its first four albums;
 *  3. EMBEDDED: cover art embedded in the files on the NAS (Sets album covers, MA's imageproxy of the tracks,
 *     the bundled mix covers of the play_* files);
 *  4. ARTIST: for a set, radio or stream with nothing, the DJ / artist photo (Sets or MA);
 *  5. GENERATED: last resort, a Sea glass Night tile seeded from the title. Logged ([ArtLog]) so the art
 *     can be fixed at the source (B11 sweep).
 */
enum class ArtStep { OWN, PARENT, EMBEDDED, ARTIST, GENERATED }

@Immutable
sealed interface Art {
    data class Url(val url: String) : Art
    /** Up to four covers, drawn 2 x 2. */
    data class Mosaic(val urls: List<String>) : Art
    /** A bundled drawable (the play_* mix covers). */
    data class Res(val name: String) : Art
    data class Generated(val seed: String) : Art
}

@Immutable
data class ArtResult(val art: Art, val step: ArtStep)

/** What a tile is, for its art. [key] is stable per item (the resolution cache and the fallback log). */
@Immutable
sealed interface ArtReq {
    val key: String
    val title: String
    /** Log a step-5 fallback for this (folders and categories are not media, they just draw the tile). */
    val logs: Boolean get() = true
    val source: String
    val kind: String

    data class SetsItem(val id: String, override val title: String, val dj: String, override val kind: String = "set") : ArtReq {
        override val key get() = "sets:$id"
        override val source get() = "sets"
    }
    data class SetsAlbum(val id: String, override val title: String) : ArtReq {
        override val key get() = "sets:$id"
        override val source get() = "sets"
        override val kind get() = "album"
    }
    data class Fresh(val id: String, override val title: String, val thumb: String) : ArtReq {
        override val key get() = "fresh:$id"
        override val source get() = "fresh"
        override val kind get() = "video"
    }
    /** An MA (or Radio Browser) row; [parentArt] is the album or playlist art a track sits in. */
    data class Ma(val item: BrowseItem, val parentArt: String? = null, val entity: String = "media_player.club_2") : ArtReq {
        override val key get() = "ma:${item.contentId}"
        override val title get() = item.title
        override val source get() = "ma"
        override val kind get() = item.mediaClass
        override val logs get() = item.canPlay
    }
    data class Sonos(val item: BrowseItem) : ArtReq {
        override val key get() = "sonos:${item.contentId}"
        override val title get() = item.title
        override val source get() = "sonos"
        override val kind get() = "favourite"
        override val logs get() = item.canPlay
    }
    /** Known only by a title (now playing with no picture, a Sets track): mix cover, Sets album, DJ photo. */
    data class Titled(override val title: String, val own: String? = null, val parent: String? = null, override val source: String = "now", override val kind: String = "track") : ArtReq {
        override val key get() = "title:${own ?: ""}|${parent ?: ""}|$title"
    }
    /** Library source tiles: a collage of the source's first covers, chosen by the browser. */
    data class Collage(override val key: String, override val title: String, val urls: List<String>) : ArtReq {
        override val source get() = "browser"
        override val kind get() = "source"
        override val logs get() = false
    }
}

/** Fallback log: `files/art-fallback.log` on the bar (one line per item, newest last) + logcat UltraBarArt. */
class ArtLog(private val file: File?) {
    private val seen = HashSet<String>()
    val entries = ArrayList<String>()

    init {
        file?.takeIf { it.exists() }?.readLines()?.forEach { l -> l.split('\t').getOrNull(4)?.let(seen::add) }
    }

    @Synchronized
    fun record(req: ArtReq) {
        if (!req.logs || !seen.add(req.key)) return
        val line = listOf(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).take(19), req.source, req.kind, req.title.replace('\t', ' '), req.key).joinToString("\t")
        entries += line
        runCatching { Log.i("UltraBarArt", "generated art: $line") }
        file?.let { f ->
            runCatching {
                f.appendText(line + "\n")
                if (f.length() > 400_000) f.writeText(f.readLines().takeLast(2_000).joinToString("\n", postfix = "\n"))
            }
        }
    }
}

/**
 * Works out each tile's art through the chain above. Network steps (browsing an artist, MA search)
 * run once per item and are cached. [library] is the Sets library the browser holds (for Sets album
 * covers and DJ photos).
 */
class ArtResolver(
    private val ha: HaApi,
    private val sets: SetsSource,
    private val library: () -> SetsLibrary?,
    private val log: ArtLog = ArtLog(null),
) {
    private val cache = LruCache<String, ArtResult>(2_000)

    fun cached(req: ArtReq, skip: Set<ArtStep> = emptySet()): ArtResult? = if (skip.isEmpty()) cache.get(req.key) else null

    /** The first step that has art, skipping steps whose image failed to load. Step 5 is logged. */
    suspend fun resolve(req: ArtReq, skip: Set<ArtStep> = emptySet()): ArtResult {
        if (skip.isEmpty()) cache.get(req.key)?.let { return it }
        val r = steps(req, skip) ?: ArtResult(Art.Generated(req.title), ArtStep.GENERATED)
        if (r.step == ArtStep.GENERATED) log.record(req)
        cache.put(req.key, r)
        return r
    }

    private suspend fun steps(req: ArtReq, skip: Set<ArtStep>): ArtResult? {
        suspend fun step(s: ArtStep, f: suspend () -> Art?): ArtResult? = if (s in skip) null else f()?.let { ArtResult(it, s) }
        fun url(u: String?) = u?.takeIf { it.isNotBlank() }?.let { Art.Url(it) }
        return when (req) {
            is ArtReq.SetsItem -> step(ArtStep.OWN) { Art.Url(sets.url("/art/${req.id}")) }
                ?: step(ArtStep.ARTIST) { djPhoto(req.dj, exceptId = req.id) }
            is ArtReq.SetsAlbum -> step(ArtStep.OWN) { Art.Url(sets.url("/art/${req.id}")) }
            is ArtReq.Fresh -> step(ArtStep.OWN) { url(req.thumb) }
            is ArtReq.Collage -> step(ArtStep.OWN) { mosaicOf(req.urls.map { u -> if (u.startsWith("/art/")) sets.url(u) else u }) }
            is ArtReq.Sonos -> step(ArtStep.OWN) { url(req.item.thumbnail) } ?: byTitle(req.title, skip)
            is ArtReq.Titled -> step(ArtStep.OWN) { url(req.own) } ?: step(ArtStep.PARENT) { url(req.parent) } ?: byTitle(req.title, skip)
            is ArtReq.Ma -> ma(req, skip)
        }
    }

    private suspend fun ma(req: ArtReq.Ma, skip: Set<ArtStep>): ArtResult? {
        val it = req.item
        suspend fun step(s: ArtStep, f: suspend () -> Art?): ArtResult? = if (s in skip) null else f()?.let { a -> ArtResult(a, s) }
        step(ArtStep.OWN) { it.thumbnail?.let { u -> Art.Url(u) } }?.let { return it }
        return when {
            it.isTrack -> step(ArtStep.PARENT) { req.parentArt?.let { u -> Art.Url(u) } } ?: byTitle(it.title, skip)
            it.isAlbum -> step(ArtStep.PARENT) { it.artistPart?.let { a -> artistImage(a, req.entity) } }
                ?: step(ArtStep.EMBEDDED) { childArt(req, 1) ?: setsAlbumByName(it.title.split(" - ", limit = 2).last()) }
            it.isPlaylist -> step(ArtStep.PARENT) { childArt(req, 4) }
            it.isArtist -> step(ArtStep.PARENT) { childArt(req, 1) }
                ?: step(ArtStep.EMBEDDED) { trackArtBy(it.title, req.entity) }
                ?: step(ArtStep.ARTIST) { djPhoto(it.title) }
            else -> if (it.canPlay) byTitle(it.title, skip) else null
        }
    }

    /** Steps 3 and 4 for something known only by its title. */
    private suspend fun byTitle(title: String, skip: Set<ArtStep>): ArtResult? {
        if (ArtStep.EMBEDDED !in skip) {
            MixArt.forPlaying(null, null, title)?.let { return ArtResult(Art.Res(it), ArtStep.EMBEDDED) }
            setsAlbumByName(title)?.let { return ArtResult(it, ArtStep.EMBEDDED) }
        }
        if (ArtStep.ARTIST !in skip) {
            val who = title.split(" - ", " @ ", limit = 2).takeIf { it.size == 2 }?.first()?.trim()
            if (who != null) (djPhoto(who) ?: artistImage(who, "media_player.club_2"))?.let { return ArtResult(it, ArtStep.ARTIST) }
        }
        return null
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun setsAlbumByName(name: String): Art? {
        val n = norm(name)
        if (n.length < 4) return null
        val lib = library() ?: return null
        val a = lib.albums.firstOrNull { norm(it.album) == n }
            ?: lib.albums.firstOrNull { val k = norm(it.album); k.length > 6 && (n.startsWith(k) || k.startsWith(n)) }
        return a?.let { Art.Url(sets.url("/art/${it.id}")) }
    }

    /** A DJ's photo: the cover of another of their sets in Bæo Sets. */
    private fun djPhoto(dj: String, exceptId: String? = null): Art? {
        val lib = library() ?: return null
        val n = norm(dj)
        val s = (lib.sets + lib.shows).firstOrNull { it.id != exceptId && norm(it.djRaw) == n } ?: return null
        return Art.Url(sets.url("/art/${s.id}"))
    }

    /** An artist's own image from MA (exact name), found through MA's search. */
    private suspend fun artistImage(name: String, entity: String): Art? =
        HaBrowse.search(ha, entity, name, listOf("artist"))
            ?.firstOrNull { it.isArtist && it.thumbnail != null && norm(it.title) == norm(name) }
            ?.thumbnail?.let { Art.Url(it) }

    /** Cover art of a track by this artist (MA serves the art embedded in the files). */
    private suspend fun trackArtBy(name: String, entity: String): Art? =
        HaBrowse.search(ha, entity, name, listOf("track"))
            ?.firstOrNull { it.thumbnail != null && it.title.startsWith("$name - ", ignoreCase = true) }
            ?.thumbnail?.let { Art.Url(it) }

    /** The first [n] distinct child covers (album tracks, a playlist's albums, an artist's albums). */
    private suspend fun childArt(req: ArtReq.Ma, n: Int): Art? {
        if (!req.item.canExpand) return null
        val kids = HaBrowse.browse(ha, req.entity, req.item.contentId, req.item.contentType)?.children ?: return null
        val urls = kids.mapNotNull { it.thumbnail }.distinct().take(n)
        return when {
            urls.isEmpty() -> null
            n == 1 || urls.size == 1 -> Art.Url(urls.first())
            else -> mosaicOf(urls)
        }
    }

    private fun mosaicOf(urls: List<String>): Art? = when {
        urls.isEmpty() -> null
        urls.size == 1 -> Art.Url(urls.first())
        else -> Art.Mosaic(urls.take(4))
    }
}

/** The generated tile's look, seeded from the title: Night chart series colours, an initial, a music glyph. */
object GeneratedArt {
    /** Night chart series (CLAUDE.md), darkened so ink text and the glyph read on them. */
    private val SERIES = longArrayOf(0xFF8CBDB5, 0xFF8FB3C2, 0xFFE6BCB6, 0xFFA3BBAE, 0xFFD3D69A, 0xFFC3CFD8)

    fun seed(title: String): Int = title.lowercase().fold(17) { h, c -> h * 31 + c.code }

    /** Two gradient stops (ARGB) for [title]: a series colour at 55% into the Night raised surface. */
    fun colors(title: String): Pair<Long, Long> {
        val s = seed(title)
        val a = SERIES[Math.floorMod(s, SERIES.size)]
        val b = SERIES[Math.floorMod(s / 7 + 3, SERIES.size)]
        return mix(a, 0xFF333B40, 0.55) to mix(b, 0xFF1E2326, 0.35)
    }

    private fun mix(c: Long, base: Long, share: Double): Long {
        fun ch(x: Long, sh: Int) = ((x shr sh) and 0xFF).toDouble()
        fun m(sh: Int) = (ch(c, sh) * share + ch(base, sh) * (1 - share)).toLong().coerceIn(0, 255) shl sh
        return 0xFF000000 or m(16) or m(8) or m(0)
    }

    /** The big letter: first letter or digit, skipping "The " and "DJ ". */
    fun initial(title: String): String {
        val t = title.trim().removePrefix("The ").removePrefix("the ").removePrefix("DJ ")
        return (t.firstOrNull { it.isLetterOrDigit() } ?: '♪').uppercaseChar().toString()
    }
}
