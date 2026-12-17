package cloud.baes.ultrabar.ui

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.sqrt

/**
 * B12 (Bae: "the colour is the background, cards and buttons semi transparent on top"): the
 * bar's background is a soft mesh of deep Sea glass colours over graphite, rendered once into a
 * small bitmap ([W] x [H], a quarter of the bar) and stretched with bilinear filtering. Android
 * 10 has no RenderEffect, so there is no live blur: every surface is plain alpha over this field,
 * and popups that cover the page ([frost]) draw their own slice of the same bitmap first, which
 * reads as frosted glass for the cost of one bitmap draw.
 *
 * Deep teal glows from the top left (behind the tabs), deep harbour from the bottom, and the
 * right end (behind now playing) takes a deep tone picked from the album art ([tintFor]), so
 * the field follows the music without ever leaving the palette (no orange, no brown).
 * Pure functions on ARGB ints, so the contrast rule is a unit test (BackdropTest).
 */
object Backdrop {
    const val W = 356
    const val H = 70

    const val BASE_TOP = 0xFF1C2122.toInt()      // calm mineral slate-graphite
    const val BASE_BOTTOM = 0xFF15191A.toInt()
    const val GREEN = 0xFF213630.toInt()         // muted dusty sage-green (less green, Pixel-wallpaper tone)
    const val MOSS = 0xFF1E2F2C.toInt()

    // Muted deep tones of the Sea glass hues: calm colour at low luminance, so light text stays AA.
    const val TEAL = 0xFF203836.toInt()          // muted accent #8CBDB5
    const val HARBOUR = 0xFF22333D.toInt()       // muted harbour #8FB3C2
    const val ROSE = 0xFF4B2537.toInt()          // muted dusky rose/pink
    const val MIST = 0xFF253631.toInt()          // muted sage mist
    const val SHEEN = 0xFF8CBDB5.toInt()         // the light accent, a whisper along the top

    /** No art (or grey art): the warm end, so the field still runs sage to rose. */
    const val DEFAULT_TINT = ROSE
    val TINTS = listOf(TEAL, HARBOUR, ROSE, MIST)

    private class Blob(val x: Float, val y: Float, val r: Float, val color: Int, val strength: Float)

    // Muted mineral field: soft dusty sage on the left, calm harbour-slate through the middle,
    // and dusky rose/pink on the right, with the album-art tone as a subtle glow just inside it.
    private fun blobs(tint: Int) = listOf(
        Blob(0.12f, -0.10f, 0.54f, GREEN, 0.72f),
        Blob(0.46f, 1.20f, 0.46f, HARBOUR, 0.58f),
        Blob(0.34f, 0.42f, 0.28f, MOSS, 0.30f),
        Blob(0.74f, 0.55f, 0.22f, tint, 0.38f),
        Blob(0.94f, 0.45f, 0.32f, ROSE, 0.90f),
        Blob(0.30f, -1.2f, 0.30f, SHEEN, 0.06f),
    )

    /** The field as ARGB pixels, [w] x [h], for the bar's 1424:280 shape. */
    fun render(tint: Int, w: Int = W, h: Int = H): IntArray {
        val out = IntArray(w * h)
        val aspect = h.toFloat() / w      // a blob is round on the bar, not stretched
        val bs = blobs(tint)
        for (y in 0 until h) {
            val v = y / (h - 1f)
            for (x in 0 until w) {
                val u = x / (w - 1f)
                var c = lerp(BASE_TOP, BASE_BOTTOM, v)
                for (b in bs) {
                    val dx = u - b.x
                    val dy = (v - b.y) * aspect
                    val d = sqrt(dx * dx + dy * dy) / b.r
                    if (d < 1f) {
                        val f = (1f - d * d).let { it * it }
                        c = lerp(c, b.color, f * b.strength)
                    }
                }
                out[y * w + x] = c
            }
        }
        return out
    }

    fun bitmap(tint: Int): ImageBitmap =
        Bitmap.createBitmap(render(tint), W, H, Bitmap.Config.ARGB_8888).asImageBitmap()

    /**
     * The deep tone for an album's dominant colour (ArtBlur.dominant): blue to harbour, cyan to
     * teal, green and yellow to mist, red, orange, brown and purple to rose. Grey art, or none,
     * gets [DEFAULT_TINT].
     */
    fun tintFor(dominant: Int?): Int {
        if (dominant == null) return DEFAULT_TINT
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV((dominant shr 16) and 255, (dominant shr 8) and 255, dominant and 255, hsv)
        return tintForHsv(hsv[0], hsv[1], hsv[2])
    }

    fun tintForHsv(hue: Float, sat: Float, value: Float): Int = when {
        sat < 0.18f || value < 0.12f -> DEFAULT_TINT
        hue < 55f -> ROSE
        hue < 160f -> MIST
        hue < 192f -> TEAL
        hue < 255f -> HARBOUR
        else -> ROSE
    }

    fun lerp(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * k + 0.5f).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** [top] (alpha) over the opaque [under], as ARGB. */
    fun over(top: Int, under: Int): Int {
        val a = ((top ushr 24) and 255) / 255f
        return lerp(under, top or (0xFF shl 24), a)
    }

    /** The brightest pixel of the field for [tint] (where text on glass is hardest to read). */
    fun brightest(tint: Int): Int = render(tint).maxBy { ArtBlur.luminance(it) }

}

/** What the root draws and [frost] samples: the field now showing, and the root's size. */
class BackdropHolder {
    var image by mutableStateOf<ImageBitmap?>(null)
    var rootSize by mutableStateOf(IntSize.Zero)
}

val LocalBackdrop = staticCompositionLocalOf<BackdropHolder?> { null }

/** Draws [img] stretched over [size] at [offset], bilinear (the field is a quarter-size bitmap). */
fun DrawScope.drawField(img: ImageBitmap, offset: IntOffset, size: IntSize, alpha: Float = 1f) {
    drawImage(img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height), dstOffset = offset, dstSize = size,
        alpha = alpha, filterQuality = FilterQuality.Low)
}

/**
 * Frosted glass for something that covers the page (popups, sheets): its own slice of the
 * background field, then [tint]. Put it after a clip. One bitmap draw, no blur, no layer.
 */
fun Modifier.frost(tint: Color): Modifier = composed {
    val holder = LocalBackdrop.current
    var pos by remember { mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { pos = it.positionInRoot() }
        .drawBehind {
            val img = holder?.image
            val root = holder?.rootSize ?: IntSize.Zero
            if (img != null && root.width > 0) drawField(img, IntOffset(-pos.x.toInt(), -pos.y.toInt()), root)
            else drawRect(Color(Backdrop.BASE_TOP))
            drawRect(tint)
        }
}
