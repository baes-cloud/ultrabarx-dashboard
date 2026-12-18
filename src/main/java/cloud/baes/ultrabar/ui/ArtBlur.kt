package cloud.baes.ultrabar.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import cloud.baes.ultrabar.R
import cloud.baes.ultrabar.ha.HaApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.pow

/**
 * The now-playing card's background: the album art shrunk to [SIZE] px, box-blurred three
 * times (close to a Gaussian), a little more saturated, darkened, then blended into the Night
 * well (B8: 70% art, was 45% on the surface, which read as almost nothing on the bar). Android 10 has no RenderEffect, so it is plain pixel maths on a tiny bitmap; drawn
 * stretched over the card, bilinear filtering does the rest. Pure functions on ARGB ints, so
 * the contrast rule is a unit test (ArtBlurTest): ink on the brightest possible art stays
 * at least 4.5:1, mute at least 3:1.
 */
object ArtBlur {
    const val SIZE = 48
    const val RADIUS = 4
    const val PASSES = 3
    const val SATURATE = 1.6f
    const val DARKEN = 0.45f
    /** Share of the art in the final colour; the rest is the Night well. */
    const val ART_SHARE = 0.7f

    fun process(px: IntArray, w: Int, h: Int, surface: Int): IntArray {
        var out = px
        repeat(PASSES) { out = boxBlur(out, w, h, RADIUS) }
        return IntArray(out.size) { tint(out[it], surface) }
    }

    /** One horizontal + one vertical sliding-window pass, edges clamped. */
    fun boxBlur(px: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(px.size)
        val out = IntArray(px.size)
        val n = 2 * r + 1
        for (y in 0 until h) pass(px, tmp, w, r, n, { x -> y * w + x.coerceIn(0, w - 1) }, { x -> y * w + x })
        for (x in 0 until w) pass(tmp, out, h, r, n, { y -> y.coerceIn(0, h - 1) * w + x }, { y -> y * w + x })
        return out
    }

    private inline fun pass(src: IntArray, dst: IntArray, len: Int, r: Int, n: Int, at: (Int) -> Int, put: (Int) -> Int) {
        var sr = 0; var sg = 0; var sb = 0
        for (i in -r..r) { val c = src[at(i)]; sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255 }
        for (i in 0 until len) {
            dst[put(i)] = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
            val add = src[at(i + r + 1)]; val drop = src[at(i - r)]
            sr += ((add shr 16) and 255) - ((drop shr 16) and 255)
            sg += ((add shr 8) and 255) - ((drop shr 8) and 255)
            sb += (add and 255) - (drop and 255)
        }
    }

    /** Saturate, clamp warm orange/brown hues toward Sea-glass rose, darken, and blend into [surface]. */
    fun tint(c: Int, surface: Int): Int {
        var r = ((c shr 16) and 255).toFloat(); var g = ((c shr 8) and 255).toFloat(); var b = (c and 255).toFloat()
        val grey = 0.299f * r + 0.587f * g + 0.114f * b
        r = (grey + (r - grey) * SATURATE).coerceIn(0f, 255f)
        g = (grey + (g - grey) * SATURATE).coerceIn(0f, 255f)
        b = (grey + (b - grey) * SATURATE).coerceIn(0f, 255f)
        // Sea glass rule (no orange, no brown): warm amber/orange art (hue 12..58) shifts into deep rose
        // instead of caramel-brown behind the now-playing card (e.g. warm movie posters).
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
        if (mx > 1f && d / mx >= 0.18f) {
            var h = when (mx) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * ((b - r) / d + 2f)
                else -> 60f * ((r - g) / d + 4f)
            }
            if (h < 0f) h += 360f
            if (h in 12f..58f) {
                // Remap hue 12..58 smoothly to Sea-glass rose (342 deg) with slightly cooled saturation.
                val s = (d / mx * 0.72f).coerceIn(0f, 1f)
                val v = mx / 255f
                val cc = v * s
                val x = cc * (1f - kotlin.math.abs((342f / 60f) % 2f - 1f))
                val m = v - cc
                r = (cc + m) * 255f
                g = m * 255f
                b = (x + m) * 255f
            }
        }
        r *= DARKEN; g *= DARKEN; b *= DARKEN
        fun mix(s: Int, a: Float) = (s * (1 - ART_SHARE) + a * ART_SHARE).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (mix((surface shr 16) and 255, r) shl 16) or (mix((surface shr 8) and 255, g) shl 8) or mix(surface and 255, b)
    }

    /** WCAG relative luminance of an ARGB colour. */
    fun luminance(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch((c shr 16) and 255) + 0.7152 * ch((c shr 8) and 255) + 0.0722 * ch(c and 255)
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /**
     * The art's dominant colour for the background tint (B12): an average weighted by saturation
     * times brightness, so a colourful cover counts its colour and not its black or white. Null
     * for grey art.
     */
    fun dominant(px: IntArray): Int? {
        var r = 0.0; var g = 0.0; var b = 0.0; var wSum = 0.0
        for (c in px) {
            val cr = (c shr 16) and 255; val cg = (c shr 8) and 255; val cb = c and 255
            val mx = maxOf(cr, cg, cb); val mn = minOf(cr, cg, cb)
            if (mx == 0) continue
            val w = ((mx - mn).toDouble() / mx) * (mx / 255.0)
            r += cr * w; g += cg * w; b += cb * w; wSum += w
        }
        if (wSum < px.size * 0.04) return null
        return (0xFF shl 24) or ((r / wSum).toInt() shl 16) or ((g / wSum).toInt() shl 8) or (b / wSum).toInt()
    }

    fun dominant(src: Bitmap): Int? {
        val small = Bitmap.createScaledBitmap(src, 24, 24, true)
        val px = IntArray(24 * 24)
        small.getPixels(px, 0, 24, 0, 0, 24, 24)
        return dominant(px)
    }

    fun blurBitmap(src: Bitmap, surface: Int): Bitmap {
        val w = SIZE
        val h = (SIZE * src.height / src.width.coerceAtLeast(1)).coerceIn(8, SIZE * 2)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        return Bitmap.createBitmap(process(px, w, h, surface), w, h, Bitmap.Config.ARGB_8888)
    }
}

