package cloud.baes.ultrabar.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Balcony
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Blinds
import androidx.compose.material.icons.rounded.BlindsClosed
import androidx.compose.material.icons.rounded.Curtains
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.HdrAuto
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Light
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.LocalBar
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.RollerShades
import androidx.compose.material.icons.rounded.Sailing
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbIridescent
import androidx.compose.material.icons.rounded.Weekend
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Every icon on the bar's tiles, Material Rounded throughout (one consistent set). Looked up by
 * the names in core/Entities.kt, so a new lamp or scene without an entry here just has no icon.
 */
@Suppress("DEPRECATION") // VolumeUp / QueueMusic: the non-AutoMirrored ones are fine on a left-to-right bar.
object BarIcons {
    val lamp: Map<String, ImageVector> = mapOf(
        "XMAS" to Icons.Rounded.Park,
        "Art" to Icons.Rounded.Light,
        "TV art" to Icons.Rounded.Image,
        "Neon" to Icons.Rounded.AutoAwesome,
        "Couch" to Icons.Rounded.Weekend,
        "Ceiling" to Icons.Rounded.Lightbulb,
        "Kitchen" to Icons.Rounded.Kitchen,
        "Bar" to Icons.Rounded.LocalBar,
    )
    val scene: Map<String, ImageVector> = mapOf(
        "Bae" to Icons.Rounded.Favorite,
        "White" to Icons.Rounded.LightMode,
        "Tokyo" to Icons.Rounded.Nightlife,
        "Miami" to Icons.Rounded.BeachAccess,
        "Santorini" to Icons.Rounded.Sailing,
        "Soho" to Icons.Rounded.LocalBar,
        "Night" to Icons.Rounded.Bedtime,
    )
    val hvac: Map<String, ImageVector> = mapOf(
        "off" to Icons.Rounded.PowerSettingsNew,
        "cool" to Icons.Rounded.AcUnit,
        "heat" to Icons.Rounded.Whatshot,
        "fan_only" to Icons.Rounded.Air,
        "dry" to Icons.Rounded.WaterDrop,
    )
    val fan: Map<String, ImageVector> by lazy {
        mapOf("low" to fanLevel(1), "medium" to fanLevel(2), "high" to fanLevel(3), "auto" to Icons.Rounded.HdrAuto)
    }
    val tv: Map<String, ImageVector> = mapOf(
        "TV on" to Icons.Rounded.Tv,
        "ABC" to Icons.Rounded.LiveTv,
        "Plex" to Icons.Rounded.Movie,
        "BBC" to Icons.Rounded.Newspaper,
        "TV off" to Icons.Rounded.TvOff,
    )
    val blind: Map<String, ImageVector> = mapOf("Sofa" to Icons.Rounded.RollerShades, "Sheer" to Icons.Rounded.Curtains)

    val allOff = Icons.Rounded.PowerSettingsNew
    val balcony = Icons.Rounded.Balcony
    val blindsOpen = Icons.Rounded.Blinds
    val blindsClosed = Icons.Rounded.BlindsClosed
    val lock = Icons.Rounded.Lock
    val unlock = Icons.Rounded.LockOpen
    val automations = Icons.Rounded.AutoMode
    val speaker = Icons.Rounded.Speaker
    val unjoin = Icons.Rounded.LinkOff
    val tvSound = Icons.Rounded.SpeakerGroup
    val volume = Icons.Rounded.VolumeUp
    val music = Icons.Rounded.QueueMusic

    /**
     * Fan speed as three rising bars, the first [level] solid and the rest faint, in the same
     * 24-unit grid and rounded ends as the Material Rounded icons beside it.
     */
    fun fanLevel(level: Int): ImageVector = ImageVector.Builder("FanLevel$level", 24.dp, 24.dp, 24f, 24f).apply {
        val bars = listOf(3f to 14f, 10f to 9f, 17f to 4f) // x, top
        bars.forEachIndexed { i, (x, top) ->
            path(fill = SolidColor(Color.Black), fillAlpha = if (i < level) 1f else 0.3f) {
                val w = 4f; val bottom = 20f; val r = 1.5f
                moveTo(x + r, top)
                lineTo(x + w - r, top); quadTo(x + w, top, x + w, top + r)
                lineTo(x + w, bottom - r); quadTo(x + w, bottom, x + w - r, bottom)
                lineTo(x + r, bottom); quadTo(x, bottom, x, bottom - r)
                lineTo(x, top + r); quadTo(x, top, x + r, top)
                close()
            }
        }
    }.build()
}
