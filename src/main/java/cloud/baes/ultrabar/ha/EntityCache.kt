package cloud.baes.ultrabar.ha

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/** Last-known states, so the bar has something to show in the seconds before HA answers. */
interface EntityCache {
    suspend fun load(): EntityMap?
    suspend fun save(map: EntityMap)
}

/** Plain JSON file in the app's private storage. Holds states only, never the token. */
class FileEntityCache(private val file: File) : EntityCache {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(): EntityMap? = runCatching {
        if (!file.exists()) return null
        val root = json.parseToJsonElement(file.readText()).jsonObject
        root.mapValues { (id, el) ->
            val o = el.jsonObject
            EntityState(
                entityId = id,
                state = (o["s"] as? JsonPrimitive)?.contentOrNull ?: "unknown",
                attributes = o["a"] as? JsonObject ?: JsonObject(emptyMap()),
                lastChangedMs = (o["lc"] as? JsonPrimitive)?.longOrNull,
                lastUpdatedMs = (o["lu"] as? JsonPrimitive)?.longOrNull,
                stale = true,
            )
        }
    }.getOrNull()

    override suspend fun save(map: EntityMap) {
        runCatching {
            val root = buildJsonObject {
                for ((id, st) in map) put(id, buildJsonObject {
                    put("s", st.state)
                    put("a", st.attributes)
                    st.lastChangedMs?.let { put("lc", it) }
                    st.lastUpdatedMs?.let { put("lu", it) }
                })
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(root.toString())
            tmp.renameTo(file)
        }
    }
}
