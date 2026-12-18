package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.EntityState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class HouseLineTest {
    private val now = 1_797_590_000_000L
    private fun house(items: String = "[]", ageMs: Long = 60_000) = E.HOUSE_STATUS to EntityState(E.HOUSE_STATUS, "ok",
        Json.parseToJsonElement("""{"checked":"${Instant.ofEpochMilli(now - ageMs)}","items":$items}""") as JsonObject)
    private fun lines(vararg e: Pair<String, EntityState>, conn: ConnState = ConnState.CONNECTED) =
        HouseLine.items(mapOf(*e), conn, now).map { it.level to it.text }

    @Test fun quietHouse() = assertEquals(listOf(LineLevel.OK to "all systems ok"), lines(house()))

    @Test fun worstFirstAndOwnEyes() = assertEquals(
        listOf(LineLevel.BAD to "mqtt offline", LineLevel.WARN to "ha backup 3d old", LineLevel.INFO to "washing done", LineLevel.INFO to "pi400: 9 updates"),
        lines(
            house("""[{"level":"info","text":"pi400: 9 updates"},{"level":"warn","text":"ha backup 3d old"}]"""),
            E.ZIGBEE to EntityState(E.ZIGBEE, "unavailable", lastChangedMs = now - 300_000),
            E.WASHER_DONE to EntityState(E.WASHER_DONE, "on", lastChangedMs = now),
        ))

    @Test fun briefBridgeDropIsIgnored() = assertEquals(listOf(LineLevel.OK to "all systems ok"),
        lines(house(), E.ZIGBEE to EntityState(E.ZIGBEE, "unavailable", lastChangedMs = now - 30_000)))

    @Test fun anOldOkIsNotTrusted() {
        assertEquals(listOf(LineLevel.INFO to "house status is stale"), lines(house(ageMs = 3_600_000)))
        assertEquals("the sensor is optional", listOf(LineLevel.OK to "all systems ok"), lines())
    }

    @Test fun offlineHidesEverythingElse() = assertEquals(listOf(LineLevel.BAD to "home assistant offline"),
        lines(house("""[{"level":"warn","text":"x"}]"""), conn = ConnState.DISCONNECTED))
}
