package cloud.baes.ultrabar.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val Round10 = RoundedCornerShape(10.dp)
val Round12 = RoundedCornerShape(12.dp)
val Round14 = RoundedCornerShape(14.dp)
val Round16 = RoundedCornerShape(16.dp)

@Composable
fun Txt(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1, minSize: TextUnit? = null) {
    // With [minSize] the text shrinks in steps (down to minSize) before it ellipsises.
    val auto = minSize?.let { TextAutoSize.StepBased(minFontSize = it, maxFontSize = style.fontSize, stepSize = 1.sp) }
    BasicText(text, modifier, style.copy(color = color), maxLines = maxLines, overflow = TextOverflow.Ellipsis, autoSize = auto)
}

/** Plain click with no ripple (the bar's touch is slow; a ripple only adds lag). */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    this.clickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick,
    )
}

enum class ChipLook { PLAIN, SELECTED, LIT, ACCENT, WARN, OFF, HARBOUR }

/** Label sizes for the sofa, about 1 m away (Bae, 2026-12-11: bigger, tiles may go non-square). */
object Sz {
    val title = 22.sp
    val titleMin = 16.sp
    val sub = 15.sp
    val icon = 28.dp
    /** The tile glyph's opacity: present, never louder than the words. */
    const val GLYPH_ALPHA = 0.16f
}

/** Tap with no ripple, plus an optional long press (light popups). */
fun Modifier.tapOrHold(enabled: Boolean = true, onClick: () -> Unit, onLongClick: (() -> Unit)?): Modifier =
    if (onLongClick == null) tap(enabled, onClick)
    else composed {
        this.combinedClickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled,
            onClick = onClick, onLongClick = onLongClick,
        )
    }

/**
 * The tile glyph (B8): one big icon, about the tile's height, bleeding off the top-right corner
 * (Bae, 2026-12-11: top right, clear of the words) at low opacity, with the words over it bottom-left. Same on every tile, so the bar reads
 * as one set. Call inside a clipped Box.
 */
@Composable
fun BoxScope.TileGlyph(icon: ImageVector, tint: Color, scale: Float = 1.05f) {
    BoxWithConstraints(Modifier.matchParentSize()) {
        val s = (maxHeight * scale).coerceIn(56.dp, 150.dp)
        Icon(
            icon, null,
            Modifier.align(Alignment.TopEnd).offset(x = s * 0.16f, y = -s * 0.2f).size(s),
            tint = tint.copy(alpha = Sz.GLYPH_ALPHA),
        )
    }
}

/**
 * The bar's tile, in the Astrion remote / phone widget grammar (v1.2.0): a flat `surface` card
 * with no outline (design system: cards are separated by colour step, not borders), a round
 * icon disc top-left that carries the state (yellow = a light that is on, accent = on/joined,
 * blush = off/destructive), the name bottom-left and one short state line under it. No level
 * bars: Bae disliked the slider look, so brightness and volume are words ("60%", "vol 26").
 */
@Composable
fun Chip(
    title: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    look: ChipLook = ChipLook.PLAIN,
    titleSize: Int = 20,
    enabled: Boolean = true,
    outlined: Boolean = false,
    icon: ImageVector? = null,
    /** Optional short right-justified badge/hint in the top-right corner (e.g. "hold · library"). */
    topRightHint: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val style = chipStyle(look, p)
    val box = modifier
        .clip(Round12)
        .background(style.bg)
        .then(if (outlined) Modifier.border(2.dp, p.ink, Round12) else Modifier)
        .alpha(if (enabled) 1f else 0.45f)
        .then(if (onClick != null) Modifier.tapOrHold(enabled, onClick, onLongClick) else Modifier)
    val titleStyle = T.label(titleSize.sp, FontWeight.Bold)
    val minTitle = if (titleSize.sp < 14.sp) titleSize.sp else 14.sp
    BoxWithConstraints(box) {
        val compact = maxHeight < 100.dp
        // Bigger discs and icons (Bae, 2026-12-18: "light icons bigger and more visible").
        val discSize = if (compact) 34.dp else 46.dp
        val iconSize = if (compact) 21.dp else 28.dp
        val pad = if (compact) 8.dp else 11.dp
        if (icon != null || topRightHint != null) {
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = pad, end = pad, top = pad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (icon != null) {
                    Box(
                        Modifier.size(discSize).clip(CircleShape).background(style.discBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, Modifier.size(iconSize), tint = style.discFg)
                    }
                } else {
                    Spacer(Modifier.size(1.dp))
                }
                if (topRightHint != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(style.hintBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Txt(topRightHint, T.label(11.sp), style.subFg)
                    }
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = pad + 1.dp, end = pad, bottom = pad),
        ) {
            Txt(title, titleStyle, style.fg, minSize = minTitle)
            if (sub != null) Txt(sub, T.body(15.sp).copy(fontWeight = FontWeight.SemiBold), style.subFg, minSize = 12.sp)
        }
    }
}

private data class ChipVisual(
    val bg: Color,
    val fg: Color,
    val subFg: Color,
    val discBg: Color,
    val discFg: Color,
    val hintBg: Color,
)

