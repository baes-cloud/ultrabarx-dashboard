package cloud.baes.ultrabar.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Tile thumbnails: decoded at the tile size, never bigger, RGB_565 (covers have no alpha), kept in a
 * memory LRU (about 160 tiles, ~5.6 MB at 132 px) and a disk cache already downscaled
 * (`cacheDir/thumbs/<sha1(url)>_<w>x<h>.jpg`, 30 MB cap, oldest trimmed at start), so scrolling back
 * never fetches or decodes a 500 px JPEG twice. At most 3 loads at a time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Thumbs(
    private val dir: File?,
    private val fetch: suspend (String) -> ByteArray?,
    private val res: android.content.res.Resources? = null,
    io: CoroutineDispatcher = Dispatchers.IO,
    private val maxDiskBytes: Long = 30L * 1024 * 1024,
) {
    private val gate = io.limitedParallelism(3)
    private val mem = LruCache<String, ImageBitmap>(160)

    init {
        dir?.let { d -> runCatching { d.mkdirs(); trim(d) } }
    }

    companion object {
        /** Largest power of two that keeps the decoded image at or above the target size. */
        fun sampleSize(srcW: Int, srcH: Int, w: Int, h: Int): Int {
            var s = 1
            while (srcW / (s * 2) >= w && srcH / (s * 2) >= h) s *= 2
            return s
        }

        /** Cache key: HA's rotating `token=` and Plex's `X-Plex-Token=` dropped, size params kept. */
        fun key(url: String, w: Int, h: Int): String =
            url.replace(Regex("([?&])(token|X-Plex-Token)=[^&]*&?"), "$1").trimEnd('?', '&') + "@${w}x$h"

        fun sha1(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        /** Plain fetch for anything not on HA (Sets, MA's imageproxy, YouTube, CDNs): never a token. */
        suspend fun plainFetch(url: String): ByteArray? = withContext(Dispatchers.IO) {
            runCatching {
                val client = SetsApi.http.newBuilder().callTimeout(if (ArtUrls.isMaProxy(url)) 15 else 8, TimeUnit.SECONDS).build()
                client.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            }.getOrNull()
        }
    }

    fun peek(url: String, w: Int, h: Int): ImageBitmap? = mem.get(key(url, w, h))

    /** The image at [url] cropped-to-fill [w] x [h] px, or null if it can't be had. */
    suspend fun load(url: String, w: Int, h: Int): ImageBitmap? {
        val k = key(url, w, h)
        mem.get(k)?.let { return it }
        return withContext(gate) {
            mem.get(k)?.let { return@withContext it }
            val file = dir?.let { File(it, sha1(k) + ".jpg") }
            val fromDisk = file?.takeIf { it.exists() }?.let { f ->
                f.setLastModified(System.currentTimeMillis())
                BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
            }
            val bmp = fromDisk ?: run {
                val bytes = fetch(ArtUrls.sized(url, maxOf(w, h))) ?: return@withContext null
                decodeTo(bytes, w, h)?.also { b -> file?.let { f -> runCatching { f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } } } }
            } ?: return@withContext null
            bmp.asImageBitmap().also { mem.put(k, it) }
        }
    }

    /** A bundled drawable by MixArt name, at tile size. */
    suspend fun loadRes(id: Int, w: Int, h: Int): ImageBitmap? {
        val r = res ?: return null
        val k = "res:$id@${w}x$h"
        mem.get(k)?.let { return it }
        return withContext(gate) {
            val bytes = r.openRawResource(id).use { it.readBytes() }
            decodeTo(bytes, w, h)?.asImageBitmap()?.also { mem.put(k, it) }
        }
    }

    /** Up to four covers in a 2 x 2 grid (playlist mosaics, Library source collages). */
    suspend fun loadMosaic(urls: List<String>, w: Int, h: Int): ImageBitmap? {
        val k = "mosaic:" + urls.joinToString("|") + "@${w}x$h"
        mem.get(k)?.let { return it }
        val cw = (w + 1) / 2; val ch = (h + 1) / 2
        val parts = urls.take(4).map { load(it, cw, ch) }
        if (parts.all { it == null }) return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        val c = Canvas(out)
        c.drawColor(0xFF333B40.toInt())
        val tiles = if (parts.size >= 4) parts else List(4) { parts[it % parts.size] }
        tiles.forEachIndexed { i, ib ->
            val b = ib ?: return@forEachIndexed
            val x = (i % 2) * cw; val y = (i / 2) * ch
            val bm = b.asAndroid() ?: return@forEachIndexed
            c.drawBitmap(bm, null, Rect(x, y, x + cw, y + ch), null)
        }
        return out.asImageBitmap().also { mem.put(k, it) }
    }

    private fun ImageBitmap.asAndroid(): Bitmap? = runCatching { this.asAndroidBitmap() }.getOrNull()

    private fun decodeTo(bytes: ByteArray, w: Int, h: Int): Bitmap? {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
        if (b.outWidth <= 0 || b.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(b.outWidth, b.outHeight, w, h)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        // Centre crop to the tile's aspect, then one scale to the exact size.
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val cw = (w / scale).toInt().coerceIn(1, src.width); val ch = (h / scale).toInt().coerceIn(1, src.height)
        val cropped = Bitmap.createBitmap(src, (src.width - cw) / 2, (src.height - ch) / 2, cw, ch)
        val out = Bitmap.createScaledBitmap(cropped, w, h, true)
        if (cropped !== src && cropped !== out) cropped.recycle()
        if (src !== out) src.recycle()
        return if (out.config == Bitmap.Config.RGB_565) out else out.copy(Bitmap.Config.RGB_565, false)
    }

    private fun trim(d: File) {
        val files = d.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (f in files) { total += f.length(); if (total > maxDiskBytes) f.delete() }
    }
}
