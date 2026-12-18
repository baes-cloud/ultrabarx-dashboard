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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.text.font.FontWeight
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
    Triple("Candle", 2200, Color(0xFFF6D88E)), // warm yellow, not peach (no orange in Sea glass)
    Triple("Warm", 2700, Color(0xFFFBE0B4)),
    Triple("Soft", 3500, Color(0xFFFFF2DD)),
    Triple("Day", 5000, Color(0xFFE1EEFF)),
)
private val LightPill = RoundedCornerShape(50)

/**
 * Long press on a lamp tile: the light's own card, in the Astrion remote's light sheet style
 * (v1.2.0; Bae didn't like the wide horizontal slider). Left: a tall rounded brightness bar that
 * fills yellow from the bottom (drag or tap anywhere on it), with faint quarter marks. Then the
 * name, the level in big Manrope Light and a "Turn off" pill with a light dot. Right: colour
 * discs and white presets, only what the light supports ([cloud.baes.ultrabar.core.LightCaps]).
 * Opening it sends nothing; the round X (or a left-edge swipe, another page, knob hold or the
 * screensaver) closes it. While it shows the knob moves this light's brightness and pushing it
 * toggles the lamp.
 */
@Composable
fun LightPopup(i: Int, e: EntityMap, ui: UiState, c: Controller, modifier: Modifier) {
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
    val colourName = hue?.let { h -> LIGHT_SWATCHES.firstOrNull { (sh, _) -> hueDistance(h, sh) <= 12 }?.second }

    Row(
        modifier
            .clip(Round16)
            .background(p.surface)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (caps.brightness) {
            BrightnessBar(
                value = if (on) (bri ?: 0) / 100f else 0f,
                modifier = Modifier.width(92.dp).fillMaxHeight(),
            ) { c.setLightBrightness((it * 100).roundToInt().coerceAtLeast(1)) }
        }
        Column(Modifier.width(196.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Txt(lamp.name, T.headline(20.sp), p.ink)
                Txt(when {
                    unavailable -> "Unavailable"
                    !caps.any -> "On and off only"
                    else -> listOfNotNull(colourName, kelvin?.let { "${(it / 100) * 100} K" }).joinToString(" · ").ifEmpty { if (on) "On" else "Off" }
                }, T.body(13.sp).copy(fontWeight = FontWeight.Medium), p.mute)
            }
            if (caps.brightness) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Txt(if (on) "${bri ?: 0}" else "0", T.bigLight(60.sp), p.ink)
                    Spacer(Modifier.width(4.dp))
                    Txt("%", T.bigLight(24.sp), p.mute, Modifier.padding(bottom = 6.dp))
                }
            } else {
                Txt(if (on) "On" else "Off", T.bigLight(52.sp), p.ink)
            }
            Row(
                Modifier.fillMaxWidth().height(46.dp).clip(LightPill).background(p.raised).tap { c.toggleLamp(i) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(if (on) p.lightOn else p.mute.copy(alpha = 0.5f)))
                Spacer(Modifier.width(10.dp))
                Txt(if (on) "Turn off" else "Turn on", T.label(16.sp, FontWeight.Bold), p.ink)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Eyebrow(if (caps.color) "Colour" else if (caps.temp) "White" else "Light", Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(p.raised).tap { c.closeLight() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, "Close", Modifier.size(20.dp), tint = p.ink) }
            }
            if (!caps.color && !caps.temp) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    Txt(if (caps.brightness) "Brightness only. The knob turns it too." else "${lamp.name} is on/off only: tap its tile", T.label(16.sp), p.mute, maxLines = 2)
                }
            }
            if (caps.color) {
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LIGHT_SWATCHES.forEach { (h, _) ->
                        val sel = hue != null && hueDistance(hue, h) <= 12
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .then(if (sel) Modifier.border(2.5.dp, p.ink, CircleShape).padding(4.dp).clip(CircleShape) else Modifier)
                                .background(hueColor(h))
                                .tap { c.setLightHue(h) },
                        )
                    }
                }
            }
            if (caps.temp) {
                if (caps.color) Eyebrow("White")
                val closest = kelvin?.let { k -> WARM_PRESETS.minByOrNull { abs(it.second - k) }?.second }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WARM_PRESETS.forEach { (name, k, dot) ->
                        val targetK = k.coerceIn(caps.minK, caps.maxK)
                        val sel = closest == k
                        Row(
                            Modifier.weight(1f).height(44.dp).clip(LightPill)
                                .background(if (sel) p.selected else p.raised)
                                .tap { c.setLightKelvin(targetK) }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
                            androidx.compose.foundation.layout.Spacer(Modifier.width(7.dp))
                            Txt(name, T.label(15.sp, FontWeight.Bold), if (sel) p.onSelected else p.ink, minSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The Astrion light sheet's brightness bar: a tall rounded well, filled `lights-on` yellow from
 * the bottom, three faint quarter marks. Press anywhere to jump, drag up and down to move. Only
 * reacts to a fresh press on itself, so the long press that opened the popup can never move it.
 */
@Composable
fun BrightnessBar(value: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    val p = LocalPalette.current
    val change = rememberUpdatedState(onChange)
    val well = if (p.night) p.bg else p.raised
    BoxWithConstraints(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(well)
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
        val v = value.coerceIn(0f, 1f)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(v).background(p.lightOn))
        listOf(0.25f, 0.5f, 0.75f).forEach { q ->
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = maxHeight * (1f - q))
                    .fillMaxWidth(0.62f).height(1.dp)
                    .background(if (v >= q) p.onLightOn.copy(alpha = 0.18f) else p.ink.copy(alpha = 0.16f)),
            )
        }
    }
}

private fun hueDistance(a: Int, b: Int): Int = abs(a - b).let { minOf(it, 360 - it) }

