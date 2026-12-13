package cloud.baes.ultrabar.cube

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import cloud.baes.ultrabar.R

/**
 * Draws the info cube's cards at the cube's 240 x 240 px, Sea glass Night only (the cube is an
 * always-dark screen), Manrope (800 for the big words and times, 600 for the rest), no Syne:
 * on this device Syne is the wordmark only (PLAN.md). B14: colour-coded full-width alert banners
 * (crimson for leak/intruder, gold for security, accent for laundry) and luminous rounded event
 * band on the idle card so card states read instantly from the sofa.
 */
class CubeRenderer(context: Context) {
    companion object {
        const val SIZE = 240
        // Sea glass Night (~/.claude/CLAUDE.md), synced to B12/B14 bar tokens.
        val BG = Color.rgb(0x1E, 0x23, 0x26)
        val BG_TOP = Color.rgb(0x16, 0x1C, 0x1F)
        val SURFACE = Color.rgb(0x29, 0x30, 0x34)
        val RAISED = Color.rgb(0x33, 0x3B, 0x40)
        val LINE = Color.rgb(0x3F, 0x49, 0x4E)
        val INK = Color.rgb(0xED, 0xF2, 0xEF)
        /** Synced to Night.mute (#C6D0CD) for sofa legibility. */
        val MUTE = Color.rgb(0xC6, 0xD0, 0xCD)
        val ACCENT = Color.rgb(0x8C, 0xBD, 0xB5)
        val ON_ACCENT = Color.rgb(0x12, 0x20, 0x1E)
        val ROSE = Color.rgb(0xEA, 0xC3, 0xBD)
        val WARN = Color.rgb(0xF5, 0xD7, 0x6E)
        val DARK_INK = Color.rgb(0x12, 0x1E, 0x24)
        val ALARM_BG = Color.rgb(0x8E, 0x1F, 0x31)
        val HARBOUR = Color.rgb(0x8F, 0xB3, 0xC2)
        val BAND = Color.rgb(0x25, 0x3B, 0x39)
        val BAND_TOP = Color.rgb(0x2A, 0x46, 0x42)
        val BAND_BOT = Color.rgb(0x20, 0x35, 0x33)
    }

    private val bold: Typeface = font(context, R.font.manrope_800, Typeface.DEFAULT_BOLD)
    private val semi: Typeface = font(context, R.font.manrope_600, Typeface.DEFAULT)

    private fun font(c: Context, id: Int, fallback: Typeface): Typeface =
        runCatching { ResourcesCompat.getFont(c, id) }.getOrNull() ?: fallback

