package cloud.baes.ultrabar.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.baes.ultrabar.cube.CubeCard
import cloud.baes.ultrabar.cube.CubePackage
import cloud.baes.ultrabar.cube.CubeRenderer
import cloud.baes.ultrabar.cube.EventLine
import cloud.baes.ultrabar.cube.IdleView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The info cube's cards at the cube's real 240 x 240 px, plus a contact sheet. Output:
 * screenshots/cube/ (copied to ultrabarx/vivocube/cards-b9/). Text is sample text, not Bae's
 * calendar.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CubeCardsTest {
    private val r = CubeRenderer(ApplicationProvider.getApplicationContext())
    private val dir = File("screenshots/cube").apply { mkdirs() }

    private val cards = linkedMapOf(
        "1_idle" to CubeCard.Idle(IdleView("06:50", "Mon · house alarm", "Phone · Mon 07:10",
            listOf(EventLine("Tomorrow · all day", "Sam's birthday"), EventLine("Mon 08:00", "Studio standup")))),
        "1_idle_quiet" to CubeCard.Idle(IdleView(null, "No alarm set", null, emptyList())),
        "2_door" to CubeCard.Door,
        "3_alarm" to CubeCard.Alarm,
        "4_washer" to CubeCard.Washer("washer@1"),
        "5_alert_leak" to CubeCard.AlertCard("leak@1", "Water leak", "Leak sensor by the washing machine is wet", loud = true),
        "5_alert_door" to CubeCard.AlertCard("door@1", "Front door unlocked", "Unlocked for 12 min", loud = false),
        "6_done" to CubeCard.Done,
    )

    private fun save(b: Bitmap, name: String) = File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test fun renderEveryCard() {
        val shots = ArrayList<Bitmap>()
        for ((name, card) in cards) {
            val b = r.bitmap(card)
            assertEquals(240, b.width); assertEquals(240, b.height)
            save(b, name)
            shots += b
            // What actually goes to the cube encodes cleanly at the same size.
            val face = r.face(card)
            assertEquals(8 + 240 * 240 * 2, CubePackage.lvgl(face.normal).size)
            if (name == "2_door") {
                val pressed = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
                pressed.setPixels(face.pressed.argb, 0, 240, 0, 0, 240, 240)
                save(pressed, "2_door_pressed")
            }
        }
        // Contact sheet: 4 x 2 at 1:1 on the Night background.
        val gap = 16
        val sheet = Bitmap.createBitmap(4 * 240 + 5 * gap, 2 * 240 + 3 * gap, Bitmap.Config.ARGB_8888)
        Canvas(sheet).apply {
            drawColor(CubeRenderer.LINE)
            shots.forEachIndexed { i, b -> drawBitmap(b, (gap + (i % 4) * (240 + gap)).toFloat(), (gap + (i / 4) * (240 + gap)).toFloat(), Paint()) }
        }
        save(sheet, "0_contact_sheet")
    }
}