private fun chipStyle(look: ChipLook, p: Palette): ChipVisual = when (look) {
    ChipLook.PLAIN -> ChipVisual(
        bg = p.surface, fg = p.ink, subFg = p.mute,
        discBg = p.raised, discFg = p.ink, hintBg = p.raised,
    )
    // On / joined: the Gunmetal "selected" fill (design system: selected marks the chosen thing).
    ChipLook.SELECTED, ChipLook.ACCENT -> ChipVisual(
        bg = p.selected, fg = p.onSelected, subFg = p.onSelected.copy(alpha = 0.82f),
        discBg = p.onSelected.copy(alpha = 0.18f), discFg = p.onSelected, hintBg = p.onSelected.copy(alpha = 0.16f),
    )
    // A light that is on: same card, the disc turns yellow (Astrion floorplan / widget lights pill).
    ChipLook.LIT -> ChipVisual(
        bg = p.surface, fg = p.ink, subFg = if (p.night) p.lightOn else p.ink,
        discBg = p.lightOn, discFg = p.onLightOn, hintBg = p.raised,
    )
    ChipLook.WARN -> ChipVisual(
        bg = p.blush, fg = p.onBlush, subFg = p.onBlush.copy(alpha = 0.82f),
        discBg = p.onBlush, discFg = p.blush, hintBg = p.onBlush.copy(alpha = 0.16f),
    )
    // A way somewhere else (Library): Coat of Arms harbour fill, so it never reads as a joined room.
    ChipLook.HARBOUR -> ChipVisual(
        bg = p.harbour, fg = p.onAccent, subFg = p.onAccent.copy(alpha = 0.82f),
        discBg = p.onAccent.copy(alpha = 0.18f), discFg = p.onAccent, hintBg = p.onAccent.copy(alpha = 0.16f),
    )
    // Destructive ("All off", "TV off"): plain card, blush disc, rose name.
    ChipLook.OFF -> ChipVisual(
        bg = p.surface, fg = p.rose, subFg = p.mute,
        discBg = p.blush, discFg = p.onBlush, hintBg = p.raised,
    )
}

/** Fill, text and second-line colours for a chip look (kept for compatibility). */
fun chipColors(look: ChipLook, p: Palette): Triple<Color, Color, Color> =
    chipStyle(look, p).let { Triple(it.bg, it.fg, it.subFg) }

/** Small uppercase section label with a faint rule to the right (Astrion: SCENES, MODE, BLINDS). */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, rule: Boolean = true) {
    val p = LocalPalette.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt(text.uppercase(), T.eyebrow(), p.mute)
        if (rule) Box(Modifier.weight(1f).height(1.dp).background(p.line.copy(alpha = 0.6f)))
    }
}

/**
 * Astrion's segmented control: a recessed track (`raised` by day, `bg` at night) holding equal
 * segments, the chosen one filled `selected`. [labels] pairs a label with an optional icon.
 */
@Composable
fun Segmented(
    labels: List<Pair<String, ImageVector?>>,
    selected: Int?,
    modifier: Modifier = Modifier,
    textSize: TextUnit = 16.sp,
    onPick: (Int) -> Unit,
) {
    val p = LocalPalette.current
    val track = if (p.night) p.bg else p.raised
    Row(
        modifier.clip(Round10).background(track).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        labels.forEachIndexed { i, (label, icon) ->
            val on = i == selected
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                    .background(if (on) p.selected else Color.Transparent)
                    .tap { onPick(i) }
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    Icon(icon, null, Modifier.size(20.dp), tint = if (on) p.onSelected else p.ink)
                    Spacer(Modifier.width(6.dp))
                }
                Txt(label, T.label(textSize, if (on) FontWeight.ExtraBold else FontWeight.SemiBold), if (on) p.onSelected else p.ink, minSize = 12.sp)
            }
        }
    }
}

/** A card that holds a page. */
@Composable
fun Panel(modifier: Modifier = Modifier, color: Color = LocalPalette.current.glass, padding: Dp = 10.dp, content: @Composable () -> Unit) {
    Box(modifier.clip(Round12).background(color).padding(padding)) { content() }
}

/**
 * Press and keep pressing for [holdMs] to fire; letting go early cancels. The only way the
 * front door is unlocked from the bar.
 */
@Composable
fun HoldButton(
    title: String,
    sub: String,
    holdMs: Long,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onHeld: () -> Unit,
) {
    val p = LocalPalette.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val fire = rememberUpdatedState(onHeld)
    Box(
        modifier
            .clip(Round12)
            .background(p.surface)
            .pointerInput(holdMs) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(holdMs.toInt(), easing = LinearEasing))
                        fire.value()
                    }
                    waitForUpOrCancellation()
                    job.cancel()
                    scope.launch { progress.animateTo(0f, tween(150)) }
                }
            },
    ) {
        // Blush fill grows with the hold (design system: blush is the warm attention note).
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).background(p.blush.copy(alpha = 0.5f)))
        if (icon != null) {
            Box(
                Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp)
                    .size(36.dp).clip(CircleShape).background(p.raised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(19.dp), tint = p.mute)
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 11.dp, end = 10.dp, bottom = 10.dp)) {
            Txt(title, T.label(20.sp, FontWeight.Bold), p.ink, minSize = 14.sp)
            Txt(sub, T.body(13.sp), p.mute, minSize = 11.sp)
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 10.dp, modifier: Modifier = Modifier) {
    Box(modifier.padding(2.dp).clip(RoundedCornerShape(50)).background(color).padding(size / 2))
}

@Composable
fun CenterBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) { content() }
}
