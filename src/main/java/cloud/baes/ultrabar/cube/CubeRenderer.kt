package cloud.baes.ultrabar.cube

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import cloud.baes.ultrabar.R

/**
 * Draws the info cube's cards at the cube's 240 x 240 px, Sea glass Night only (the cube is an
 * always-dark screen), Manrope (800 for the big words and times, 600 for the rest), no Syne:
 * on this device Syne is the wordmark only (PLAN.md). Big type, few words: it is read from the
 * sofa or in the morning half awake. The pressed picture is the card at 0.8x on the background,
 * as the vendor client makes it, so a press visibly "gives".
 */
class CubeRenderer(context: Context) {
    companion object {
        const val SIZE = 240
        // Sea glass Night (~/.claude/CLAUDE.md)
        val BG = Color.rgb(0x1E, 0x23, 0x26)
        val SURFACE = Color.rgb(0x29, 0x30, 0x34)
        val RAISED = Color.rgb(0x33, 0x3B, 0x40)
        val LINE = Color.rgb(0x3F, 0x49, 0x4E)
        val INK = Color.rgb(0xED, 0xF2, 0xEF)
        val MUTE = Color.rgb(0xA7, 0xB4, 0xB1)
        val ACCENT = Color.rgb(0x8C, 0xBD, 0xB5)
        val ON_ACCENT = Color.rgb(0x12, 0x20, 0x1E)
        val ROSE = Color.rgb(0xEA, 0xC3, 0xBD)
        val WARN = Color.rgb(0xF5, 0xD7, 0x6E)
        val HARBOUR = Color.rgb(0x8F, 0xB3, 0xC2)
        /** The info card's event band: Night graphite lifted toward the accent (B13). */
        val BAND = Color.rgb(0x25, 0x3B, 0x39)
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
        c.drawColor(BG)
        when (card) {
            is CubeCard.Idle -> idle(c, card.view)
            is CubeCard.Door -> action(c, "INTERCOM", "Door", "Someone's at the entrance", HARBOUR, "Hold to let in", null)
            is CubeCard.Alarm -> action(c, "WORK ALARM", "Alarm", "Good morning", WARN, "Hold to stop", "Tap to snooze 5 min")
            is CubeCard.Washer -> info(c, "LAUNDRY", "Washing's done", "Ready to hang out", ACCENT)
            is CubeCard.AlertCard -> info(c, "ALERT", card.title, card.message, if (card.loud) ROSE else WARN)
            is CubeCard.Done -> done(c)
        }
        return b
    }

    // ---- pieces ----------------------------------------------------------------------------

    private fun paint(tf: Typeface, px: Float, color: Int, spacing: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = tf; textSize = px; this.color = color; letterSpacing = spacing; isSubpixelText = true
    }

    private fun label(c: Canvas, text: String, y: Float, color: Int = MUTE) =
        c.drawText(text, 18f, y, paint(semi, 12f, color, 0.12f))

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
     * B13 (Bae: "from the couch I can only see 6:50"): read from across the room, so two things
     * only, each as big as the screen allows. Top: the alarm time filling the width, the day over
     * it. Bottom: a full-bleed tinted band with the next event, its time in accent and its title
     * in big type over two lines. No rules or outlines; the band's colour is the divider. The
     * other alarm (phone or house) is a short tag on the day line, only when it differs.
     */
    private fun idle(c: Canvas, v: IdleView) {
        val x = 16f
        val w = SIZE - 2 * x
        val day = v.alarmLine.substringBefore(" · ")
        // Day line: "Tomorrow" in accent, the other alarm as a tag on the right.
        val dp = paint(bold, 21f, ACCENT)
        val tag = v.phoneLine?.let { shortOther(it) }
        val tp = paint(bold, 17f, MUTE)
        val tagW = tag?.let { tp.measureText(it) } ?: 0f
        if (v.alarmTime != null) {
            fit(c, day, x, 34f, dp, w - tagW - 10f, 16f)
            tag?.let { c.drawText(it, SIZE - x - tagW, 34f, tp) }
            val big = paint(bold, 92f, INK, -0.03f)
            fitWidth(big, v.alarmTime, w + 6f)
            c.drawText(v.alarmTime, x - 5f, 112f, big)
        } else {
            c.drawText("No alarm", x, 92f, paint(bold, 44f, INK, -0.02f))
            tag?.let { fit(c, it, x, 34f, tp, w) }
        }
        // Event band.
        c.drawRect(0f, 136f, SIZE.toFloat(), SIZE.toFloat(), Paint().apply { color = BAND })
        val e = v.events.firstOrNull()
        if (e == null) {
            val ep = paint(bold, 21f, MUTE)
            var y = 180f
            for (l in wrap(v.emptyEvents, ep, w, 2)) { c.drawText(l, x, y, ep); y += 27f }
            return
        }
        fit(c, e.whenText, x, 164f, paint(bold, 18f, ACCENT), w, 14f)
        val title = paint(bold, 26f, INK, -0.01f)
        var lines = wrap(e.title, title, w, 2)
        if (lines.size == 2 && lines.last().endsWith("…")) { title.textSize = 22f; lines = wrap(e.title, title, w, 2) }
        var y = if (lines.size == 1) 200f else 194f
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
        label(c, tag, 30f, tint)
        c.drawText(word, 15f, 96f, paint(bold, 58f, INK, -0.02f))
        fit(c, sub, 18f, 124f, paint(semi, 15f, MUTE), SIZE - 36f, 12f)
        hint?.let { fit(c, it, 18f, 160f, paint(semi, 13f, MUTE), SIZE - 36f, 11f) }
        val r = RectF(16f, 176f, SIZE - 16f, 222f)
        c.drawRoundRect(r, 23f, 23f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT })
        val p = paint(bold, 19f, ON_ACCENT)
        val tw = p.measureText(pill)
        c.drawText(pill, (SIZE - tw) / 2f, r.centerY() + 7f, p)
    }

    /** A card a tap dismisses. */
    private fun info(c: Canvas, tag: String, title: String, message: String, tint: Int) {
        label(c, tag, 30f, tint)
        val tp = paint(bold, 30f, INK, -0.01f)
        var y = 70f
        for (l in wrap(title, tp, SIZE - 36f, 2)) { c.drawText(l, 17f, y, tp); y += 34f }
        val mp = paint(semi, 15f, MUTE)
        y += 4f
        for (l in wrap(message, mp, SIZE - 36f, 3)) { c.drawText(l, 18f, y, mp); y += 20f }
        val hp = paint(semi, 13f, MUTE)
        c.drawRect(18f, 196f, SIZE - 18f, 197f, Paint().apply { color = LINE })
        c.drawText("Tap to dismiss", 18f, 220f, hp)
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