    fun face(card: CubeCard): CubeFace {
        val bmp = bitmap(card)
        val pressed = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(pressed).apply {
            drawColor(BG)
            val s = (SIZE * 0.8f).toInt()
            val o = (SIZE - s) / 2f
            drawBitmap(Bitmap.createScaledBitmap(bmp, s, s, true), o, o, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return CubeFace(image(bmp), image(pressed))
    }

    fun image(b: Bitmap): CubeImage {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return CubeImage(b.width, b.height, px)
    }

    fun bitmap(card: CubeCard): Bitmap {
        val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        drawBaseGradient(c, BG_TOP, BG)
        when (card) {
            is CubeCard.Idle -> idle(c, card.view)
            is CubeCard.Door -> action(c, "INTERCOM", "Door", "Someone's at the entrance", HARBOUR, "Hold to let in", null)
            is CubeCard.Alarm -> action(c, "WORK ALARM", "Alarm", "Good morning", WARN, "Hold to stop", "Tap to snooze 5 min")
            is CubeCard.Washer -> bannerInfo(
                c, bannerBg = ACCENT, bannerFg = ON_ACCENT, tag = "LAUNDRY",
                title = "Washing's done", message = "Ready to hang out",
                msgColor = MUTE, washColor = Color.argb(60, 0x8C, 0xBD, 0xB5),
                baseColor = Color.rgb(0x16, 0x1F, 0x1E), glyph = BannerGlyph.WASHER,
            )
            is CubeCard.AlertCard -> if (card.loud) {
                val tag = when {
                    "leak" in card.title.lowercase() -> "ALERT · LEAK"
                    "intruder" in card.title.lowercase() -> "ALERT · INTRUDER"
                    else -> "ALERT"
                }
                bannerInfo(
                    c, bannerBg = ALARM_BG, bannerFg = Color.WHITE, tag = tag,
                    title = card.title, message = card.message,
                    msgColor = ROSE, washColor = Color.argb(95, 0x8E, 0x1F, 0x31),
                    baseColor = Color.rgb(0x18, 0x13, 0x16),
                    glyph = if ("leak" in card.title.lowercase()) BannerGlyph.DROP else BannerGlyph.WARN,
                )
            } else {
                bannerInfo(
                    c, bannerBg = WARN, bannerFg = DARK_INK, tag = "SECURITY",
                    title = card.title, message = card.message,
                    msgColor = WARN, washColor = Color.argb(62, 0xF5, 0xD7, 0x6E),
                    baseColor = Color.rgb(0x1A, 0x19, 0x14), glyph = BannerGlyph.LOCK,
                )
            }
            is CubeCard.Done -> done(c)
        }
        return b
    }

    private enum class BannerGlyph { DROP, LOCK, WARN, WASHER }

    // ---- pieces ----------------------------------------------------------------------------

    private fun drawBaseGradient(c: Canvas, top: Int, bot: Int) {
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), top, bot, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), p)
    }

    private fun paint(tf: Typeface, px: Float, color: Int, spacing: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = tf; textSize = px; this.color = color; letterSpacing = spacing; isSubpixelText = true
    }

    private fun label(c: Canvas, text: String, y: Float, color: Int = MUTE) =
        c.drawText(text, 18f, y, paint(bold, 14f, color, 0.10f))

    /** Draws [text] left-aligned at [x], shrinking to [minPx] and then ellipsising to fit [maxW]. */
    private fun fit(c: Canvas, text: String, x: Float, y: Float, p: Paint, maxW: Float, minPx: Float = p.textSize) {
        while (p.measureText(text) > maxW && p.textSize > minPx) p.textSize -= 1f
        c.drawText(ellipsize(text, p, maxW), x, y, p)
    }

    private fun ellipsize(text: String, p: Paint, maxW: Float): String {
        if (p.measureText(text) <= maxW) return text
        var t = text
        while (t.isNotEmpty() && p.measureText("$t…") > maxW) t = t.dropLast(1)
        return t.trimEnd() + "…"
    }

    /** Word wrap into at most [maxLines] lines; the last one is ellipsised. */
    private fun wrap(text: String, p: Paint, maxW: Float, maxLines: Int): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = ArrayList<String>()
        var cur = ""
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (p.measureText(next) <= maxW || cur.isEmpty()) { cur = next; i++ }
            else { lines += cur; cur = ""; if (lines.size == maxLines - 1) break }
        }
        val rest = (listOf(cur) + words.drop(i)).filter { it.isNotEmpty() }.joinToString(" ")
        if (rest.isNotEmpty()) lines += ellipsize(rest, p, maxW)
        return lines.take(maxLines)
    }

    /**
     * B13/B14 idle card: sofa-readable clock over a rounded top-corner event band with a subtle
     * luminous sea-glass lip so the two halves separate crisply at 1.5 m.
     */
    private fun idle(c: Canvas, v: IdleView) {
        val x = 16f
        val w = SIZE - 2 * x
        val day = v.alarmLine.substringBefore(" · ")
        val dp = paint(bold, 21f, ACCENT)
        val tag = v.phoneLine?.let { shortOther(it) }
        val tp = paint(bold, 17f, MUTE)
        val tagW = tag?.let { tp.measureText(it) } ?: 0f
        if (v.alarmTime != null) {
            fit(c, day, x, 34f, dp, w - tagW - 10f, 16f)
            tag?.let { c.drawText(it, SIZE - x - tagW, 34f, tp) }
            val big = paint(bold, 90f, INK, -0.03f)
            fitWidth(big, v.alarmTime, w + 6f)
            c.drawText(v.alarmTime, x - 4f, 110f, big)
        } else {
            c.drawText("No alarm", x, 90f, paint(bold, 44f, INK, -0.02f))
            tag?.let { fit(c, it, x, 34f, tp, w) }
        }
        // Rounded top-corner event band + luminous 2 px sea-glass top lip.
        val bandTop = 134f
        val bandRect = RectF(0f, bandTop, SIZE.toFloat(), SIZE + 20f)
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, bandTop, 0f, SIZE.toFloat(), BAND_TOP, BAND_BOT, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(bandRect, 16f, 16f, bandPaint)
        val lipPath = Path().apply {
            moveTo(0f, bandTop + 16f)
            arcTo(RectF(0f, bandTop, 32f, bandTop + 32f), 180f, 90f, false)
            lineTo(SIZE - 16f, bandTop)
            arcTo(RectF(SIZE - 32f, bandTop, SIZE.toFloat(), bandTop + 32f), 270f, 90f, false)
        }
        c.drawPath(lipPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 0x8C, 0xBD, 0xB5)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        })

        val e = v.events.firstOrNull()
        if (e == null) {
            val ep = paint(bold, 20f, MUTE)
            var y = 178f
            for (l in wrap(v.emptyEvents, ep, w, 2)) { c.drawText(l, x, y, ep); y += 26f }
            return
        }
        fit(c, e.whenText, x, 164f, paint(bold, 18f, ACCENT), w, 14f)
        val title = paint(bold, 26f, INK, -0.01f)
        var lines = wrap(e.title, title, w, 2)
        if (lines.size == 2 && lines.last().endsWith("…")) { title.textSize = 22f; lines = wrap(e.title, title, w, 2) }
        var y = if (lines.size == 1) 202f else 194f
        for (l in lines) { c.drawText(l, x, y, title); y += 28f }
    }

    /** "Phone · Tomorrow 07:10" -> "Phone 07:10": the day is already on the line. */
    private fun shortOther(line: String): String {
        val who = line.substringBefore(" · ")
        val t = Regex("\\d{1,2}:\\d{2}").find(line)?.value ?: return who
        return "$who $t"
    }

    private fun fitWidth(p: Paint, text: String, maxW: Float) {
        while (p.measureText(text) > maxW && p.textSize > 40f) p.textSize -= 2f
    }

    /** A card that wants a hold: big word, one line, and the gesture in a pill. */
    private fun action(c: Canvas, tag: String, word: String, sub: String, tint: Int, pill: String, hint: String?) {
        label(c, tag, 32f, tint)
        c.drawText(word, 15f, 96f, paint(bold, 58f, INK, -0.02f))
        fit(c, sub, 18f, 126f, paint(semi, 16f, MUTE), SIZE - 36f, 12f)
        hint?.let { fit(c, it, 18f, 160f, paint(semi, 14f, MUTE), SIZE - 36f, 11f) }
        val r = RectF(16f, 176f, SIZE - 16f, 222f)
        c.drawRoundRect(r, 23f, 23f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT })
        val p = paint(bold, 19f, ON_ACCENT)
        val tw = p.measureText(pill)
        c.drawText(pill, (SIZE - tw) / 2f, r.centerY() + 7f, p)
    }

    /** B14 colour-coded alert/info card: full-width header banner + radial wash + readable footer. */
    private fun bannerInfo(
        c: Canvas,
        bannerBg: Int,
        bannerFg: Int,
        tag: String,
        title: String,
        message: String,
        msgColor: Int,
        washColor: Int,
        baseColor: Int,
        glyph: BannerGlyph,
    ) {
        c.drawColor(baseColor)
        val wash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(SIZE / 2f, 52f, 195f, washColor, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 52f, SIZE.toFloat(), SIZE.toFloat(), wash)
        // Full-width colour header banner.
        c.drawRect(0f, 0f, SIZE.toFloat(), 52f, Paint().apply { color = bannerBg })
        fit(c, tag, 16f, 33f, paint(bold, 15f, bannerFg, 0.08f), 172f, 12f)
        drawBannerGlyph(c, glyph, bannerFg)

        // Headline + message body.
        val tp = paint(bold, 34f, Color.WHITE, -0.02f)
        var lines = wrap(title, tp, SIZE - 32f, 2)
        if (lines.size == 2 && lines.last().endsWith("…")) { tp.textSize = 28f; lines = wrap(title, tp, SIZE - 32f, 2) }
        var y = if (lines.size == 1) 96f else 89f
        for (l in lines) { c.drawText(l, 16f, y, tp); y += 36f }

        val mp = paint(if (msgColor == WARN) bold else semi, 17f, msgColor)
        y += 6f
        for (l in wrap(message, mp, SIZE - 32f, 2)) { c.drawText(l, 16f, y, mp); y += 22f }

        // Crisp 16 px "Tap to dismiss" footer.
        c.drawRect(16f, 193f, SIZE - 16f, 194f, Paint().apply { color = Color.argb(46, 255, 255, 255) })
        c.drawText("Tap to dismiss", 16f, 221f, paint(semi, 16f, MUTE))
    }

    private fun drawBannerGlyph(c: Canvas, glyph: BannerGlyph, color: Int) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = 2.6f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val cx = 212f; val cy = 26f
        when (glyph) {
            BannerGlyph.DROP -> {
                val p = Path().apply {
                    moveTo(cx, cy - 11f)
                    cubicTo(cx + 2f, cy - 8f, cx + 9f, cy + 1f, cx + 9f, cy + 5f)
                    arcTo(RectF(cx - 9f, cy - 4f, cx + 9f, cy + 14f), 0f, 180f, false)
                    cubicTo(cx - 9f, cy + 1f, cx - 2f, cy - 8f, cx, cy - 11f)
                    close()
                }
                c.drawPath(p, fill)
            }
            BannerGlyph.LOCK -> {
                // Shackle + body.
                c.drawArc(RectF(cx - 5.5f, cy - 11f, cx + 5.5f, cy + 1f), 180f, 180f, false, stroke)
                c.drawRoundRect(RectF(cx - 8f, cy - 2f, cx + 8f, cy + 11f), 2.5f, 2.5f, fill)
            }
            BannerGlyph.WARN -> {
                val p = Path().apply {
                    moveTo(cx, cy - 11f)
                    lineTo(cx + 11f, cy + 10f)
                    lineTo(cx - 11f, cy + 10f)
                    close()
                }
                c.drawPath(p, stroke)
                c.drawLine(cx, cy - 4f, cx, cy + 3f, stroke)
                c.drawCircle(cx, cy + 7f, 1.5f, fill)
            }
            BannerGlyph.WASHER -> {
                c.drawRoundRect(RectF(cx - 9f, cy - 10f, cx + 9f, cy + 10f), 3f, 3f, stroke)
                c.drawLine(cx - 9f, cy - 4f, cx + 9f, cy - 4f, stroke)
                c.drawCircle(cx, cy + 3f, 4.5f, stroke)
            }
        }
    }

    private fun done(c: Canvas) {
        val cx = SIZE / 2f
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT; style = Paint.Style.STROKE; strokeWidth = 8f }
        c.drawCircle(cx, 100f, 46f, ring)
        val tick = Path().apply { moveTo(cx - 22f, 101f); lineTo(cx - 6f, 117f); lineTo(cx + 24f, 86f) }
        c.drawPath(tick, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT; style = Paint.Style.STROKE; strokeWidth = 9f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        })
        val p = paint(bold, 30f, INK)
        val t = "Done"
        c.drawText(t, cx - p.measureText(t) / 2f, 196f, p)
    }
}
