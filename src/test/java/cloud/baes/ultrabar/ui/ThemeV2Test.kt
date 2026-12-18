package cloud.baes.ultrabar.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar's palettes are the design system's tokens, and the wordmark is Astrion's baeoWordmark. */
class ThemeV2Test {
    private fun hex(c: Color) = String.format("#%06X", c.toArgb() and 0xFFFFFF)

    private fun hueSat(c: Color): Pair<Float, Float> {
        val r = c.red; val g = c.green; val b = c.blue
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        val h = when {
            d == 0f -> 0f
            max == r -> 60f * (((g - b) / d) % 6f)
            max == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }.let { if (it < 0) it + 360f else it }
        return h to (if (max == 0f) 0f else d / max)
    }

    @Test fun dayAndNightFollowBaeoNightUnlessPinned() {
        assertSame(Day, paletteFor(baeoNight = false, nightOnly = false))
        assertSame(Night, paletteFor(baeoNight = true, nightOnly = false))
        assertSame(Night, paletteFor(baeoNight = false, nightOnly = true))
    }

    @Test fun tokensMatchTheDesignSystem() {
        assertEquals("#B3CCC2", hex(Day.bg)); assertEquals("#FFFFFF", hex(Day.surface)); assertEquals("#121E24", hex(Day.ink))
        assertEquals("#1F4F48", hex(Day.accent)); assertEquals("#F2C744", hex(Day.lightOn))
        assertEquals("#1E2326", hex(Night.bg)); assertEquals("#293034", hex(Night.surface)); assertEquals("#333B40", hex(Night.raised))
        assertEquals("#8CBDB5", hex(Night.accent)); assertEquals("#4F726D", hex(Night.selected)); assertEquals("#F5D76E", hex(Night.lightOn))
    }

    @Test fun noOrangeOrBrownInEitherPalette() {
        for (p in listOf(Day, Night)) {
            val all = listOf(p.bg, p.surface, p.raised, p.line, p.ink, p.mute, p.accent, p.selected, p.harbour, p.rose, p.blush, p.mist, p.sea, p.apple, p.ok, p.bad)
            all.forEach { c ->
                val (h, sat) = hueSat(c)
                // Orange/brown = hue 15..45 with real saturation.
                assertTrue("${hex(c)} reads orange/brown", !(h in 15f..45f && sat > 0.35f))
            }
        }
    }

    @Test fun scenePillTintsAreNeverBrown() {
        for (p in listOf(Day, Night)) for (n in listOf("Bae", "Tokyo", "Miami", "Santorini", "Soho", "Night", "White")) {
            val c = sceneTint(sceneDotColor(n, p.accent), p)
            val (h, sat) = hueSat(c)
            assertTrue("$n ${hex(c)} reads orange/brown", !(h in 15f..45f && sat > 0.35f))
        }
    }

    @Test fun wordmarkIsBoldBaeoThenRegular() {
        val w = baeoWordmark("BæoHub")
        assertEquals("BÆOHUB", w.text)
        assertEquals(2, w.spanStyles.size)
        assertEquals(FontWeight.Bold, w.spanStyles[0].item.fontWeight)
        assertEquals(0 to 3, w.spanStyles[0].start to w.spanStyles[0].end)
        assertEquals(FontWeight.Normal, w.spanStyles[1].item.fontWeight)
        assertEquals(0.318f, T.wordmark().letterSpacing.value, 0.0001f)
        assertSame(Syne, T.wordmark().fontFamily)
    }
}
