package cloud.baes.ultrabar.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cloud.baes.ultrabar.R

/** Bæo "Sea glass" palette (~/.claude/CLAUDE.md, 2026-11-06). No orange, no brown. */
@Immutable
data class Palette(
    val night: Boolean,
    val bg: Color, val surface: Color, val raised: Color, val line: Color,
    /** Below bg: the now-playing well, so it reads as its own thing next to the page (B8). */
    val well: Color,
    val ink: Color, val mute: Color,
    val accent: Color, val onAccent: Color, val selected: Color, val onSelected: Color = Color(0xFFEDF2EF),
    val harbour: Color, val rose: Color,
    val blush: Color, val onBlush: Color, val mist: Color, val sea: Color, val apple: Color,
    val ok: Color, val warn: Color, val bad: Color,
    /** Lights that are on are yellow in home UIs. */
    val lightOn: Color, val onLightOn: Color,
    /**
     * B12 glass: the colour field (Backdrop) is the background and everything sits on it as a
     * see-through surface, no outline. [glass] = tiles and buttons, [glassHi] = tracks and a
     * pressed/selected-zone lift, [edge] = the hairline that marks a zone (the tab track) and
     * nothing else, [offFill] = the deep rose "All off" glass.
     */
    val glass: Color = Color(0x17FFFFFF), val glassHi: Color = Color(0x1FFFFFFF), val edge: Color = Color(0x2EFFFFFF),
    val offFill: Color = Color(0xB35A2438),
)

/**
 * Sea glass Day, straight from the design system tokens (tokens.json, 2026-11-06). Used while
 * binary_sensor.baeo_night is off, like the TV and Hub screens (v1.2.0; Settings can pin Night).
 */
val Day = Palette(
    night = false,
    bg = Color(0xFFB3CCC2), surface = Color(0xFFFFFFFF), raised = Color(0xFFE3ECE8), line = Color(0xFF9DB8AD), well = Color(0xFF2F3E4C),
    ink = Color(0xFF121E24), mute = Color(0xFF33444A),
    accent = Color(0xFF1F4F48), onAccent = Color(0xFFFFFFFF), selected = Color(0xFF335A54), onSelected = Color(0xFFFFFFFF),
    harbour = Color(0xFF2A4F5F), rose = Color(0xFF7A2E43),
    blush = Color(0xFFE3ACA4), onBlush = Color(0xFF3E1C26), mist = Color(0xFF8FB3A2), sea = Color(0xFF5E948C), apple = Color(0xFFD8DC8A),
    ok = Color(0xFF1F4F48), warn = Color(0xFF574805), bad = Color(0xFF8E1F31),
    lightOn = Color(0xFFF2C744), onLightOn = Color(0xFF2E2700),
    glass = Color(0xFFFFFFFF), glassHi = Color(0xFFE3ECE8), edge = Color(0x2E121E24), offFill = Color(0xFFFFFFFF),
)

/** Sea glass Night, straight from the design system tokens: graphite, never navy or forest. */
val Night = Palette(
    night = true,
    bg = Color(0xFF1E2326), surface = Color(0xFF293034), raised = Color(0xFF333B40), line = Color(0xFF3F494E), well = Color(0xFF161A1D),
    ink = Color(0xFFEDF2EF), mute = Color(0xFFA7B4B1),
    accent = Color(0xFF8CBDB5), onAccent = Color(0xFF12201E), selected = Color(0xFF4F726D), onSelected = Color(0xFFEDF2EF),
    harbour = Color(0xFF8FB3C2), rose = Color(0xFFEAC3BD),
    blush = Color(0xFFE6BCB6), onBlush = Color(0xFF4A2430), mist = Color(0xFFA3BBAE), sea = Color(0xFF6E9E97), apple = Color(0xFFD3D69A),
    ok = Color(0xFF8CBDB5), warn = Color(0xFFF5D76E), bad = Color(0xFFFF9AA5),
    lightOn = Color(0xFFF5D76E), onLightOn = Color(0xFF3A3208),
    glass = Color(0xFF293034), glassHi = Color(0xFF333B40), edge = Color(0x24FFFFFF), offFill = Color(0xFF293034),
)

