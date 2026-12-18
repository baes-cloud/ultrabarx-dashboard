package cloud.baes.ultrabar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cloud.baes.ultrabar.core.LineLevel
import cloud.baes.ultrabar.core.StatusItem
import kotlinx.coroutines.delay

private const val EACH_MS = 8_000L
private const val TYPE_MS = 22L

/**
 * One terminal line between the wordmark and the voice button: "> all systems ok". Several items take
 * turns (tap = next). Feedback from a key press ([toast]) takes the line over, in full ink and at once.
 * [live] false = no typing or cursor (renders).
 */
@Composable
internal fun HouseLineView(items: List<StatusItem>, toast: String?, live: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    var at by remember(items) { mutableIntStateOf(0) }
    LaunchedEffect(items, at, toast != null) {
        if (live && toast == null && items.size > 1) { delay(EACH_MS); at = (at + 1) % items.size }
    }
    val item = items.getOrElse(at) { items.first() }
    val text = item.text
    var typed by remember(text) { mutableIntStateOf(if (live) 0 else text.length) }
    var cursor by remember { mutableStateOf(false) }
    LaunchedEffect(text, toast != null) {
        if (!live) return@LaunchedEffect
        if (toast != null) { typed = text.length; cursor = false; return@LaunchedEffect }
        cursor = true
        while (typed < text.length) { delay(TYPE_MS); typed++ }
        repeat(6) { delay(530); cursor = !cursor } // a few blinks, then it rests
        cursor = true
    }
    Row(
        modifier.tap { if (toast == null && items.size > 1) at = (at + 1) % items.size },
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val failed = toast?.startsWith("Didn't work") == true
        val level = when { failed -> LineLevel.BAD; toast != null -> LineLevel.OK; else -> item.level }
        val prompt = when (level) { LineLevel.BAD -> p.bad; LineLevel.WARN -> p.warn; LineLevel.INFO -> p.harbour; LineLevel.OK -> p.accent }
        val ink = when { level == LineLevel.BAD -> p.bad; toast != null -> p.ink; else -> p.mute.copy(alpha = 0.85f) }
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = prompt)) { append("> ") }
                append(toast?.lowercase() ?: text.take(typed))
                if (toast == null) withStyle(SpanStyle(color = if (cursor || !live) prompt else Color.Transparent)) { append("_") }
            },
            Modifier.weight(1f, fill = false), T.mono().copy(color = ink), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (toast == null && items.size > 1) Txt("${at + 1}/${items.size}", T.mono(12), p.mute.copy(alpha = 0.55f))
    }
}
