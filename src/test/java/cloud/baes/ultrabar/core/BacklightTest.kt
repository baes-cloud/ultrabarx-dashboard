package cloud.baes.ultrabar.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BacklightTest {
    @Test fun fullByDayDimmerAtNight() {
        assertEquals(1.0f, Backlight.level(screenOff = false, screensaver = false, night = false))
        assertEquals(0.45f, Backlight.level(screenOff = false, screensaver = false, night = true))
        assertEquals(1.0f, Backlight.level(screenOff = false, screensaver = true, night = false))
        assertEquals(0.08f, Backlight.level(screenOff = false, screensaver = true, night = true))
        assertEquals(0f, Backlight.level(screenOff = true, screensaver = true, night = false))
    }
}
