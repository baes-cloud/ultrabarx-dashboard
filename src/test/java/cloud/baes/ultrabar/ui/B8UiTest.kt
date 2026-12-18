package cloud.baes.ultrabar.ui

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.baes.ultrabar.core.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** B8 touch behaviour that only exists in the composables. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class B8UiTest : ScreenshotTestBase() {
    @Test fun noAppsTabAndTheLogoOpensApps() {
        shoot("b8_media", dir = "build/test-shots")
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Apps")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("BÆOHUB").performClick()
        compose.waitForIdle()
        assertEquals(Page.APPS, c.state.value.page)
        assertTrue(c.state.value.pin == null) // a tap is not the Settings hold
    }

    @Test fun longPressOnALightOpensItsPopupAndChangesNothing() {
        shoot("b8_lights", dir = "build/test-shots") { c.selectPage(Page.LIGHTS) }
        compose.onNodeWithText("Couch").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(4, c.state.value.lightPopup)
        assertTrue("calls: ${ha.calls}", ha.calls.isEmpty())
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        assertEquals(null, c.state.value.lightPopup)
        assertTrue(ha.calls.isEmpty())
    }
}
