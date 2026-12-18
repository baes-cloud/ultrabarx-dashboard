package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.EntityState
import cloud.baes.ultrabar.ha.toJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextTest {
    private fun player(title: String, pos: Int?) = EntityState(E.PLAYER, "playing", toJson(listOfNotNull("media_title" to title, pos?.let { "queue_position" to it }).toMap()) as JsonObject)
    private val sonos = toJson(listOf("A", "B", "C").map { mapOf("media_title" to it, "media_artist" to "X") }) as JsonArray
    private fun ma(cur: String) = toJson(mapOf("active" to true, "items" to 40, "current_index" to 2,
        "current_item" to mapOf("name" to cur), "next_item" to mapOf("name" to "After"))) as JsonObject

    @Test fun sonosQueueListsEverythingAndMarksThePlayingTrack() {
        val q = UpNextParser.parse(player("B", 2), sonos, null)
        assertEquals(listOf("A", "B", "C"), q.items.map { it.title })
        assertEquals(1, q.current)
        assertEquals(2, q.items[2].position) // sonos.play_queue counts from 0
    }

    @Test fun musicAssistantWinsOnlyWhileItIsPlaying() {
        assertEquals(listOf("B (Original Mix)", "After"), UpNextParser.parse(player("B", null), sonos, ma("B (Original Mix)")).items.map { it.title })
        assertEquals(3, UpNextParser.parse(player("B", 2), sonos, ma("Yesterday's track")).items.size)
    }

    @Test fun radioNeverShowsTheLeftoverSonosQueue() {
        val q = UpNextParser.parse(player("Gay FM", null), sonos, null)
        assertEquals(listOf("Gay FM"), q.items.map { it.title })
        assertNull(q.items[0].position)
        assertNotNull(q.note)
    }
}
