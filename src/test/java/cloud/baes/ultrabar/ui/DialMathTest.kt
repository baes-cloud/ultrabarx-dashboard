package cloud.baes.ultrabar.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The gauge against Bae's sketch: 0 at about 7:30 (bottom-left), 100 at about 4:30 (bottom-right). */
class DialMathTest {
    @Test fun anglesFromTwelveOClock() {
        assertEquals(-135f, DialMath.angleFromTop(0), 1e-4f)
        assertEquals(0f, DialMath.angleFromTop(50), 1e-4f)
        assertEquals(135f, DialMath.angleFromTop(100), 1e-4f)
        assertEquals(-135f + 270f * 0.32f, DialMath.angleFromTop(32), 1e-4f)
    }

    @Test fun outOfRangeIsClamped() {
        assertEquals(-135f, DialMath.angleFromTop(-5), 1e-4f)
        assertEquals(135f, DialMath.angleFromTop(140), 1e-4f)
        assertEquals(270f, DialMath.sweep(100), 1e-4f)
        assertEquals(0f, DialMath.sweep(0), 1e-4f)
    }

    @Test fun composeArcStartsAt730() {
        // drawArc counts from 3 o'clock clockwise: 135 degrees is down-left.
        assertEquals(135f, DialMath.composeStart, 1e-4f)
        assertEquals(270f, DialMath.toCompose(0f), 1e-4f) // 12 o'clock
        assertEquals(45f, DialMath.toCompose(135f), 1e-4f) // 100 at 4:30
    }

    @Test fun zeroIsBottomLeftAndHundredBottomRightLikeTheSketch() {
        val (x0, y0) = DialMath.point(0)
        assertTrue("0 is left of centre", x0 < -0.6)
        assertTrue("0 is below centre (y down)", y0 > 0.6)
        val (x100, y100) = DialMath.point(100)
        assertTrue("100 is right of centre", x100 > 0.6)
        assertTrue("100 is below centre", y100 > 0.6)
        val (x50, y50) = DialMath.point(50)
        assertEquals(0.0, x50, 1e-9)
        assertEquals(-1.0, y50, 1e-9) // 50 at the top
        // The gap is at the bottom: 0 and 100 are mirror images.
        assertEquals(-x0, x100, 1e-9); assertEquals(y0, y100, 1e-9)
    }
}
