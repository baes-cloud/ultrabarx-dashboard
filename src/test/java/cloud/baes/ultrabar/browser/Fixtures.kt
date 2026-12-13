package cloud.baes.ultrabar.browser

import cloud.baes.ultrabar.ha.DemoHa
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Trimmed real responses from ../b10-media-browser/fixtures (+ a few more read-only captures), in src/test/resources/b10. */
object Fixtures {
    fun text(name: String): String = Fixtures::class.java.getResource("/b10/$name")!!.readText()
    fun result(name: String): JsonElement? = (Json.parseToJsonElement(text(name)) as JsonObject)["result"]

    val library: SetsLibrary by lazy { SetsParse.library(text("sets-api-library.sample.json")) }
    val fresh: FreshFeed by lazy { SetsParse.fresh(text("sets-api-fresh.json")) }
}

/** The demo house plus HA's browse/search answers from the fixtures; anything else answers empty. */
class FixtureHa : DemoHa() {
    val commands = ArrayList<JsonObject>()
    override suspend fun fetchBytes(path: String): ByteArray? =
        if (path == "/demo/poster/horizon") Fixtures::class.java.getResource("/b10/art/poster_demo.jpg")?.readBytes() else null
    override suspend fun command(msg: JsonObject, timeoutMs: Long): JsonElement? {
        commands += msg
        fun s(k: String) = (msg[k] as? JsonPrimitive)?.contentOrNull
        return when (s("type")) {
            "media_player/browse_media" -> when (s("media_content_id")) {
                null, "" -> if (s("entity_id") == "media_player.club_2") Fixtures.result("ha-browse-club_2-root.json") else null
                "playlists" -> Fixtures.result("ha-browse-club_2-playlists.json")
                "albums" -> Fixtures.result("ha-browse-club_2-albums.first15.json")
                "artists" -> Fixtures.result("ha-browse-club_2-artists.sample.json")
                "radio" -> Fixtures.result("ha-browse-club_2-radio-empty.json")
                "library://playlist/223" -> Fixtures.result("ha-browse-club_2-playlist-223.json")
                "library://playlist/226" -> Fixtures.result("ha-browse-club_2-playlist-226.json")
                "library://album/824" -> Fixtures.result("ha-browse-club_2-album-824.json")
                else -> Json.parseToJsonElement("""{"title":"x","media_class":"directory","media_content_type":"music","media_content_id":"x","can_play":false,"can_expand":true,"children":[]}""")
            }
            "media_player/search_media" ->
                if (s("search_query").equals("Idith Piaf", true)) Fixtures.result("ha-search-club_2-idith-piaf-artist.json")
                else Json.parseToJsonElement("""{"result":[]}""")
            else -> null
        }
    }
}

/** Bæo Sets from the fixtures. Writes are recorded, never sent. */
class FakeSets(var lib: SetsLibrary? = Fixtures.library, var feed: FreshFeed? = Fixtures.fresh) : SetsSource {
    val writes = ArrayList<String>()
    var searches = ArrayList<String>()
    override suspend fun library() = lib
    override suspend fun fresh() = feed
    override suspend fun search(q: String, streaming: Boolean): SetsSearch? {
        searches += q
        val l = lib ?: return null
        val n = q.lowercase()
        return SetsSearch(l.sets.filter { n in it.rawTitle.lowercase() || n in it.djRaw.lowercase() }, l.shows.filter { n in it.rawTitle.lowercase() }, l.albums.filter { n in it.album.lowercase() || n in it.artist.lowercase() })
    }
    override suspend fun tracks(albumUri: String) = listOf(
        SetsTrack("Albums/x/1-01 - A - Blessings.flac", "Blessings", "Calvin Harris", 200, "/art/x"),
        SetsTrack("Albums/x/1-02 - B - Dior.flac", "Dior", "MK feat. Chrystal", 210, "/art/x"),
        SetsTrack("Albums/x/1-03 - C - No Broke Boys.flac", "No Broke Boys", "Disco Lines & Tinashe", 190, "/art/x"),
    )
    override suspend fun keep(id: String): Boolean { writes += "keep $id"; return true }
    override suspend fun skip(id: String): Boolean { writes += "skip $id"; return true }
    override fun url(path: String) = if (path.startsWith("http")) path else "http://sets.test$path"
}
