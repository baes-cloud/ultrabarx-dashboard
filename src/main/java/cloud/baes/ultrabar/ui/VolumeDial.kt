package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.ha.EntityMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Geometry of the 270 degree volume gauge (Bae's sketch, mockups/volume-dial-sketch.png):
 * the gap is at the bottom, 0 sits at about 7:30 on a clock face, the arc runs clockwise over
 * the top, 100 sits at about 4:30. Angles "from top" are degrees clockwise from 12 o'clock.
 */
object DialMath {
    const val SWEEP = 270f
    /** Where 0 sits: 135 degrees anticlockwise of 12 o'clock (7:30). */
    const val ZERO_FROM_TOP = -135f

    fun fraction(pct: Int): Float = pct.coerceIn(0, 100) / 100f

    /** Degrees clockwise from 12 o'clock for a volume 0..100: 0 -> -135, 50 -> 0, 100 -> +135. */
    fun angleFromTop(pct: Int): Float = ZERO_FROM_TOP + SWEEP * fraction(pct)

    /** Compose's drawArc counts from 3 o'clock, clockwise, so 12 o'clock is -90. */
    fun toCompose(fromTop: Float): Float = ((fromTop - 90f) % 360f + 360f) % 360f

    /** Start angle of the arc for drawArc (135 = 7:30). */
    val composeStart: Float get() = toCompose(ZERO_FROM_TOP)

    fun sweep(pct: Int): Float = SWEEP * fraction(pct)

    /** Where the end of the filled arc sits for [pct], x to the right and y DOWN (screen), unit radius. */
    fun point(pct: Int): Pair<Double, Double> {
        val a = Math.toRadians(angleFromTop(pct).toDouble())
        return sin(a) to -cos(a)
    }
}

/**
 * One volume gauge: track in surface-raised, the filled arc in accent, the number in the
 * middle in Manrope 800 tabular figures (sized from the dial, so 100 never overflows).
 * [selected] adds an accent outline (what the knob moves), [dimmed] greys it (room not joined).
 * [backdrop] fills the disc first (for a dial over a picture). [caption] goes in
 * the gap at the bottom.
 */
@Composable
fun VolumeDial(
    pct: Int?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    dimmed: Boolean = false,
    backdrop: Color? = null,
    caption: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    BoxWithConstraints(
        modifier.aspectRatio(1f)
            .then(if (onClick != null) Modifier.clip(androidx.compose.foundation.shape.CircleShape).tap(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val d = if (maxWidth < maxHeight) maxWidth else maxHeight
        val density = LocalDensity.current
        val text = pct?.toString() ?: "--"
        // Sized from the space inside the arc (outline ring reserved, minus the stroke), smaller for "100".
        val inner = d - (RING * 2) - d * (STROKE * 2)
        val numberSize = with(density) { (inner * if (text.length >= 3) 0.31f else 0.40f).toSp() }
        val captionSize = with(density) { (d * 0.11f).coerceIn(10.dp, 14.dp).toSp() }
        // Dimmed dials soften only the arc, never the text, so unjoined rooms stay >= 6.5:1 AA+.
        val track = if (dimmed) p.raised.copy(alpha = 0.45f) else p.raised
        val arcFill = if (dimmed) p.accent.copy(alpha = 0.32f) else p.accent
        Canvas(Modifier.fillMaxSize()) {
            val full = size.minDimension
            val outline = 3.dp.toPx()
            val stroke = full * STROKE
            val c = Offset(size.width / 2, size.height / 2)
            if (backdrop != null) drawCircle(backdrop, full / 2, c)
            if (selected) drawCircle(p.accent, full / 2 - outline / 2, c, style = Stroke(outline))
            // The outline ring is always reserved, so the arc doesn't jump when the dial is selected.
            val r = full / 2 - RING.toPx() - stroke / 2
            val tl = Offset(c.x - r, c.y - r)
            val s = Size(r * 2, r * 2)
            drawArc(track, DialMath.composeStart, DialMath.SWEEP, false, tl, s, style = Stroke(stroke, cap = StrokeCap.Round))
            if (pct != null && pct > 0) {
                drawArc(arcFill, DialMath.composeStart, DialMath.sweep(pct), false, tl, s, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Txt(text, T.reading(numberSize), if (dimmed) p.mute else p.ink)
        if (caption != null) {
            Txt(caption, T.label(captionSize), p.mute, Modifier.align(Alignment.BottomCenter).padding(bottom = d * 0.06f))
        }
    }
}

/** Outline (3 dp) plus the gap inside it (3 dp), kept free round every dial. */
private val RING = 6.dp
/** Arc thickness as a share of the dial's diameter. */
private const val STROKE = 0.085f

/**
 * The popup a knob turn brings up over the page: one 270 degree volume arc per room, in the same
 * four columns as the room chips on Media. Dragging left or right on any arc adjusts that zone's
 * volume directly (whether grouped or not, streamed every 230 ms) without grouping/joining it.
 * Tapping a room selects it for the knob alone; tapping again or the Club volume pill returns to
 * the whole group.
 */
@Composable
fun VolumePopup(e: EntityMap, ui: UiState, c: Controller, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val room = ui.volumeRoom?.let { E.ROOMS.getOrNull(it) }
    Column(
        modifier.clip(Round16).background(p.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt("VOLUME", T.label(12.sp, FontWeight.ExtraBold).copy(letterSpacing = 0.14.em), p.accent)
            Txt(if (room == null) "Drag a dial to set it · tap one to put it on the knob · knob: whole group"
                else "Drag a dial to set it · knob: ${room.short} only (tap it again for the group)",
                T.body(13.sp), p.mute, Modifier.weight(1f), minSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            E.ROOMS.forEachIndexed { i, r ->
                val joined = c.roomJoined(i, e)
                val sel = ui.volumeRoom == i
                val pct = c.roomVolume(i, e)?.let { (it * 100).roundToInt() }
                val latestPct = rememberUpdatedState(pct)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(Round10)
                        .pointerInput(i) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startX = down.position.x
                                val startPct = latestPct.value ?: 0
                                val slop = 6.dp.toPx()
                                val dragSpan = (size.width * 0.85f).coerceAtLeast(1f)
                                var dragged = false
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    val dx = ch.position.x - startX
                                    if (!dragged && abs(dx) >= slop) dragged = true
                                    if (dragged) {
                                        ch.consume()
                                        val next = (startPct + (dx / dragSpan) * 100f).roundToInt().coerceIn(0, 100)
                                        c.setRoomVolume(i, next / 100.0)
                                    }
                                }
                                if (!dragged) c.volumeRoomTap(i)
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    VolumeDial(pct, Modifier.weight(1f).padding(top = 2.dp),
                        selected = sel, dimmed = !joined)
                    // One line per zone (Bae, 2026-12-18): the name, big; the knob's room gets an accent pill.
                    Box(
                        Modifier.padding(top = 2.dp).clip(RoundedCornerShape(50))
                            .background(if (sel) p.accent else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 1.dp),
                    ) {
                        Txt(r.short, T.label(20.sp, FontWeight.Bold), when { sel -> p.onAccent; joined -> p.ink; else -> p.mute }, minSize = 15.sp)
                    }
                }
            }
        }
    }
}
