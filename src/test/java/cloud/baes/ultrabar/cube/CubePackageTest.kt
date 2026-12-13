package cloud.baes.ultrabar.cube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

class CubePackageTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun sha(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))

    @Test fun lvglMatchesTheProvenPythonEncoder() {
        // vivocube.encode_lvgl on a 2x2 RGB image: red, green, blue, Night bg #1E2326.
        val img = CubeImage(2, 2, intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF1E2326.toInt()))
        assertEquals("0408400008000000f80007e0001f1904", hex(CubePackage.lvgl(img)))
    }

    @Test fun lvglHeaderFor240() {
        val b = CubePackage.lvgl(CubeImage(240, 240, IntArray(240 * 240)))
        assertEquals(8 + 240 * 240 * 2, b.size)
        val w0 = (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or ((b[2].toInt() and 0xFF) shl 16) or ((b[3].toInt() and 0xFF) shl 24)
        assertEquals(4, w0 and 0x1F) // cf 4, opaque: never alpha
        assertEquals(240, (w0 shr 10) and 0x7FF)
        assertEquals(240, (w0 ushr 21) and 0x7FF)
    }

    @Test fun tarIsByteIdenticalToPythonTarfile() {
        // Python: tarfile USTAR, mode 0644, mtime 0, a.txt="hi", config.json="{}" (10240 bytes).
        val t = CubePackage.tar(listOf("a.txt" to "hi".toByteArray(), "config.json" to "{}".toByteArray()))
        assertEquals(10240, t.size)
        assertEquals("b15a02ea265efc6c62f12f8dc937b9016fc4327d3e02f2b8b82c73f3271b50d8", sha(t))
    }

    @Test fun configJsonLikePython() {
        assertEquals("{\"defaultLayer\":1,\"layers\":[{\"id\":1,\"items\":[{\"id\":101,\"type\":1}]}]}",
            CubePackage.configJson(listOf(1 to listOf(101)), 1))
    }

    @Test fun sixLayerPackage() {
        val face = CubeFace(CubeImage(4, 4, IntArray(16)), CubeImage(4, 4, IntArray(16)))
        val pkg = CubePackage.build((1..6).associateWith { face }, defaultLayer = 3)
        val tar = GZIPInputStream(ByteArrayInputStream(pkg)).readBytes()
        val names = Regex("(com_res\\d+/\\w+\\.bin|config\\.json)").findAll(String(tar, Charsets.ISO_8859_1)).map { it.value }.toSet()
        assertEquals(13, names.size)
        assertTrue("com_res601/pressed.bin" in names)
        val cfg = String(tar, Charsets.ISO_8859_1).substringAfter("\"defaultLayer\":").take(1)
        assertEquals("3", cfg)
    }
}
