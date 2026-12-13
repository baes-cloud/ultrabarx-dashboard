package cloud.baes.ultrabar.browser

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * What the browser needs from Bæo Sets. [SetsApi] is the real one (plain HTTP on the LAN: Sets only
 * asks for Cloudflare Access when the request came through the tunnel, so no token on the bar);
 * tests and screenshots use a fake fed from the fixtures.
 */
interface SetsSource {
    /** Full library, or null if Sets didn't answer. */
    suspend fun library(): SetsLibrary?
    suspend fun fresh(): FreshFeed?
    suspend fun search(q: String, streaming: Boolean = false): SetsSearch?
    suspend fun tracks(albumUri: String): List<SetsTrack>?
    /** Writes: Keep grabs the upload into the Inbox and trains the scorer; Skip only trains it. Explicit taps only. */
    suspend fun keep(id: String): Boolean
    suspend fun skip(id: String): Boolean
    /** Absolute URL for a Sets-relative path (`/art/<id>`). */
    fun url(path: String): String
}

class SetsApi(
    private val base: String = DEFAULT_BASE,
    private val cacheFile: File? = null,
    private val writesAllowed: () -> Boolean = { true },
) : SetsSource {
    companion object {
        const val DEFAULT_BASE = "http://sets.local:8097"
        private const val TAG = "UltraBarSets"
        /** One client for the browser: 3 s connect, 8 s read, no HTTP cache (Thumbs keeps its own). */
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
        }
    }

    override fun url(path: String): String = if (path.startsWith("http")) path else base.trimEnd('/') + path

    private suspend fun get(path: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(url(path)).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.onFailure { Log.w(TAG, "GET $path: ${it.javaClass.simpleName} ${it.message}") }.getOrNull()
    }

    private suspend fun post(path: String, body: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(url(path)).post(body.toRequestBody("application/json".toMediaType())).build())
                .execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /** The last library that parsed, from disk: a cold open shows it at once. */
    fun cachedLibrary(): SetsLibrary? = cacheFile?.takeIf { it.exists() }?.let { f ->
        runCatching { SetsParse.library(f.readText()) }.getOrNull()
    }

    override suspend fun library(): SetsLibrary? {
        val text = get("/api/library") ?: return null
        val lib = withContext(Dispatchers.Default) { runCatching { SetsParse.library(text) }.getOrNull() } ?: return null
        cacheFile?.let { f -> withContext(Dispatchers.IO) { runCatching { f.writeText(text) } } }
        return lib
    }

    override suspend fun fresh(): FreshFeed? = get("/api/fresh")?.let { t -> runCatching { SetsParse.fresh(t) }.getOrNull() }

    override suspend fun search(q: String, streaming: Boolean): SetsSearch? {
        val enc = URLEncoder.encode(q, "UTF-8")
        return get("/api/search?q=$enc" + if (streaming) "&streaming=1" else "")?.let { t -> runCatching { SetsParse.search(t) }.getOrNull() }
    }

    override suspend fun tracks(albumUri: String): List<SetsTrack>? =
        get("/api/tracks?uri=" + URLEncoder.encode(albumUri, "UTF-8"))?.let { t -> runCatching { SetsParse.tracks(t) }.getOrNull() }

    private fun idJson(id: String) = kotlinx.serialization.json.buildJsonObject { put("id", kotlinx.serialization.json.JsonPrimitive(id)) }.toString()

    override suspend fun keep(id: String): Boolean = writesAllowed() && post("/api/fresh/keep", idJson(id))
    override suspend fun skip(id: String): Boolean = writesAllowed() && post("/api/fresh/skip", idJson(id))
}
