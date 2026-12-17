package cloud.baes.ultrabar

import android.os.Looper
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.baes.ultrabar.core.Page
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.plugin.PluginService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Whole-app start-up without an emulator: the Application graph, MainActivity, the emulator
 * keyboard mapping and the LineOS plugin service (with no LineOS to talk to). Demo house only.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1424dp-h280dp-land-mdpi")
class SmokeTest {
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun activityStartsInDemoAndKeyboardDrivesTheSameController() {
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            idle()
            sc.onActivity { a ->
                val g = a.graph
                assertEquals(ConnState.DEMO, g.ha.connection.value) // debug defaults: offline demo house
                // DotKey small bottom (KEYCODE_3) recalls the first scene and switches to Lights.
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3))
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
                idle()
                assertEquals(Page.LIGHTS, g.controller.state.value.page)
                // Knob push as a hold switches Sonos to TV input and ungroups.
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE))
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(700))
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SPACE))
                idle()
                assertEquals("Sonos → TV (ungrouped)", g.controller.state.value.toast)
            }
        }
    }

    @Test fun pluginServiceStartsWithNoLineOS() {
        val app = ApplicationProvider.getApplicationContext<UltraBarApp>()
        val ctl = Robolectric.buildService(PluginService::class.java).create()
        Thread.sleep(800)
        idle()
        assertNotEquals("not started", app.graph.pluginStatus.value)
        ctl.destroy()
        assertEquals("stopped", app.graph.pluginStatus.value)
    }
}
