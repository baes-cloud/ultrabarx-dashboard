package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.EntityState

/**
 * What a light can do, from HA's `supported_color_modes` (B8 light popup). The popup only
 * shows controls the light has: brightness for anything but onoff, colour swatches for
 * hs/xy/rgb/rgbw/rgbww, a white (colour temperature) strip for color_temp.
 */
data class LightCaps(val brightness: Boolean, val color: Boolean, val temp: Boolean, val minK: Int, val maxK: Int) {
    val any: Boolean get() = brightness || color || temp

    companion object {
        private val COLOR = setOf("hs", "xy", "rgb", "rgbw", "rgbww")
        /** Below this the strip is all candle; some lights report silly minimums (the couch says 15 K). */
        const val FLOOR_K = 2000
        const val CEIL_K = 6500

        fun of(s: EntityState?): LightCaps {
            val modes = s?.attrStringList("supported_color_modes").orEmpty().toSet()
            val temp = "color_temp" in modes
            val lo = (s?.attrDouble("min_color_temp_kelvin")?.toInt() ?: FLOOR_K).coerceIn(FLOOR_K, CEIL_K)
            val hi = (s?.attrDouble("max_color_temp_kelvin")?.toInt() ?: CEIL_K).coerceIn(lo, CEIL_K)
            return LightCaps(
                brightness = modes.any { it != "onoff" },
                color = modes.any { it in COLOR },
                temp = temp,
                minK = lo, maxK = if (hi - lo < 100) lo + 100 else hi,
            )
        }
    }
}

/** Values being dialled in on the popup, before HA confirms them. */
data class LightEdit(val brightnessPct: Int? = null, val hue: Int? = null, val kelvin: Int? = null)

/** Colour swatches: hue in degrees and a name. No orange (Sea glass rule); white comes from the temperature strip. */
val LIGHT_SWATCHES = listOf(0 to "Red", 335 to "Pink", 300 to "Magenta", 270 to "Purple", 225 to "Blue", 185 to "Cyan", 130 to "Green", 55 to "Yellow")
