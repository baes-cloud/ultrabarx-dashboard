package cloud.baes.ultrabar.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One outlined icon: 24 grid, 1.75 stroke, round ends. */
private fun line(vararg d: String): ImageVector = ImageVector.Builder("line", 24.dp, 24.dp, 24f, 24f).apply {
    d.forEach {
        addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }
}.build()

/** The transport buttons are solid, like on any player. */
private fun solid(vararg d: String): ImageVector = ImageVector.Builder("solid", 24.dp, 24.dp, 24f, 24f).apply {
    d.forEach { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
}.build()

/**
 * Every icon on the bar: one outlined set (Lucide's shapes, ISC licence), so nothing looks borrowed
 * from another app. The maps are looked up by the names in core/Entities.kt.
 */
object BarIcons {
    val media: ImageVector = line("M2 10v3M6 6v11M10 3v18M14 8v7M18 5v13M22 10v3")
    val thermometer: ImageVector = line("M14 4v10.54a4 4 0 1 1-4 0V4a2 2 0 0 1 4 0Z")
    val bulb: ImageVector = line("M15 14c.2-1 .7-1.7 1.5-2.5 1-.9 1.5-2.2 1.5-3.5A6 6 0 0 0 6 8c0 1 .2 2.2 1.5 3.5.7.7 1.3 1.5 1.5 2.5M9 18h6M10 22h4")
    val screen: ImageVector = line("M7 21h10", "M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2Z")
    val mic: ImageVector = line("M12 19v3M19 10v2a7 7 0 0 1-14 0v-2", "M12 2h0a3 3 0 0 1 3 3v7a3 3 0 0 1 -3 3h-0a3 3 0 0 1 -3 -3v-7a3 3 0 0 1 3 -3Z")
    val unjoin: ImageVector = line("M9 17H7A5 5 0 0 1 7 7h1M16 7h1a5 5 0 0 1 3.5 8.5M8 12h3M3 3l18 18")
    val power: ImageVector = line("M12 2v10M18.4 6.6a9 9 0 1 1-12.77.04")
    val cool: ImageVector = line("M2 12h20M12 2v20M20 16l-4-4 4-4M4 8l4 4-4 4M16 4l-4 4-4-4M8 20l4-4 4 4")
    val heat: ImageVector = line("M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5z")
    val wind: ImageVector = line("M17.7 7.7a2.5 2.5 0 1 1 1.8 4.3H2M9.6 4.6A2 2 0 1 1 11 8H2M12.6 19.4A2 2 0 1 0 14 16H2")
    val dry: ImageVector = line("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z")
    val tree: ImageVector = line("m17 14 3 3.3a1 1 0 0 1-.7 1.7H4.7a1 1 0 0 1-.7-1.7L7 14h-.3a1 1 0 0 1-.7-1.7L9 9h-.2A1 1 0 0 1 8 7.3L12 3l4 4.3a1 1 0 0 1-.8 1.7H15l3 3.3a1 1 0 0 1-.7 1.7H17ZM12 22v-3")
    val pendant: ImageVector = line("M12 2v5M14.83 16a3 3 0 1 1-5.66 0M20.92 14.6A1 1 0 0 1 20 16H4a1 1 0 0 1-.92-1.4l3-7A1 1 0 0 1 7 7h10a1 1 0 0 1 .92.6z")
    val image: ImageVector = line("M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z", "M7 9a2 2 0 1 0 4 0a2 2 0 1 0 -4 0Z", "m21 15-3.09-3.09a2 2 0 0 0-2.82 0L6 21")
    val neon: ImageVector = line("M9.94 15.5A2 2 0 0 0 8.5 14.06l-6.14-1.58a.5.5 0 0 1 0-.96L8.5 9.94A2 2 0 0 0 9.94 8.5l1.58-6.14a.5.5 0 0 1 .96 0l1.58 6.14a2 2 0 0 0 1.44 1.44l6.14 1.58a.5.5 0 0 1 0 .96l-6.14 1.58a2 2 0 0 0-1.44 1.44l-1.58 6.14a.5.5 0 0 1-.96 0zM20 3v4M22 5h-4")
    val sofa: ImageVector = line("M20 9V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v3M2 16a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-5a2 2 0 0 0-4 0v1.5a.5.5 0 0 1-.5.5h-11a.5.5 0 0 1-.5-.5V11a2 2 0 0 0-4 0zM4 18v2M20 18v2")
    val kitchen: ImageVector = line("M5 6a4 4 0 0 1 4-4h6a4 4 0 0 1 4 4v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2ZM5 10h14M15 7v6")
    val bar: ImageVector = line("M8 22h8M12 11v11M19 3l-7 8-7-8Z")
    val bed: ImageVector = line("M2 20v-8a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v8M4 10V6a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v4M12 4v6M2 18h20")
    val bath: ImageVector = line("M10 4 8 6M17 19v2M2 12h20M7 19v2M9 5 7.62 3.62A2.12 2.12 0 0 0 4 5v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5")
    val office: ImageVector = line("M20 16V7a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v9m16 0H4m16 0 1.28 2.55a1 1 0 0 1-.9 1.45H3.62a1 1 0 0 1-.9-1.45L4 16")
    val search: ImageVector = line("M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0Z", "m21 21-4.3-4.3")
    val film: ImageVector = line("M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z", "M7 3v18M17 3v18M3 12h18M3 7.5h4M3 16.5h4M17 7.5h4M17 16.5h4")
    val queue: ImageVector = line("M21 15V6M18.5 18a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5ZM12 12H3M16 6H3M12 18H3")
    val volume: ImageVector = line("M11 4.7a.7.7 0 0 0-1.2-.5L6.41 7.59A1.4 1.4 0 0 1 5.42 8H3a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h2.42a1.4 1.4 0 0 1 1 .41l3.38 3.39a.7.7 0 0 0 1.2-.5zM16 9a5 5 0 0 1 0 6M19.36 18.36a9 9 0 0 0 0-12.73")
    val close: ImageVector = line("M18 6 6 18M6 6l12 12")
    val back: ImageVector = line("m15 18-6-6 6-6")
    val lock: ImageVector = line("M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2Z", "M7 11V7a5 5 0 0 1 10 0v4")
    val unlock: ImageVector = line("M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2Z", "M7 11V7a5 5 0 0 1 9.9-1")
    val home: ImageVector = line("m3 9 9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 22V12h6v10")
    val speaker: ImageVector = line("M6 2h12a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2Z", "M12 6h.01", "M8 14a4 4 0 1 0 8 0a4 4 0 1 0 -8 0Z")
    val tick: ImageVector = line("M20 6 9 17l-5-5")
    val swap: ImageVector = line("m16 3 4 4-4 4M20 7H4M8 21l-4-4 4-4M4 17h16")
    val blindsOpen: ImageVector = line("M3 9h18M6 14h12")
    val blindsClosed: ImageVector = line("M3 4h18M6 8h12M6 12h12M6 16h12M6 20h12")
    val door: ImageVector = line("M13 4h3a2 2 0 0 1 2 2v14M2 20h3M13 20h9M10 12v.01M13 4.56v16.16a1 1 0 0 1-1.24.97L5 20V5.56a2 2 0 0 1 1.52-1.94l4-1A2 2 0 0 1 13 4.56Z")
    val refresh: ImageVector = line("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8M3 3v5h5")
    val washer: ImageVector = line("M5 2h14a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2Z", "M7 13a5 5 0 1 0 10 0a5 5 0 1 0 -10 0Z", "M7 6h.01M11 6h.01M9 14c1-1 2-1 3 0s2 1 3 0")
    val warning: ImageVector = line("m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3M12 9v4M12 17h.01")
    val bell: ImageVector = line("M10.268 21a2 2 0 0 0 3.464 0M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.673C19.41 13.956 18 12.499 18 8A6 6 0 0 0 6 8c0 4.499-1.411 5.956-2.738 7.326")
    val offline: ImageVector = line("m2 2 20 20M5.782 5.782A7 7 0 0 0 9 19h8.5a4.5 4.5 0 0 0 1.307-.193M21.532 16.5A4.5 4.5 0 0 0 17.5 10h-1.79A7.008 7.008 0 0 0 10 5.07")
    val playNext: ImageVector = line("M3 6h18M3 12h8M3 18h8M15 12v7l6-3.5Z")
    val add: ImageVector = line("M3 6h18M3 12h11M3 18h8M18 13v6M15 16h6")
    val note: ImageVector = line("M3 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0Z", "M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0Z", "M9 18V5l12-2v13")
    val video: ImageVector = line("M4 6h10a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2Z", "m16 13 5.2 3.5a.5.5 0 0 0 .8-.4V7.9a.5.5 0 0 0-.8-.4L16 11")
    val heart: ImageVector = line("M19 14c1.5-1.5 3-3.2 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.8 0-3 .5-4.5 2-1.5-1.5-2.7-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4 3 5.5l7 7Z")
    val sun: ImageVector = line("M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0Z", "M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41")
    val moon: ImageVector = line("M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z")
    val wave: ImageVector = line("M2 6c.6.5 1.2 1 2.5 1C7 7 7 5 9.500 5c2.600 0 2.400 2 5 2 2.500 0 2.500-2 5-2 1.300 0 1.900.500 2.500 1M2 12c.600.500 1.200 1 2.500 1 2.500 0 2.500-2 5-2 2.600 0 2.400 2 5 2 2.500 0 2.500-2 5-2 1.300 0 1.900.500 2.500 1M2 18c.600.500 1.200 1 2.500 1 2.500 0 2.500-2 5-2 2.600 0 2.400 2 5 2 2.500 0 2.500-2 5-2 1.300 0 1.900.500 2.500 1")

    val prev: ImageVector = solid("M19 5.6v12.8a1 1 0 0 1-1.55.83L8 13v5.5a1.25 1.25 0 0 1-2.5 0v-13a1.25 1.25 0 0 1 2.5 0V11l9.45-6.23A1 1 0 0 1 19 5.6Z")
    val next: ImageVector = solid("M5 5.6v12.8a1 1 0 0 0 1.55.83L16 13v5.5a1.25 1.25 0 0 0 2.5 0v-13a1.25 1.25 0 0 0-2.5 0V11L6.55 4.77A1 1 0 0 0 5 5.6Z")
    val pause: ImageVector = solid("M7.5 4.5h1a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1 -1.5 1.5h-1a1.5 1.5 0 0 1 -1.5 -1.5v-12a1.5 1.5 0 0 1 1.5 -1.5Z", "M15.5 4.5h1a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1 -1.5 1.5h-1a1.5 1.5 0 0 1 -1.5 -1.5v-12a1.5 1.5 0 0 1 1.5 -1.5Z")
    val play: ImageVector = solid("M7 4.8v14.4a1.2 1.2 0 0 0 1.84 1l11-7.2a1.2 1.2 0 0 0 0-2l-11-7.2A1.2 1.2 0 0 0 7 4.800Z")

    val lamp: Map<String, ImageVector> = mapOf(
        "XMAS" to tree, "Art" to pendant, "TV art" to image, "Neon" to neon,
        "Couch" to sofa, "Ceiling" to bulb, "Kitchen" to kitchen, "Bar" to bar,
    )
    val area: Map<String, ImageVector> = mapOf("Bedroom" to bed, "Bathroom" to bath, "Office" to office)
    val scene: Map<String, ImageVector> = mapOf(
        "Bae" to heart, "White" to sun, "Tokyo" to neon, "Miami" to wave, "Santorini" to wave, "Soho" to bar, "Night" to moon,
    )
    val hvac: Map<String, ImageVector> = mapOf("off" to power, "cool" to cool, "heat" to heat, "fan_only" to wind, "dry" to dry)
    val tv: Map<String, ImageVector> = mapOf("TV on" to screen, "ABC" to screen, "Plex" to film, "BBC" to screen, "TV off" to power)
}
