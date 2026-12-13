package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.EntityState
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** B13: the TV's film shows (with its poster) when the Club is only playing the TV's sound. */
class ShownPlayerTest {
    private fun st(id: String, state: String, vararg a: Pair<String, String>) =
        EntityState(id, state, JsonObject(a.associate { it.first to JsonPrimitive(it.second) }))

    private val plex = st(E.VIDEO_PLAYERS[0], "playing", "media_content_type" to "movie", "media_title" to "Top Gun: Maverick (2022)")

    @Test fun clubOnTvShowsTheFilm() {
        val club = st(E.PLAYER, "playing", "source" to "TV", "media_title" to "TV")
        val shown = E.shownPlayer(mapOf(E.PLAYER to club, plex.entityId to plex))
        assertEquals(plex.entityId, shown?.entityId)
        assertEquals(true, E.isVideo(shown))
    }

    @Test fun musicOnTheClubWins() {
        val club = st(E.PLAYER, "playing", "media_title" to "Disco", "source" to "Music Assistant Queue")
        assertEquals(E.PLAYER, E.shownPlayer(mapOf(E.PLAYER to club, plex.entityId to plex))?.entityId)
    }

    @Test fun noFilmFallsBackToTheClub() {
        val club = st(E.PLAYER, "playing", "source" to "TV")
        assertEquals(E.PLAYER, E.shownPlayer(mapOf(E.PLAYER to club))?.entityId)
    }
}
