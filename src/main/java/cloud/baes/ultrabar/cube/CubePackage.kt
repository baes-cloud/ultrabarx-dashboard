package cloud.baes.ultrabar.cube

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/** A rendered card: ARGB pixels, row by row. */
class CubeImage(val width: Int, val height: Int, val argb: IntArray) {
    init { require(argb.size == width * height) }
}

/** One widget's two pictures (the cube shows [pressed] while a finger is on it). */
class CubeFace(val normal: CubeImage, val pressed: CubeImage)

/**
 * VivoCube content package, byte for byte what vivocube/vivocube.py (B7, proven on the cube)
 * and the vendor client build:
 *
 *  - image: LVGL v8, cf 4 (opaque TRUE_COLOR), header word `cf | w<<10 | h<<21` (LE u32), then
 *    the payload length (LE u32), then RGB565 per pixel, high byte first. Never alpha (cf 5
 *    turned cubes black for others).
 *  - gzip'd ustar: `config.json` + `com_res<widget>/default.bin` and `pressed.bin`, names sorted,
 *    mode 644, mtime 0, padded to 10240 bytes like Python's tarfile.
 */
object CubePackage {
    fun lvgl(img: CubeImage): ByteArray {
        val w = img.width; val h = img.height
        require(w in 1..2047 && h in 1..2047) { "image too large for an LVGL header" }
        val out = ByteArray(8 + w * h * 2)
        putLe(out, 0, 4 or (w shl 10) or (h shl 21))
        putLe(out, 4, w * h * 2)
        var o = 8
        for (p in img.argb) {
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val v = ((r and 0xF8) shl 8) or ((g and 0xFC) shl 3) or (b shr 3)
            out[o++] = (v shr 8).toByte()
            out[o++] = v.toByte()
        }
        return out
    }

    private fun putLe(b: ByteArray, at: Int, v: Int) {
        b[at] = v.toByte(); b[at + 1] = (v shr 8).toByte(); b[at + 2] = (v shr 16).toByte(); b[at + 3] = (v shr 24).toByte()
    }

    /** config.json exactly as Python's json.dumps(separators=(",", ":")) writes it. */
    fun configJson(layers: List<Pair<Int, List<Int>>>, defaultLayer: Int): String =
        "{\"defaultLayer\":$defaultLayer,\"layers\":[" + layers.joinToString(",") { (id, widgets) ->
            "{\"id\":$id,\"items\":[" + widgets.joinToString(",") { "{\"id\":$it,\"type\":1}" } + "]}"
        } + "]}"

    /** Package of whole-screen cards, one per layer (widget = layer*100+1). */
    fun build(faces: Map<Int, CubeFace>, defaultLayer: Int): ByteArray {
        require(faces.size in 1..6) { "1..6 layers" }
        require(defaultLayer in faces) { "default layer must be in the package" }
        val files = sortedMapOf<String, ByteArray>()
        for ((layer, f) in faces) {
            val wid = layer * 100 + 1
            files["com_res$wid/default.bin"] = lvgl(f.normal)
            files["com_res$wid/pressed.bin"] = lvgl(f.pressed)
        }
        files["config.json"] = configJson(faces.keys.sorted().map { it to listOf(it * 100 + 1) }, defaultLayer).toByteArray(Charsets.UTF_8)
        return gzip(tar(files.entries.map { it.key to it.value }))
    }

    fun gzip(b: ByteArray): ByteArray {
        val bo = ByteArrayOutputStream()
        GZIPOutputStream(bo).use { it.write(b) }
        return bo.toByteArray()
    }

    /** Minimal ustar writer (regular files only). */
    fun tar(files: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, data) in files) {
            val nb = name.toByteArray(Charsets.US_ASCII)
            require(nb.size <= 100) { "tar name too long: $name" }
            val h = ByteArray(512)
            System.arraycopy(nb, 0, h, 0, nb.size)
            octal(h, 100, 8, 0b110_100_100) // mode 0644
            octal(h, 108, 8, 0)             // uid
            octal(h, 116, 8, 0)             // gid
            octal(h, 124, 12, data.size.toLong())
            octal(h, 136, 12, 0)            // mtime
            for (i in 148 until 156) h[i] = ' '.code.toByte()
            h[156] = '0'.code.toByte()
            "ustar\u0000".toByteArray(Charsets.US_ASCII).copyInto(h, 257)
            "00".toByteArray(Charsets.US_ASCII).copyInto(h, 263)
            val sum = h.sumOf { it.toInt() and 0xFF }
            val cs = String.format("%06o", sum).toByteArray(Charsets.US_ASCII)
            cs.copyInto(h, 148); h[154] = 0; h[155] = ' '.code.toByte()
            out.write(h)
            out.write(data)
            val pad = (512 - data.size % 512) % 512
            out.write(ByteArray(pad))
        }
        out.write(ByteArray(1024)) // two zero blocks
        val rec = 10240
        val rem = out.size() % rec
        if (rem != 0) out.write(ByteArray(rec - rem))
        return out.toByteArray()
    }

    /** Zero-padded octal of [width]-1 digits, then NUL (Python tarfile's itn for small numbers). */
    private fun octal(h: ByteArray, at: Int, width: Int, v: Long) {
        val s = java.lang.Long.toOctalString(v).padStart(width - 1, '0')
        require(s.length == width - 1) { "value too large for tar field" }
        s.toByteArray(Charsets.US_ASCII).copyInto(h, at)
        h[at + width - 1] = 0
    }
}
