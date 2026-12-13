package cloud.baes.ultrabar.core

/**
 * The bar's window brightness (0..1) by state (Bae, 2026-12-12: full brightness by day, screensaver included; the
 * system level, 40% on LineOS, read washed out). binary_sensor.baeo_night picks day or night.
 */
object Backlight {
    const val DAY = 1.0f
    const val NIGHT = 0.45f
    const val SCREENSAVER_DAY = 1.0f
    const val SCREENSAVER_NIGHT = 0.08f

    fun level(screenOff: Boolean, screensaver: Boolean, night: Boolean): Float = when {
        screenOff -> 0f
        screensaver -> if (night) SCREENSAVER_NIGHT else SCREENSAVER_DAY
        night -> NIGHT
        else -> DAY
    }
}