/** Day or Night: Night when [baeoNight] is on, or always when [nightOnly] (the Settings pin). */
fun paletteFor(baeoNight: Boolean, nightOnly: Boolean): Palette = if (baeoNight || nightOnly) Night else Day

/** Manrope for everything, numerals included (800 readings, 300 big clock), tabular figures. */
val Manrope = FontFamily(
    Font(R.font.manrope_300, FontWeight.Light),
    Font(R.font.manrope_400, FontWeight.Normal),
    Font(R.font.manrope_500, FontWeight.Medium),
    Font(R.font.manrope_600, FontWeight.SemiBold),
    Font(R.font.manrope_700, FontWeight.Bold),
    Font(R.font.manrope_800, FontWeight.ExtraBold),
)

/** Syne: the BÆOHUB wordmark (700 prefix + 400 suffix, as the Astrion remotes) and big letters. */
val Syne = FontFamily(
    Font(R.font.syne_400, FontWeight.Normal),
    Font(R.font.syne_700, FontWeight.Bold),
    Font(R.font.syne_800, FontWeight.ExtraBold),
)

private const val BAEO = "BÆO"

/**
 * The Astrion remote's baeoWordmark() (ui/PageName.kt), letter for letter: caps, "BÆO" in Syne
 * Bold, the rest in Syne Regular, one run of text tracked [WordmarkTracking]. Design system:
 * "set the name Bæo in Syne 700".
 */
fun baeoWordmark(name: String): androidx.compose.ui.text.AnnotatedString {
    val caps = name.uppercase()
    val prefix = if (caps.startsWith(BAEO)) BAEO.length else 0
    return androidx.compose.ui.text.buildAnnotatedString {
        withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)) { append(caps.take(prefix)) }
        withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Normal)) { append(caps.drop(prefix)) }
    }
}

/** The Astrion wordmark tracking (7 px at 22 px = 0.318 em). */
val WordmarkTracking = 0.318.em

object T {
    private const val TNUM = "tnum"
    fun label(size: TextUnit = 15.sp, weight: FontWeight = FontWeight.SemiBold) =
        TextStyle(fontFamily = Manrope, fontWeight = weight, fontSize = size, letterSpacing = (-0.005).em)
    fun body(size: TextUnit = 13.sp) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = size)
    /** Readings: temps, volume, percentages. */
    fun reading(size: TextUnit) = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = size,
        letterSpacing = (-0.03).em, fontFeatureSettings = TNUM, lineHeight = size,
    )
    /** The big clock. */
    fun clock(size: TextUnit) = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Light, fontSize = size,
        letterSpacing = (-0.02).em, fontFeatureSettings = TNUM, lineHeight = size,
    )
    fun headline(size: TextUnit = 18.sp) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = size, letterSpacing = (-0.02).em)
    /** Astrion's typography.wordmark: Syne, 16 sp on the remote, tracked 0.318 em. Use with [baeoWordmark]. */
    fun wordmark(size: TextUnit = 16.sp) = TextStyle(fontFamily = Syne, fontWeight = FontWeight.Normal, fontSize = size, letterSpacing = WordmarkTracking)
    /** Small uppercase eyebrow (SCENES, MODE, BLINDS), as on the Astrion pages. */
    fun eyebrow(size: TextUnit = 13.sp) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = size, letterSpacing = 0.14.em)
    /** Astrion's big light/volume percentage: Manrope Light. */
    fun bigLight(size: TextUnit) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Light, fontSize = size, fontFeatureSettings = TNUM, lineHeight = size)
}

val LocalPalette = staticCompositionLocalOf { Night }

@Composable
fun BarTheme(palette: Palette, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides palette, content = content)
}