/** Album art, sharp for the tile and blurred for the card behind it; [tint] = the background's deep tone (B12). */
class ArtImages(val sharp: ImageBitmap, val blurred: ImageBitmap, val tint: Int = Backdrop.DEFAULT_TINT)

/**
 * A few decoded + blurred arts by URL, so a page change or HA's rotating proxy token doesn't
 * refetch or reblur. Demo paths ([DEMO]) are the bundled mix covers, decoded at once so the
 * screenshot tests see them.
 */
object ArtCache {
    const val DEMO = "/demo/art/"
    private val cache = LruCache<String, ArtImages>(6)

    /** The cache key: the URL without HA's `token=` (it rotates every few minutes). */
    fun key(path: String): String = path.replace(Regex("([?&])token=[^&]*&?"), "$1").trimEnd('?', '&')

    fun peek(path: String, res: Resources): ArtImages? {
        cache.get(key(path))?.let { return it }
        if (!path.startsWith(DEMO)) return null
        val id = MixArt.res(path.removePrefix(DEMO)) ?: return null
        return decode(res.openRawResource(id).use { it.readBytes() })?.also { cache.put(key(path), it) }
    }

    suspend fun load(path: String, ha: HaApi, res: Resources): ArtImages? {
        peek(path, res)?.let { return it }
        val bytes = withContext(Dispatchers.IO) { ha.fetchBytes(path) } ?: return null
        return withContext(Dispatchers.Default) { decode(bytes) }?.also { cache.put(key(path), it) }
    }

    private fun decode(bytes: ByteArray): ArtImages? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 320) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return ArtImages(bmp.asImageBitmap(), ArtBlur.blurBitmap(bmp, Night.well.toArgb()).asImageBitmap(), Backdrop.tintFor(ArtBlur.dominant(bmp)))
    }
}

/** Loads (and keeps) the art for [path]; the last art stays up while the next one loads. */
@Composable
fun rememberArt(path: String?, ha: HaApi): ArtImages? {
    val res = LocalContext.current.resources
    var art by remember { mutableStateOf(path?.let { ArtCache.peek(it, res) }) }
    LaunchedEffect(path) {
        if (path == null) { art = null; return@LaunchedEffect }
        ArtCache.peek(path, res)?.let { art = it; return@LaunchedEffect }
        // Retried: a fetch that fails while HA restarts shouldn't leave the gradient all track.
        var tries = 0
        while (true) {
            val a = ArtCache.load(path, ha, res)
            if (a != null) { art = a; break }
            art = null
            if (++tries >= 4) break
            delay(5_000L * tries)
        }
    }
    return art
}

/** The Media page's mix covers: the embedded art of the files the play_* scripts play (NAS, 2026-12-11). */
object MixArt {
    /** Words in what the play_* scripts play (file names, album names), per mix, lower case. */
    private val MATCH = listOf(
        "welcome to paradise" to "pdm",
        "dimitri from paris" to "dfp",
        "glitterbox" to "disco",
        "best vocal house" to "house",
        "the annual 2026" to "mos",
        "maximum bass turbo" to "trap",
    )

    /**
     * The mix playing, from the player's content id, album or title, or null. The house mixes are
     * local files and playlists, and HA has no entity_picture for them, so without this now
     * playing showed the placeholder and no blur (B8).
     */
    fun forPlaying(contentId: String?, album: String?, title: String?): String? {
        val hay = listOfNotNull(contentId?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }, album, title)
            .joinToString("\n").lowercase()
        if (hay.isEmpty()) return null
        return MATCH.firstOrNull { (k, _) -> k in hay }?.second
    }

    /** The art path for a player: HA's picture, else the bundled cover of the mix playing. */
    fun artPath(picture: String?, contentId: String?, album: String?, title: String?): String? =
        picture ?: forPlaying(contentId, album, title)?.let { ArtCache.DEMO + it }

    fun res(name: String): Int? = when (name.lowercase()) {
        "pdm" -> R.drawable.mix_pdm
        "dfp" -> R.drawable.mix_dfp
        "disco" -> R.drawable.mix_disco
        "house" -> R.drawable.mix_house
        "mos" -> R.drawable.mix_mos
        "dj", "gay" -> R.drawable.mix_dj
        "trap" -> R.drawable.mix_trap
        else -> null
    }
}
