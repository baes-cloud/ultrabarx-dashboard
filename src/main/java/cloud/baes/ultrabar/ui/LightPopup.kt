package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.LIGHT_SWATCHES
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.ha.EntityMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** A light's colour for a hue swatch, slightly toned to sit softly inside smoked glass. */
fun hueColor(h: Int): Color = Color.hsv(h.toFloat(), 0.72f, 0.96f)

/** Approximate white of a colour temperature, for the strip: warm cream to cool blue-white (no orange). */
private val WARM_PRESETS = listOf(
    Triple("Candle", 2200, Color(0xFFF6D88E)), // warm yellow, not peach (no orange in Sea glass)
    Triple("Warm", 2700, Color(0xFFFBE0B4)),
    Triple("Soft", 3500, Color(0xFFFFF2DD)),
    Triple("Day", 5000, Color(0xFFE1EEFF)),
)

/**
 * Long press on a lamp: the light on its own. Left, straight on the page: a tall brightness well that
 * fills yellow (drag or tap), the name, the level and the on/off pill. Right: a panel with colours
 * and whites, only when the light has them ([cloud.baes.ultrabar.core.LightCaps]). Opening it sends
 * nothing; the round X (or a left-edge swipe, another page, knob hold or the screensaver) closes it.
 * While it shows, the knob moves this light's brightness and pushing it toggles the lamp.
 */
@Composable
fun LightPopup(i: Int, e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    val lamp = E.LAMPS[i]
    val st = e[lamp.light]
    val caps = c.lightCaps(i)
    val bri = c.lightBrightnessPct(i)
    val on = st?.isOn == true || (ui.lightEdit.brightnessPct ?: 0) > 0
    val unavailable = st == null || st.isUnavailable
    val hue = ui.lightEdit.hue ?: if (ui.lightEdit.kelvin == null && st?.attrString("color_mode") in setOf("hs", "xy", "rgb", "rgbw", "rgbww"))
        st?.attrDoubleList("hs_color")?.firstOrNull()?.roundToInt() else null
    val kelvin = ui.lightEdit.kelvin ?: if (ui.lightEdit.hue == null && st?.attrString("color_mode") == "color_temp")
        st.attrDouble("color_temp_kelvin")?.toInt() else null

    if (caps.brightness) BrightnessBar(if (on) (bri ?: 0) / 100f else 0f, Modifier.at(24, 92, 72, 160)) {
        c.setLightBrightness((it * 100).roundToInt().coerceAtLeast(1))
    }
    val x = if (caps.brightness) 128 else 24
    Txt(lamp.name, T.title(), p.ink, Modifier.at(x, 88, 230, 28))
    when {
        unavailable -> Txt("Unavailable", T.name(), p.mute, Modifier.at(x, 148))
        caps.brightness -> Row(Modifier.at(x, 134), verticalAlignment = Alignment.Bottom) {
            Txt(if (on) "${bri ?: 0}" else "0", T.number(), p.ink)
            Txt("%", T.title().copy(fontWeight = FontWeight.Medium), p.mute, Modifier.padding(start = 2.dp, bottom = 5.dp))
        }
        else -> Txt(if (on) "On" else "Off", T.number(), p.ink, Modifier.at(x, 134))
    }
    PillKey(if (on) "Turn off" else "Turn on", BarIcons.power, Modifier.at(x, 204, 160, 48)) { c.toggleLamp(i) }

    val panel = caps.color || caps.temp
    if (panel) Plate(Modifier.at(452, 76, 948, 192))
    if (caps.color) {
        Eyebrow("Colour", Modifier.at(468, 92))
        LIGHT_SWATCHES.forEachIndexed { k, (h, _) ->
            val sel = hue != null && hueDistance(hue, h) <= 12
            Box(
                Modifier.at(468 + 84 * k - 5, 111, 58, 58).clip(CircleShape)
                    .then(if (sel) Modifier.border(2.dp, p.ink, CircleShape) else Modifier)
                    .padding(5.dp).clip(CircleShape).background(hueColor(h)).tap { c.setLightHue(h) },
            )
        }
    }
    if (caps.temp) {
        val y = if (caps.color) 180 else 92
        Eyebrow("White", Modifier.at(468, y))
        val closest = kelvin?.let { k -> WARM_PRESETS.minByOrNull { abs(it.second - k) }?.second }
        Track(Modifier.at(468, y + 24, 636, 48)) {
            WARM_PRESETS.forEach { (name, k, dot) ->
                val sel = closest == k
                Segment(sel, { c.setLightKelvin(k.coerceIn(caps.minK, caps.maxK)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(dot).border(1.dp, p.ink.copy(alpha = if (p.night) 0f else 0.25f), CircleShape))
                        Txt(name, T.name(sel), if (sel) p.onInk else p.ink)
                    }
                }
            }
        }
    }
    RoundKey(BarIcons.close, Modifier.at(if (panel) 1336 else 372, 92), "Close") { c.closeLight() }
}

/**
 * The brightness well: filled `lights-on` yellow from the bottom. Press anywhere to jump, drag up
 * and down to move. Only reacts to a fresh press on itself, so the long press that opened the
 * popup can never move it.
 */
@Composable
fun BrightnessBar(value: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    val p = LocalPalette.current
    val change = rememberUpdatedState(onChange)
    Box(
        modifier.well(p, Round12, ground = true)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun frac(y: Float) = (1f - y / size.height).coerceIn(0f, 1f)
                    down.consume()
                    change.value(frac(down.position.y))
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        change.value(frac(ch.position.y))
                    }
                }
            },
    ) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(value.coerceIn(0f, 1f)).background(p.lightOn))
    }
}

private fun hueDistance(a: Int, b: Int): Int = abs(a - b).let { minOf(it, 360 - it) }

