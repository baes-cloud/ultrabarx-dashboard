package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The shared parts of the 2026-12-18 redo. Every page is drawn on one
 * 1424 x 280 canvas (1 dp = 1 px): [at] puts a thing at its spot on the grid.
 */

/** Segments, art and posters. */
val Round8 = RoundedCornerShape(8.dp)
val Round10 = RoundedCornerShape(10.dp)
/** Keys, tracks and covers. */
val Round12 = RoundedCornerShape(12.dp)
val Round14 = RoundedCornerShape(14.dp)
/** Panels. */
val Round16 = RoundedCornerShape(16.dp)
val RoundPill = RoundedCornerShape(50)

/** Place on the canvas: left, top, width, height. */
fun Modifier.at(x: Int, y: Int, w: Int, h: Int): Modifier = absoluteOffset(x.dp, y.dp).size(w.dp, h.dp)

/** Place by the top-left corner, as big as it needs. */
fun Modifier.at(x: Int, y: Int): Modifier = absoluteOffset(x.dp, y.dp)

@Composable
fun Txt(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1, minSize: TextUnit? = null) {
    // With [minSize] the text shrinks in steps (down to minSize) before it ellipsises.
    val auto = minSize?.let { TextAutoSize.StepBased(minFontSize = it, maxFontSize = style.fontSize, stepSize = 1.sp) }
    BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis, autoSize = auto)
}

/** No ripple (the bar's touch is slow; a ripple only adds lag): the fill just darkens while pressed. */
private fun Modifier.pressShade(source: MutableInteractionSource): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    drawWithContent { drawContent(); if (pressed) drawRect(Color.Black.copy(alpha = 0.10f)) }
}

/** Plain click. Clip first, so the pressed shade keeps the shape. */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    pressShade(source).clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
}

/** Tap, plus an optional long press (light popups, zone volumes). */
fun Modifier.tapOrHold(enabled: Boolean = true, onClick: () -> Unit, onLongClick: (() -> Unit)?): Modifier =
    if (onLongClick == null) tap(enabled, onClick)
    else composed {
        val source = remember { MutableInteractionSource() }
        pressShade(source).combinedClickable(
            interactionSource = source, indication = null, enabled = enabled, onClick = onClick, onLongClick = onLongClick,
        )
    }

/**
 * Makes a filled shape look dug out of what it sits in: shaded under its top and left lip, lit along
 * the bottom edge. [shade] and [lip] are the darkest and lightest it goes, [depth] how far the shade reaches.
 */
fun Modifier.dugOut(shape: Shape, shade: Color, lip: Color, depth: Dp): Modifier = this
    .drawWithContent {
        val d = depth.toPx()
        val soft = shade.copy(alpha = shade.alpha * 0.28f)
        drawRect(Brush.verticalGradient(0f to shade, 0.45f to soft, 1f to Color.Transparent, startY = 0f, endY = d))
        drawRect(Brush.horizontalGradient(0f to shade.copy(alpha = shade.alpha * 0.6f), 1f to Color.Transparent, startX = 0f, endX = d * 0.7f))
        drawContent()
    }
    .border(1.dp, Brush.verticalGradient(0f to shade, 0.5f to shade.copy(alpha = shade.alpha * 0.5f), 1f to lip), shape)

/** A recess: in a panel, or ([ground]) straight in the page. */
fun Modifier.well(p: Palette, shape: RoundedCornerShape = Round12, ground: Boolean = false): Modifier =
    clip(shape).background(if (ground) p.wellGround else p.wellPanel).dugOut(
        shape,
        Color(0xFF0B1418).copy(alpha = if (p.night) 0.55f else 0.22f),
        Color.White.copy(alpha = if (p.night) 0.07f else 0.55f),
        5.dp,
    )

/** The open tab's fill, pressed in. */
fun Modifier.navDug(p: Palette, shape: Shape): Modifier = clip(shape).background(p.nav).dugOut(
    shape, Color(0xFF0B1418).copy(alpha = if (p.night) 0.34f else 0.40f), Color.White.copy(alpha = 0.12f), 6.dp,
)

/** A panel on the page. */
@Composable
fun Plate(modifier: Modifier) = Box(modifier.clip(Round16).background(LocalPalette.current.surface))

/** A section title: small spaced capitals, no rule (space does that job). */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color? = null) =
    Txt(text.uppercase(), T.section(), color ?: LocalPalette.current.mute, modifier)

@Composable
fun BarIcon(icon: ImageVector, size: Int, tint: Color, modifier: Modifier = Modifier, label: String? = null) =
    Icon(icon, label, modifier.size(size.dp), tint = tint)

