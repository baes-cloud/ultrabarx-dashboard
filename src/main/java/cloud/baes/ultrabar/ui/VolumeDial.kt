package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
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

/** The bar's one ring: 270 degrees, stroke 8, gap at the bottom. Volumes and the aircon both use it. */
fun DrawScope.ring(track: Color, fill: Color, fraction: Float?) {
    val stroke = 8.dp.toPx()
    val r = (size.minDimension - stroke) / 2
    val tl = Offset(size.width / 2 - r, size.height / 2 - r)
    val s = Size(r * 2, r * 2)
    val st = Stroke(stroke, cap = StrokeCap.Round)
    drawArc(track, DialMath.composeStart, DialMath.SWEEP, false, tl, s, style = st)
    if (fraction != null && fraction > 0f) drawArc(fill, DialMath.composeStart, DialMath.SWEEP * fraction, false, tl, s, style = st)
}

/**
 * The dials a knob turn brings up over Media: one per room, on the tab columns, with nothing
 * behind them. The Club's own dial takes the art's place in the player (TV has no player, so there
 * it is the first of five). Drag left or right on a dial to set that zone, joined or not; tap puts
 * it on the knob (a dot and the name in accent), tap again for the whole group.
 */
@Composable
fun VolumePopup(e: EntityMap, ui: UiState, c: Controller) {
    val onTv = ui.page == cloud.baes.ultrabar.core.Page.TV
    val step = if (onTv) 275 else 200
    if (onTv) ClubDial(ui, c, Modifier.at(24, 76, 271, 192))
    E.ROOMS.forEachIndexed { i, r ->
        DialColumn(
            r.short, c.roomVolume(i, e)?.let { (it * 100).roundToInt() }, Modifier.at(24 + step * (if (onTv) i + 1 else i), 76, step - 4, 192),
            onKnob = ui.volumeRoom == i, joined = c.roomJoined(i, e),
            onDrag = { c.setRoomVolume(i, it / 100.0) },
        ) { c.volumeRoomTap(i) }
    }
}

/** The Club's own dial. Grouped rooms move with it, so it's what the knob turns unless a room is picked. */
@Composable
fun ClubDial(ui: UiState, c: Controller, modifier: Modifier = Modifier) =
    DialColumn("Club", c.clubVolumePct(), modifier, onKnob = ui.volumeRoom == null, joined = true,
        onDrag = { c.setClubVolume(it / 100.0) }) { c.volumeGroupTap() }

/** One dial over its name, in a 192 high column: drag left or right to set it, tap to put it on the knob. */
@Composable
private fun DialColumn(name: String, pct: Int?, modifier: Modifier, onKnob: Boolean, joined: Boolean, onDrag: (Int) -> Unit, onTap: () -> Unit) {
    val p = LocalPalette.current
    val latestPct = rememberUpdatedState(pct)
    val drag = rememberUpdatedState(onDrag)
    val tap = rememberUpdatedState(onTap)
    Box(
        modifier
            .pointerInput(name) {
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
                            drag.value((startPct + (dx / dragSpan) * 100f).roundToInt().coerceIn(0, 100))
                        }
                    }
                    if (!dragged) tap.value()
                }
            },
    ) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = 16.dp).size(132.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) { ring(p.ringTrack, if (joined) p.accent else p.accent.copy(alpha = 0.38f), pct?.let(DialMath::fraction)) }
            Txt(pct?.toString() ?: "--", T.number(), if (joined) p.ink else p.mute)
        }
        Row(Modifier.align(Alignment.TopCenter).padding(top = 154.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onKnob) Box(Modifier.size(6.dp).clip(CircleShape).background(p.accent))
            Txt(name, T.name(onKnob), when { onKnob -> p.accent; joined -> p.ink; else -> p.mute })
        }
    }
}
