package cloud.baes.ultrabar.ui

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** B12: text on the glass surfaces stays WCAG AA over the brightest part of the colour field, whatever the art. */
class BackdropTest {
    private val p = Night
    private fun c(a: androidx.compose.ui.graphics.Color) = a.toArgb()

    private fun check(what: String, fg: Int, bg: Int, min: Double) {
        val r = ArtBlur.contrast(fg, bg)
        assertTrue("$what: %.2f < $min".format(r), r >= min)
    }

    @Test fun textOnGlassIsAaOverTheBrightestField() {
        for (tint in Backdrop.TINTS) {
            val top = Backdrop.brightest(tint)
            val name = Integer.toHexString(tint)
            for ((g, gName) in listOf(c(p.glass) to "glass", c(p.glassHi) to "glassHi", 0 to "bare field")) {
                val surface = if (g == 0) top else Backdrop.over(g, top)
                check("ink on $gName/$name", c(p.ink), surface, 4.5)
                check("mute on $gName/$name", c(p.mute), surface, 4.5)
            }
            // All off: rose words on the deep rose glass.
            check("rose on All off/$name", c(p.rose), Backdrop.over(c(p.offFill), top), 4.5)
            // Tab labels off the bead (ink at 84%) on the track.
            val track = Backdrop.over(c(p.glass.copy(alpha = 0.06f)), top)
            check("tab label/$name", Backdrop.over(c(p.ink.copy(alpha = 0.84f)), track), track, 4.5)
        }
    }

    @Test fun fieldIsDarkEverywhereAndColouredSomewhere() {
        for (tint in Backdrop.TINTS) {
            val px = Backdrop.render(tint, 89, 18)
            assertTrue(px.all { ArtBlur.luminance(it) < 0.12 })
            // Calm mineral graphite: subtly tinted (channels apart by 8+), never flat grey or loud neon.
            assertTrue(px.any { v -> val r = (v shr 16) and 255; val g = (v shr 8) and 255; val b = v and 255; maxOf(r, g, b) - minOf(r, g, b) >= 8 })
        }
    }

    @Test fun artTintStaysInThePalette() {
        assertEquals(Backdrop.ROSE, Backdrop.tintForHsv(28f, 0.8f, 0.9f))   // orange cover: rose, never orange
        assertEquals(Backdrop.ROSE, Backdrop.tintForHsv(30f, 0.6f, 0.4f))   // brown cover
        assertEquals(Backdrop.HARBOUR, Backdrop.tintForHsv(215f, 0.7f, 0.8f))
        assertEquals(Backdrop.TEAL, Backdrop.tintForHsv(178f, 0.5f, 0.7f))
        assertEquals(Backdrop.MIST, Backdrop.tintForHsv(110f, 0.5f, 0.7f))
        assertEquals(Backdrop.ROSE, Backdrop.tintForHsv(300f, 0.6f, 0.7f))
        assertEquals(Backdrop.DEFAULT_TINT, Backdrop.tintForHsv(200f, 0.05f, 0.9f)) // grey
        // No tone in the field is orange or brown (hue 15 to 50 with real saturation).
        for (t in Backdrop.TINTS + listOf(Backdrop.BASE_TOP, Backdrop.BASE_BOTTOM)) {
            val r = (t shr 16) and 255; val g = (t shr 8) and 255; val b = t and 255
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            if (mx - mn < 12) continue
            val h = when (mx) { r -> 60f * (((g - b).toFloat() / (mx - mn)) % 6); g -> 60f * ((b - r).toFloat() / (mx - mn) + 2); else -> 60f * ((r - g).toFloat() / (mx - mn) + 4) }.let { if (it < 0) it + 360 else it }
            assertTrue("${Integer.toHexString(t)} hue $h", h !in 15f..50f)
        }
    }

    @Test fun dominantIgnoresGreyAndFindsTheColour() {
        assertEquals(null, ArtBlur.dominant(IntArray(64) { 0xFF808080.toInt() }))
        val d = ArtBlur.dominant(IntArray(64) { if (it < 16) 0xFF2060E0.toInt() else 0xFF101010.toInt() })!!
        assertTrue((d and 255) > ((d shr 16) and 255))
    }

    @Test fun b14AlertsHaloDotAndHoldFillMeetAaa() {
        // AAA AlertCard ALARM (#FFFFFF on #8E1F31) and INFO (#12201E on #8FB3A2 / #A3BBAE).
        check("alarm fg on #8E1F31", 0xFFFFFFFF.toInt(), 0xFF8E1F31.toInt(), 7.0)
        check("info fg on #8FB3A2", 0xFF12201E.toInt(), 0xFF8FB3A2.toInt(), 7.0)
        check("info fg on #A3BBAE", 0xFF12201E.toInt(), 0xFFA3BBAE.toInt(), 7.0)
        // BÆO Apps dot halo (#8CBDB5 on #161A1C) and HoldButton crimson fill (#EDF2EF on #8E1F31).
        check("BÆO ok dot on dark halo", c(p.ok), 0xFF161A1C.toInt(), 7.0)
        check("HoldButton ink on crimson fill", c(p.ink), 0xFF8E1F31.toInt(), 7.0)
    }
}
