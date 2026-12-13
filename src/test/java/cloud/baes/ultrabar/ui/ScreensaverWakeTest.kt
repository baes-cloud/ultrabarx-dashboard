package cloud.baes.ultrabar.ui

import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The touch that wakes the night clock must not also press whatever is underneath. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class ScreensaverWakeTest : ScreenshotTestBase() {
    @Test fun wakingTapPressesNothing() {
        shoot("screensaver_wake_before", dir = "build/test-shots") { ha.set(cloud.baes.ultrabar.core.E.NIGHT, "on"); c.startScreensaver() }
        assertTrue(c.state.value.screensaver)
        compose.onRoot().performClick()
        compose.waitForIdle()
        assertFalse(c.state.value.screensaver)
        assertTrue("waking tap made calls: ${ha.calls}", ha.calls.isEmpty())
    }
}
