package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.EntityState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

data class UpNextItem(val title: String, val artist: String?, /** 0-based place in the Sonos queue; null = can't be jumped to. */ val position: Int?)

/** What the Up next panel lists: [items] with the playing one at [current]. */
data class UpNext(val items: List<UpNextItem>, val current: Int, val subtitle: String, val note: String? = null)

/**
 * The player's queue (the Astrion remotes' list button, for the bar). Music Assistant tells HA only
 * the playing and the next track; a Sonos playlist, album or favourite has its whole queue. MA's is
 * used only while MA is what the speaker plays, because it keeps its last queue afterwards.
 */
object UpNextParser {
    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** The two name a track differently ("Bouncer" / "Bouncer (Original Mix)"), so one only has to contain the other. */
    fun sameTrack(a: String, b: String): Boolean {
        val x = a.trim().lowercase(); val y = b.trim().lowercase()
        return x.isNotEmpty() && y.isNotEmpty() && (x in y || y in x)
    }

    private fun maItem(o: JsonObject?): UpNextItem? {
        o ?: return null
        val media = o["media_item"] as? JsonObject
        val artists = (media?.get("artists") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.s("name") }.orEmpty()
        return UpNextItem(media?.s("name") ?: o.s("name") ?: return null, artists.joinToString(", ").ifEmpty { null }, null)
    }

    fun parse(player: EntityState?, sonos: JsonArray?, ma: JsonObject?): UpNext {
        val title = player?.attrString("media_title")?.takeIf { it.isNotBlank() && player.state in setOf("playing", "paused") }
            ?: return UpNext(emptyList(), 0, "", "Nothing is playing.")
        val cur = maItem(ma?.get("current_item") as? JsonObject)
        val active = (ma?.get("active") as? JsonPrimitive)?.booleanOrNull ?: true
        if (cur != null && active && sameTrack(cur.title, title)) {
            val at = (ma?.get("current_index") as? JsonPrimitive)?.intOrNull
            val total = (ma?.get("items") as? JsonPrimitive)?.intOrNull
            return UpNext(listOfNotNull(cur, maItem(ma?.get("next_item") as? JsonObject)), 0,
                if (at != null && total != null) "Track ${at + 1} of $total" else "Music Assistant",
                "Music Assistant only shares the next track.")
        }
        // No queue_position = radio, TV or a stream: any Sonos queue is left over from before.
        val pos = player.attrInt("queue_position")
        val list = sonos?.mapIndexedNotNull { i, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            o.s("media_title")?.let { UpNextItem(it, o.s("media_artist") ?: o.s("media_album_name"), i) }
        }.orEmpty()
        if (pos != null && list.isNotEmpty()) {
            val at = list.indexOfFirst { it.position == pos - 1 }.coerceAtLeast(0)
            return UpNext(list, at, "Track $pos of ${sonos!!.size}")
        }
        return UpNext(listOf(UpNextItem(title, player.attrString("media_artist") ?: player.attrString("media_album_name"), null)), 0, "", "This has no queue to show.")
    }
}
