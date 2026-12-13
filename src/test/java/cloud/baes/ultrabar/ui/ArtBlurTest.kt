package cloud.baes.ultrabar.ui

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtBlurTest {
    private val surface = Night.well.toArgb()
    private val ink = Night.ink.toArgb()
    private val mute = Night.mute.toArgb()

    @Test fun textStaysReadableOnTheBrightestArt() {
        // Pure white, pure yellow and pure cyan art: the worst cases for light text.
        for (c in listOf(0xFFFFFFFF.toInt(), 0xFFFFFF00.toInt(), 0xFF00FFFF.toInt())) {
            val out = ArtBlur.process(IntArray(16 * 16) { c }, 16, 16, surface)[0]
            assertTrue("ink on ${Integer.toHexString(c)}: ${ArtBlur.contrast(ink, out)}", ArtBlur.contrast(ink, out) >= 4.5)
            assertTrue("mute on ${Integer.toHexString(c)}: ${ArtBlur.contrast(mute, out)}", ArtBlur.contrast(mute, out) >= 3.0)
        }
    }

    @Test fun warmOrangePostersClampOutOfOrangeAndBrown() {
        val out = ArtBlur.tint(0xFFFF7A18.toInt(), surface)
        val r = (out shr 16) and 255; val g = (out shr 8) and 255; val b = out and 255
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        val h = if (mx == mn) 0f else when (mx) {
            r -> 60f * (((g - b).toFloat() / (mx - mn)) % 6f)
            g -> 60f * ((b - r).toFloat() / (mx - mn) + 2f)
            else -> 60f * ((r - g).toFloat() / (mx - mn) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        assertTrue("orange poster must not produce orange/brown blur (hue=$h, rgb=#${Integer.toHexString(out)})", h !in 15f..55f)
        assertTrue("ink contrast on clamped orange: ${ArtBlur.contrast(ink, out)}", ArtBlur.contrast(ink, out) >= 4.5)
    }

    @Test fun blackArtIsDarkerThanTheSurfaceButNotBlack() {
        val out = ArtBlur.process(IntArray(64) { 0xFF000000.toInt() }, 8, 8, surface)[0]
        assertTrue(ArtBlur.luminance(out) < ArtBlur.luminance(surface))
        assertTrue(ArtBlur.luminance(out) > 0.0)
    }

    @Test fun boxBlurSpreadsAPointAndKeepsAFlatImageFlat() {
        val flat = IntArray(100) { 0xFF336699.toInt() }
        assertTrue(ArtBlur.boxBlur(flat, 10, 10, 3).all { it == 0xFF336699.toInt() })
        val dot = IntArray(21 * 21) { 0xFF000000.toInt() }.also { it[10 * 21 + 10] = 0xFFFFFFFF.toInt() }
        val b = ArtBlur.boxBlur(dot, 21, 21, 2)
        assertTrue((b[10 * 21 + 12] and 255) > 0) // spread sideways
        assertTrue((b[12 * 21 + 10] and 255) > 0) // and down
        assertEquals(0, b[0] and 255)
    }

    @Test fun mixCoverStandsInWhenHaHasNoPicture() {
        // What media_player.club reported for the PDM mix on 2026-12-11: no entity_picture.
        val pdm = "x-file-cifs://nas.local/music/.sonos/Purple%20Disco%20Machine%20%40%20Welcome%20to%20Paradise%20(DJ-Set).m4a"
        assertEquals("pdm", MixArt.forPlaying(pdm, null, "Purple Disco Machine @ Welcome to Paradise (DJ-Set)"))
        assertEquals(ArtCache.DEMO + "pdm", MixArt.artPath(null, pdm, null, null))
        assertEquals("/api/media_player_proxy/x", MixArt.artPath("/api/media_player_proxy/x", pdm, null, null)) // HA's picture wins
        assertEquals("mos", MixArt.forPlaying("x-sonos-spotify:abc", "The Annual 2026 (AU) Disc 1", "Some track"))
        assertEquals(null, MixArt.forPlaying("x-sonos-spotify:abc", "Random album", "Random"))
        assertEquals(null, MixArt.forPlaying(null, null, null))
    }

    @Test fun cacheKeyDropsHaProxyToken() {
        assertEquals("/api/media_player_proxy/media_player.club?cache=ab12",
            ArtCache.key("/api/media_player_proxy/media_player.club?token=xyz&cache=ab12"))
        assertEquals("/api/media_player_proxy/media_player.club?cache=ab12",
            ArtCache.key("/api/media_player_proxy/media_player.club?cache=ab12&token=xyz"))
        assertEquals("/a.jpg", ArtCache.key("/a.jpg"))
    }

    @Test fun volumeLineIsShort() {
        assertEquals("Vol 32", volumeLine(32, emptyList()))
        assertEquals("Club 32 · Living Room 26", volumeLine(32, listOf("Living Room" to 26)))
        assertEquals("Club -- · Bedroom --", volumeLine(null, listOf("Bedroom" to null)))
        assertEquals("Club 40 · 3 rooms", volumeLine(40, listOf("A" to 1, "B" to 2, "C" to 3)))
    }

    @Test fun everyMixHasArtAndEveryTileHasAnIcon() {
        cloud.baes.ultrabar.core.E.MIXES.forEach { assertTrue(it.name, MixArt.res(it.name) != null) }
        cloud.baes.ultrabar.core.E.LAMPS.forEach { assertTrue(it.name, BarIcons.lamp[it.name] != null) }
        cloud.baes.ultrabar.core.E.SCENES.forEach { assertTrue(it.name, BarIcons.scene[it.name] != null) }
        cloud.baes.ultrabar.core.E.TV_ACTIONS.forEach { assertTrue(it.name, BarIcons.tv[it.name] != null) }
        listOf("off", "cool", "heat", "fan_only", "dry").forEach { assertTrue(it, BarIcons.hvac[it] != null) }
        listOf("low", "medium", "high", "auto").forEach { assertTrue(it, BarIcons.fan[it] != null) }
    }
}
