package cloud.baes.ultrabar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.core.Controller
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.UiState
import cloud.baes.ultrabar.ha.EntityMap

/** What's queued, from the playing track on: three rows deep, reading down then across, swiped sideways. */
@Composable
fun UpNextPanel(e: EntityMap, ui: UiState, c: Controller) {
    val p = LocalPalette.current
    val mp = e[E.PLAYER]
    LaunchedEffect(mp?.attrString("media_title"), mp?.attrInt("queue_position")) { c.loadQueue() }
    val q = ui.queue
    val grid = rememberLazyGridState()
    LaunchedEffect(q?.current, q?.items?.size) { if (q != null && q.items.isNotEmpty()) grid.scrollToItem(q.current) }
    RoundKey(BarIcons.close, Modifier.at(24, 76), "Close") { c.touch(); c.closeQueue() }
    Row(Modifier.at(88, 86, 732, 28), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt("Up next", T.title(), p.ink)
        Txt(if (q == null) "Looking…" else listOfNotNull(q.subtitle.ifEmpty { null }, q.note).joinToString(" · "), T.small(), p.mute, minSize = 12.sp)
    }
    if (q != null) LazyHorizontalGrid(
        GridCells.Fixed(3), Modifier.at(24, 136, 812, 132), state = grid, horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(q.items) { i, t ->
            val now = i == q.current
            Row(
                Modifier.width(252.dp).fillMaxHeight().clip(Round12).background(if (now) p.on else Color.Transparent)
                    .then(if (t.position != null && !now) Modifier.tap { c.playQueueItem(t) } else Modifier)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                    if (now) BarIcon(BarIcons.volume, 18, p.onIcon, label = "Playing")
                    else Txt("${(t.position ?: i) + 1}", T.small(), p.mute)
                }
                Column(Modifier.weight(1f)) {
                    Txt(t.title, T.name(now), if (now) p.onInk else p.ink, minSize = 14.sp)
                    if (t.artist != null) Txt(t.artist, T.small(), if (now) p.onInk.copy(alpha = 0.85f) else p.mute, minSize = 12.sp)
                }
            }
        }
    }
}
