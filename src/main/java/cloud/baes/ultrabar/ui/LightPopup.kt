package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.LIGHT_SWATCHES
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.ha.EntityMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** A light's colour for a hue swatch, as the bulb would show it (full saturation, a touch soft). */
fun hueColor(h: Int): Color = Color.hsv(h.toFloat(), 0.78f, 1f)

/** Approximate white of a colour temperature, for the strip: warm cream to cool blue-white (no orange). */
private val WARM = Color(0xFFFFE3B3)
private val NEUTRAL = Color(0xFFFFF8EE)
private val COOL = Color(0xFFD8E7FF)

/**
 * Long press on a lamp tile (B8): brightness, colour swatches and a white strip, only what the
 * light supports (supported_color_modes, [cloud.baes.ultrabar.core.LightCaps]). Over the page like the
 * volume dials. Opening it sends nothing; Done (or another page, or the screensaver) closes it.
 * The knob moves this light's brightness while it shows.
 */
@Composable
fun LightPopup(i: Int, e: EntityMap, ui: UiState, c: Controller, modifier: Modifier) {
    val p = LocalPalette.current
    val lamp = E.LAMPS[i]
    val st = e[lamp.light]
    val caps = c.lightCaps(i)
    val bri = c.lightBrightnessPct(i)
    val on = st?.isOn == true || (ui.lightEdit.brightnessPct ?: 0) > 0
    val hue = ui.lightEdit.hue ?: if (ui.lightEdit.kelvin == null && st?.attrString("color_mode") in setOf("hs", "xy", "rgb", "rgbw", "rgbww"))
        st?.attrDoubleList("hs_color")?.firstOrNull()?.roundToInt() else null
    val kelvin = ui.lightEdit.kelvin ?: if (ui.lightEdit.hue == null && st?.attrString("color_mode") == "color_temp")
        st.attrDouble("color_temp_kelvin")?.toInt() else null

    Row(
        modifier.clip(Round12).frost(p.glassHi).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The light itself, in the same tile style as the page, plus Done.
        Column(Modifier.width(168.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(lamp.name, Modifier.fillMaxWidth().weight(1f),
                sub = when { st == null || st.isUnavailable -> "unavailable"; !on -> "off"; bri != null && caps.brightness -> "$bri%"; else -> "on" },
                look = if (on) ChipLook.LIT else ChipLook.PLAIN, icon = BarIcons.lamp[lamp.name])
            CenterBox(Modifier.fillMaxWidth().height(48.dp).clip(Round10).background(p.accent).tap { c.closeLight() }) {
                Txt("Done", T.headline(18.sp), p.onAccent)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!caps.any) {
                CenterBox(Modifier.fillMaxSize()) { Txt("${lamp.name} is on/off only: tap its tile", T.label(18.sp), p.mute) }
            }
            if (caps.brightness) ControlRow("Brightness", "${bri ?: 0}%") {
                BarSlider(
                    value = (bri ?: 0) / 100f,
                    track = Brush.horizontalGradient(listOf(p.glassHi, p.glassHi)),
                    fill = p.lightOn,
                    modifier = Modifier.fillMaxSize(),
                ) { c.setLightBrightness((it * 100).roundToInt().coerceAtLeast(1)) }
            }
            if (caps.color) ControlRow("Colour", null) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LIGHT_SWATCHES.forEach { (h, _) ->
                        val sel = hue != null && hueDistance(hue, h) <= 12
                        Box(Modifier.weight(1f).fillMaxHeight().clip(Round10).background(hueColor(h))
                            .then(if (sel) Modifier.border(3.dp, p.ink, Round10) else Modifier)
                            .tap { c.setLightHue(h) })
                    }
                }
            }
            if (caps.temp) ControlRow("White", kelvin?.let { "${(it / 100) * 100} K" }) {
                val span = (caps.maxK - caps.minK).toFloat()
                BarSlider(
                    value = kelvin?.let { ((it - caps.minK) / span).coerceIn(0f, 1f) },
                    track = Brush.horizontalGradient(listOf(WARM, NEUTRAL, COOL)),
                    fill = null,
                    modifier = Modifier.fillMaxSize(),
                ) { c.setLightKelvin((caps.minK + it * span).roundToInt()) }
            }
        }
    }
}

private fun hueDistance(a: Int, b: Int): Int = abs(a - b).let { minOf(it, 360 - it) }

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ControlRow(label: String, value: String?, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(112.dp)) {
            Txt(label, T.label(18.sp), p.ink)
            if (value != null) Txt(value, T.reading(16.sp), p.mute)
        }
        Box(Modifier.weight(1f).fillMaxHeight()) { content() }
    }
}

/**
 * A big touch slider: press anywhere on it to jump, drag to move. Only reacts to a fresh press
 * on itself, so the long press that opened the popup can never move it. [value] null = no
 * thumb (the light is not in that mode). [fill] paints the part left of the thumb.
 */
@Composable
fun BarSlider(value: Float?, track: Brush, fill: Color?, modifier: Modifier, onChange: (Float) -> Unit) {
    val p = LocalPalette.current
    val change = rememberUpdatedState(onChange)
    BoxWithConstraints(
        modifier.clip(Round10).background(track).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun frac(x: Float) = (x / size.width).coerceIn(0f, 1f)
                down.consume()
                change.value(frac(down.position.x))
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    ch.consume()
                    change.value(frac(ch.position.x))
                }
            }
        },
    ) {
        val v = value?.coerceIn(0f, 1f)
        if (fill != null && v != null) Box(Modifier.fillMaxHeight().fillMaxWidth(v).background(fill))
        if (v != null) {
            val w = 8.dp
            Box(Modifier.offset(x = (maxWidth - w) * v).width(w).fillMaxHeight().padding(vertical = 4.dp)
                .clip(RoundedCornerShape(4.dp)).background(p.ink).border(2.dp, p.well, RoundedCornerShape(4.dp)))
        }
    }
}
