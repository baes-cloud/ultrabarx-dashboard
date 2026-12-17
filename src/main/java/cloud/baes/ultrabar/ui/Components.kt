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
 * The bar's primary Bæo tile: crisp opaque mineral-graphite card (`Round14`), a clean circular
 * icon disc top-left (retiring clipped watermark glyphs), an optional right-justified hint in the
 * top-right corner so entity names always align on the same baseline, and an optional bottom level bar.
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
    /** 0..1: a thin level bar along the bottom edge (lamp brightness / speaker volume). */
    level: Float? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val style = chipStyle(look, p)
    val box = modifier
        .clip(Round14)
        .background(style.bg)
        .then(
            when {
                outlined -> Modifier.border(2.dp, p.ink, Round14)
                style.border != null -> Modifier.border(1.dp, style.border, Round14)
                else -> Modifier
            },
        )
        .alpha(if (enabled) 1f else 0.45f)
        .then(if (onClick != null) Modifier.tapOrHold(enabled, onClick, onLongClick) else Modifier)
    val titleStyle = T.label(titleSize.sp)
    val minTitle = if (titleSize.sp < 14.sp) titleSize.sp else 14.sp
    BoxWithConstraints(box) {
        val compact = maxHeight < 100.dp
        val discSize = if (compact) 26.dp else 34.dp
        val iconSize = if (compact) 15.dp else 19.dp
        val topPad = if (compact) 7.dp else 10.dp
        val bottomPad = when {
            level != null && compact -> 10.dp
            level != null -> 12.dp
            compact -> 7.dp
            else -> 10.dp
        }
        if (icon != null || topRightHint != null) {
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = topPad),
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
                            .background(p.raised.copy(alpha = 0.85f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Txt(topRightHint, T.label(11.sp), p.mute)
                    }
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 11.dp, end = 10.dp, bottom = bottomPad),
        ) {
            Txt(title, titleStyle, style.fg, minSize = minTitle)
            if (sub != null) Txt(sub, T.body(13.sp), style.subFg, minSize = 11.sp)
        }
        if (level != null) {
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 5.dp)
                    .height(if (compact) 3.dp else 4.dp).clip(RoundedCornerShape(2.dp))
                    .background(style.barTrack),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0f, 1f)).background(style.barFill))
            }
        }
    }
}

private data class ChipVisual(
    val bg: Color,
    val border: Color?,
    val fg: Color,
    val subFg: Color,
    val discBg: Color,
    val discFg: Color,
    val barTrack: Color,
    val barFill: Color,
)

private fun chipStyle(look: ChipLook, p: Palette): ChipVisual = when (look) {
    ChipLook.PLAIN -> ChipVisual(
        bg = p.surface, border = null, fg = p.ink, subFg = p.mute,
        discBg = p.raised, discFg = p.mute,
        barTrack = p.raised, barFill = p.accent,
    )
    ChipLook.SELECTED -> ChipVisual(
        bg = Color(0xFF263434), border = p.accent.copy(alpha = 0.45f), fg = p.ink, subFg = p.accent,
        discBg = p.accent, discFg = p.onAccent,
        barTrack = Color(0xFF324442), barFill = p.accent,
    )
    // BÆO HOMO lit-light grammar: warm olive-graphite card + glowing yellow circular disc (never blinding full slab).
    ChipLook.LIT -> ChipVisual(
        bg = Color(0xFF323125), border = p.lightOn.copy(alpha = 0.36f), fg = p.ink, subFg = p.lightOn,
        discBg = p.lightOn, discFg = p.onLightOn,
        barTrack = Color(0xFF423F2E), barFill = p.lightOn,
    )
    // Gunmetal Grey active pill/button (Climate/Blinds active modes).
    ChipLook.ACCENT -> ChipVisual(
        bg = p.selected, border = null, fg = p.onSelected, subFg = p.onSelected.copy(alpha = 0.8f),
        discBg = Color(0x3312201E), discFg = p.onSelected,
        barTrack = Color(0x3312201E), barFill = p.accent,
    )
    ChipLook.WARN -> ChipVisual(
        bg = p.blush, border = null, fg = p.onBlush, subFg = p.onBlush.copy(alpha = 0.82f),
        discBg = p.onBlush, discFg = p.blush,
        barTrack = p.onBlush.copy(alpha = 0.2f), barFill = p.onBlush,
    )
    // Destructive ("All off" / "TV off"): calm dark rose-slate with circular rose disc.
    ChipLook.OFF -> ChipVisual(
        bg = p.offFill, border = Color(0xFF5C303C), fg = p.rose, subFg = p.rose.copy(alpha = 0.8f),
        discBg = Color(0xFF4E2532), discFg = p.bad,
        barTrack = Color(0xFF4E2532), barFill = p.bad,
    )
}

/** Fill, text and second-line colours for a chip look (kept for compatibility). */
fun chipColors(look: ChipLook, p: Palette): Triple<Color, Color, Color> =
    chipStyle(look, p).let { Triple(it.bg, it.fg, it.subFg) }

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
            .clip(Round14)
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
        // Deep Sea-glass crimson fill keeps #EDF2EF ink above 8:1 AAA throughout the hold.
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).background(Color(0xFF8E1F31)))
        if (icon != null) {
            Box(
                Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp)
                    .size(34.dp).clip(CircleShape).background(p.raised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(19.dp), tint = p.mute)
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 11.dp, end = 10.dp, bottom = 10.dp)) {
            Txt(title, T.label(20.sp), p.ink, minSize = 14.sp)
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
