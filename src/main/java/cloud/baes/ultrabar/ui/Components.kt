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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val Round10 = RoundedCornerShape(10.dp)
val Round12 = RoundedCornerShape(12.dp)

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

enum class ChipLook { PLAIN, SELECTED, LIT, ACCENT, WARN, OFF }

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
 * The bar's basic target: a rounded tile with a big faint glyph ([TileGlyph]), a big title and a
 * small second line bottom-left (the same corner as the mix names). At least 56 dp tall in use,
 * because the touch is "not particularly sensitive". Titles shrink a little (to [Sz.titleMin])
 * before they ellipsise. [onLongClick] = a long press (light tiles open their popup).
 */
@Composable
fun Chip(
    title: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    look: ChipLook = ChipLook.PLAIN,
    titleSize: Int = 22,
    enabled: Boolean = true,
    outlined: Boolean = false,
    icon: ImageVector? = null,
    /** 0..1: a thin level bar along the bottom edge (lamp brightness, B8). */
    level: Float? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val (bg, fg, subFg) = chipColors(look, p)
    val box = modifier
        .clip(Round10)
        .background(bg)
        .then(if (outlined) Modifier.border(3.dp, p.ink, Round10) else Modifier)
        .alpha(if (enabled) 1f else 0.45f)
        .then(if (onClick != null) Modifier.tapOrHold(enabled, onClick, onLongClick) else Modifier)
    val titleStyle = T.label(titleSize.sp)
    val minTitle = if (titleSize.sp < Sz.titleMin) titleSize.sp else Sz.titleMin
    Box(box) {
        if (icon != null) TileGlyph(icon, fg)
        Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 10.dp, bottom = 9.dp)) {
            Txt(title, titleStyle, fg, minSize = minTitle)
            if (sub != null) Txt(sub, T.body(Sz.sub), subFg, minSize = 12.sp)
        }
        if (level != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(level.coerceIn(0f, 1f)).height(5.dp).background(fg.copy(alpha = 0.6f)))
    }
}

/** Fill, text and second-line colours for a chip look. */
fun chipColors(look: ChipLook, p: Palette): Triple<Color, Color, Color> = when (look) {
    // B12: plain tiles are glass over the colour field, no outline.
    ChipLook.PLAIN -> Triple(p.glass, p.ink, p.mute)
    ChipLook.SELECTED -> Triple(p.accent, p.onAccent, p.onAccent.copy(alpha = 0.8f))
    ChipLook.LIT -> Triple(p.lightOn, p.onLightOn, p.onLightOn.copy(alpha = 0.72f))
    // Mist is a fill only: dark text on it by day and by night.
    ChipLook.ACCENT -> Triple(p.mist, Color(0xFF121E24), Color(0xFF33444A))
    // Something to act on (an unlocked door): the blush warning fill, as on the alert cards.
    ChipLook.WARN -> Triple(p.blush, p.onBlush, p.onBlush.copy(alpha = 0.8f))
    // "All off" (Bae, 2026-12-11): a deep rose, so the one destructive tile stands apart (B12: deep rose glass).
    ChipLook.OFF -> Triple(p.offFill, p.rose, p.rose.copy(alpha = 0.8f))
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
            .clip(Round10)
            .background(p.glass)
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
        // Deep Sea-glass crimson fill keeps #EDF2EF ink above 8:1 AAA throughout the hold.
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).background(Color(0xFF8E1F31)))
        if (icon != null) TileGlyph(icon, p.ink)
        Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 10.dp, bottom = 9.dp)) {
            Txt(title, T.label(Sz.title), p.ink, minSize = Sz.titleMin)
            Txt(sub, T.body(Sz.sub), p.mute, minSize = 12.sp)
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
