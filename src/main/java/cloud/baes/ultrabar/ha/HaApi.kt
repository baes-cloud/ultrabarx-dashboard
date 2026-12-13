package cloud.baes.ultrabar.ha

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** One HA entity's state, as subscribe_entities sends it. Attributes stay raw JSON. */
data class EntityState(
    val entityId: String,
    val state: String,
    val attributes: JsonObject = JsonObject(emptyMap()),
    /** Epoch millis of last_changed / last_updated (HA sends seconds). */
    val lastChangedMs: Long? = null,
    val lastUpdatedMs: Long? = null,
    /** From the disk cache, not yet confirmed by HA. Alerts ignore stale states. */
    val stale: Boolean = false,
) {
    val isOn: Boolean get() = state == "on"
    val isUnavailable: Boolean get() = state == "unavailable" || state == "unknown" && attributes["current_position"] == null

    val friendlyName: String get() = attrString("friendly_name") ?: entityId

    fun attrString(key: String): String? = (attributes[key] as? JsonPrimitive)?.contentOrNull
    fun attrDouble(key: String): Double? = (attributes[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
    fun attrInt(key: String): Int? = attrDouble(key)?.toInt()
    fun attrBool(key: String): Boolean? = (attributes[key] as? JsonPrimitive)?.booleanOrNull
    fun attrStringList(key: String): List<String> =
        (attributes[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
    fun attrDoubleList(key: String): List<Double> =
        (attributes[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull } ?: emptyList()
}

typealias EntityMap = Map<String, EntityState>

enum class ConnState { NOT_CONFIGURED, DEMO, DISCONNECTED, CONNECTING, AUTHENTICATING, CONNECTED, AUTH_FAILED, ERROR }

/** A service call the app makes. [label] is what a failure toast calls it. */
data class ServiceCall(
    val domain: String,
    val service: String,
    val entityId: String? = null,
    val data: Map<String, Any?> = emptyMap(),
    val label: String? = null,
)

data class CallOutcome(val call: ServiceCall, val ok: Boolean, val error: String? = null)

/** An Assist pipeline as HA lists it. */
data class PipelineInfo(val id: String, val name: String)

/** A running `assist_pipeline/run` on the HA socket. */
interface AssistRun {
    /**
     * Sends one binary audio frame: `frame[0]` is the run's stt_binary_handler_id, then PCM,
     * [length] bytes in all. A frame of just the handler byte means end of audio.
     * False if the socket the run was started on is gone.
     */
    fun sendFrame(frame: ByteArray, length: Int): Boolean
    /** Stops routing its events here (HA ends the run on its side). */
    fun close()
}

/**
 * What the app needs from Home Assistant. The real [HaClient] and the offline [DemoHa]
 * both implement it, so the emulator and screenshot tests never touch the real house.
 */
interface HaApi {
    val connection: StateFlow<ConnState>
    val entities: StateFlow<EntityMap>
    /** Failures (and refusals while offline), for a toast. */
    val outcomes: SharedFlow<CallOutcome>

    fun start()
    fun stop()
    fun call(call: ServiceCall)
    /** Bytes of an HA-relative or absolute image URL (album art); token only sent to HA itself. */
    suspend fun fetchBytes(path: String): ByteArray?
    fun onNetworkAvailable() {}

    /**
     * Starts `assist_pipeline/run` ([request] holds everything but the message id). Pipeline
     * events (run-start, stt-end, intent-end, tts-end, run-end, error) go to [onEvent], on
     * whatever thread the socket uses. Null when not connected.
     */
    fun startAssist(request: JsonObject, onEvent: (JsonObject) -> Unit): AssistRun? = null

    /** `assist_pipeline/pipeline/list`, or null if HA can't be asked right now. */
    suspend fun listPipelines(): List<PipelineInfo>? = null

    /**
     * A read-only service call that returns data (`return_response`, e.g. calendar.get_events).
     * The `response` object, or null if HA can't be asked or refused.
     */
    suspend fun callWithResponse(domain: String, service: String, entityIds: List<String>, data: Map<String, Any?> = emptyMap()): JsonObject? = null

    /**
     * A generic request/response WS command (B10: `media_player/browse_media`, `media_player/search_media`,
     * `get_states`). [msg] holds everything but the id. The reply's `result`, or null if HA can't be
     * asked, refused or did not answer in [timeoutMs].
     */
    suspend fun command(msg: JsonObject, timeoutMs: Long = 8_000): JsonElement? = null
}

/** JSON helper: plain Kotlin values to JsonElement for service data. */
internal fun toJson(v: Any?): JsonElement = when (v) {
    null -> kotlinx.serialization.json.JsonNull
    is JsonElement -> v
    is Boolean -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is String -> JsonPrimitive(v)
    is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
    is Iterable<*> -> JsonArray(v.map { toJson(it) })
    is Array<*> -> JsonArray(v.map { toJson(it) })
    else -> JsonPrimitive(v.toString())
}
