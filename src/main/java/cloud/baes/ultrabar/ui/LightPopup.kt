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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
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

/** A light's colour for a hue swatch, slightly toned to sit softly inside smoked glass. */
fun hueColor(h: Int): Color = Color.hsv(h.toFloat(), 0.72f, 0.96f)

/** Approximate white of a colour temperature, for the strip: warm cream to cool blue-white (no orange). */
private val WARM_PRESETS = listOf(
    Triple("Candle", 2200, Color(0xFFF7C686)),
    Triple("Warm", 2700, Color(0xFFFBE0B4)),
    Triple("Soft", 3500, Color(0xFFFFF2DD)),
    Triple("Day", 5000, Color(0xFFE1EEFF)),
)
private val TRACK_DARK = Color(0xFF161B1F)
private val THUMB_CORE = Color(0xFF161A1C)
private val KELVIN_INK = Color(0xFF121E24)
private val LightPill = RoundedCornerShape(50)

/**
 * Long press on a lamp tile (B8, upgraded to smoked frosted glass in B14): brightness, colour
 * swatches and a white strip, only what the light supports ([cloud.baes.ultrabar.core.LightCaps]).
 * Tapping the lamp tile on the left toggles it on/off without leaving the popup. Opening it sends
 * nothing; Done (or another page, or knob hold, or the screensaver) closes it. The knob moves this
 * light's brightness and pushing it toggles the lamp while it shows.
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
    val colourName = hue?.let { h -> LIGHT_SWATCHES.firstOrNull { (sh, _) -> hueDistance(h, sh) <= 12 }?.second }

    Row(
        modifier
            .clip(Round16)
            .background(Color(0xFF20272C))
            .border(1.dp, p.line, Round16)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The light itself, tappable to turn on/off inside the popup, plus pill Done below.
        Column(Modifier.width(164.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(
                lamp.name,
                Modifier.fillMaxWidth().weight(1f),
                sub = when {
                    st == null || st.isUnavailable -> "unavailable"
                    !on -> "off · tap on"
                    bri != null && caps.brightness -> "$bri% · tap off"
                    else -> "on · tap off"
                },
                look = if (on) ChipLook.LIT else ChipLook.PLAIN,
                icon = BarIcons.lamp[lamp.name],
                onClick = { c.toggleLamp(i) },
            )
            CenterBox(Modifier.fillMaxWidth().height(46.dp).clip(LightPill).background(p.accent).tap { c.closeLight() }) {
                Txt("Done", T.headline(17.sp), p.onAccent)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!caps.any) {
                CenterBox(Modifier.fillMaxSize()) { Txt("${lamp.name} is on/off only: tap its tile", T.label(18.sp), p.mute) }
            }
            if (caps.brightness) ControlRow("Brightness", "${bri ?: 0}%", valueColor = p.lightOn) {
                BarSlider(
                    value = (bri ?: 0) / 100f,
                    track = Brush.horizontalGradient(listOf(TRACK_DARK, TRACK_DARK)),
                    fill = p.lightOn,
                    trackBorder = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxSize(),
                ) { c.setLightBrightness((it * 100).roundToInt().coerceAtLeast(1)) }
            }
            if (caps.color) ControlRow("Colour", colourName, valueColor = p.mute) {
                // Astrion circular colour swatch discs with white outer ring + centered check.
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIGHT_SWATCHES.forEach { (h, _) ->
                        val sel = hue != null && hueDistance(hue, h) <= 12
                        val base = hueColor(h)
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .then(if (sel) Modifier.border(2.5.dp, p.ink, CircleShape).padding(3.dp).clip(CircleShape) else Modifier)
                                .background(base)
                                .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f), 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.14f)))
                                .tap { c.setLightHue(h) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (sel) {
                                Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xD9161A1C)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = p.ink)
                                }
                            }
                        }
                    }
                }
            }
            if (caps.temp) ControlRow("White", kelvin?.let { "${(it / 100) * 100} K" }, valueColor = p.mute) {
                // Astrion 4 warmth preset pills (Candle / Warm / Soft / Day) with colour-temp dots.
                val closest = kelvin?.let { k -> WARM_PRESETS.minByOrNull { abs(it.second - k) }?.second }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WARM_PRESETS.forEach { (name, k, dot) ->
                        val targetK = k.coerceIn(caps.minK, caps.maxK)
                        val sel = closest == k
                        Row(
                            Modifier.weight(1f).fillMaxHeight().clip(LightPill)
                                .background(if (sel) p.selected else p.raised)
                                .tap { c.setLightKelvin(targetK) }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
                            androidx.compose.foundation.layout.Spacer(Modifier.width(7.dp))
                            Txt(name, T.label(15.sp), if (sel) p.onSelected else p.ink, minSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun hueDistance(a: Int, b: Int): Int = abs(a - b).let { minOf(it, 360 - it) }

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ControlRow(
    label: String,
    value: String?,
    valueColor: Color = LocalPalette.current.mute,
    content: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(114.dp)) {
            Txt(label, T.label(18.sp), p.ink)
            if (value != null) Txt(value, T.reading(15.sp), valueColor)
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
fun BarSlider(
    value: Float?,
    track: Brush,
    fill: Color?,
    modifier: Modifier,
    trackBorder: Color? = null,
    labels: Triple<String, String, String>? = null,
    onChange: (Float) -> Unit,
) {
    val p = LocalPalette.current
    val change = rememberUpdatedState(onChange)
    BoxWithConstraints(
        modifier
            .clip(LightPill)
            .background(track)
            .then(if (trackBorder != null) Modifier.border(1.dp, trackBorder, LightPill) else Modifier)
            .pointerInput(Unit) {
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
        if (fill != null && v != null) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(v)
                    .background(fill)
                    .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f), 0.55f to Color.Transparent)),
            )
        }
        if (labels != null) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(labels.first, T.label(13.sp), KELVIN_INK)
                Txt(labels.second, T.label(13.sp), KELVIN_INK)
                Txt(labels.third, T.label(13.sp), KELVIN_INK)
            }
        }
        if (v != null) {
            val w = 12.dp
            // High-contrast dark core with crisp #EDF2EF halo (> 12:1 on yellow, white Kelvin and dark track).
            Box(
                Modifier
                    .offset(x = (maxWidth - w) * v)
                    .width(w)
                    .fillMaxHeight()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(THUMB_CORE)
                    .border(2.5.dp, p.ink, RoundedCornerShape(6.dp)),
            )
        }
    }
}