@Composable
fun MicGlyph(color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) = Icon(BarIcons.mic, null, modifier.size(size), tint = color)

/** Icon and word, centred, for anything 48 high. */
@Composable
fun IconLabel(label: String, icon: ImageVector?, modifier: Modifier = Modifier, fg: Color = LocalPalette.current.ink, iconTint: Color = fg, chosen: Boolean = false) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) BarIcon(icon, 18, iconTint)
        Txt(label, T.name(chosen), fg, minSize = 12.sp)
    }
}

/** A round 48 button. [on] = its panel is open. */
@Composable
fun RoundKey(icon: ImageVector, modifier: Modifier = Modifier, label: String? = null, on: Boolean = false, primary: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier.size(48.dp).clip(CircleShape).background(when { primary -> p.accent; on -> p.on; else -> p.raised }).tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { BarIcon(icon, if (primary) 22 else 20, when { primary -> p.onAccent; on -> p.onInk; else -> p.ink }, label = label) }
}

/** A pill with an optional icon: Library, Search, Turn off, filter chips. */
@Composable
fun PillKey(label: String, icon: ImageVector? = null, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.clip(RoundPill).background(if (on) p.on else p.raised).tap(onClick = onClick).padding(horizontal = if (icon != null) 10.dp else 16.dp), contentAlignment = Alignment.Center) {
        IconLabel(label, icon, fg = if (on) p.onInk else p.ink, chosen = on)
    }
}

/** A button dug into what it sits on. */
@Composable
fun WellKey(label: String, icon: ImageVector?, modifier: Modifier, ground: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.well(p, Round12, ground).tap(onClick = onClick), contentAlignment = Alignment.Center) { IconLabel(label, icon) }
}

/** One part of a track: filled [Palette.on] when chosen. */
@Composable
fun RowScope.Segment(on: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, weight: Float = 1f, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.weight(weight).fillMaxHeight().clip(Round8).background(if (on) p.on else Color.Transparent)
            .tapOrHold(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The track itself: a well with 4 of padding. */
@Composable
fun Track(modifier: Modifier, ground: Boolean = false, content: @Composable RowScope.() -> Unit) =
    Row(modifier.well(LocalPalette.current, Round12, ground).padding(4.dp), content = content)

/** Pick one: [labels] pairs a word with an optional icon. */
@Composable
fun Segmented(
    labels: List<Pair<String, ImageVector?>>,
    selected: Int?,
    modifier: Modifier = Modifier,
    ground: Boolean = false,
    weights: List<Float>? = null,
    onPick: (Int) -> Unit,
) {
    val p = LocalPalette.current
    Track(modifier, ground) {
        labels.forEachIndexed { i, (label, icon) ->
            val on = i == selected
            Segment(on, { onPick(i) }, weight = weights?.getOrNull(i) ?: 1f) {
                IconLabel(label, icon, fg = if (on) p.onInk else p.ink, iconTint = if (on) p.onIcon else p.mute, chosen = on)
            }
        }
    }
}

/**
 * A lamp, a room or a speaker: a round icon over its name. The icon's colour is the state (Bae:
 * no words for it): [lit] = the lamp's colour, null = off. [ground] = its own fill, or null for a
 * well in a panel. [gone] (unavailable) fades it.
 */
@Composable
fun DiscKey(
    name: String,
    icon: ImageVector?,
    lit: Color?,
    modifier: Modifier,
    ground: Color? = null,
    gone: Boolean = false,
    strong: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        (if (ground != null) modifier.clip(Round12).background(ground) else modifier.well(p)).tapOrHold(onClick = onClick, onLongClick = onLongClick)
            .alpha(if (gone) 0.45f else 1f),
    ) {
        // Night: the colour glows on a tint of itself. Day: solid colour under a dark icon, or a pale light would vanish.
        val disc = when {
            lit != null -> if (p.night) lit.copy(alpha = 0.24f) else lit
            p.night -> Color.White.copy(alpha = if (strong) 0.09f else 0.055f)
            else -> Color.White.copy(alpha = 0.75f)
        }
        val fg = when { lit != null -> if (p.night) lit else p.ink; strong -> p.ink; else -> p.mute }
        Box(Modifier.align(Alignment.Center).absoluteOffset(y = (-14).dp).size(60.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
            if (icon != null) BarIcon(icon, 31, fg)
        }
        Txt(name, T.name(), if (lit != null || strong) p.ink else p.mute, Modifier.align(Alignment.BottomCenter).padding(start = 4.dp, end = 4.dp, bottom = 13.dp), minSize = 13.sp)
    }
}

@Composable
fun CenterBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) { content() }
}
