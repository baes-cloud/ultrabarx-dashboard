package cloud.baes.ultrabar.ha

import android.util.Log
import cloud.baes.ultrabar.core.E
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject

/**
 * Offline stand-in for Home Assistant: a seeded copy of the Club's entities that reacts to
 * the app's calls locally. Nothing leaves the device, so the emulator, previews and
 * screenshot tests can press every button without moving a real light, blind or lock.
 */
open class DemoHa(seed: EntityMap = demoSeed()) : HaApi {
    private val _connection = MutableStateFlow(ConnState.DEMO)
    override val connection: StateFlow<ConnState> = _connection.asStateFlow()
    private val _entities = MutableStateFlow(seed)
    override val entities: StateFlow<EntityMap> = _entities.asStateFlow()
    private val _outcomes = MutableSharedFlow<CallOutcome>(extraBufferCapacity = 8)
    override val outcomes: SharedFlow<CallOutcome> = _outcomes.asSharedFlow()

    /** Every call made, newest last (tests read this). */
    val calls = mutableListOf<ServiceCall>()

    override fun start() {}
    override fun stop() {}
    override suspend fun fetchBytes(path: String): ByteArray? = null

    /** Every assist_pipeline/run request (tests read this). */
    val assistRequests = mutableListOf<JsonObject>()
    /** What the demo pipeline "hears" when audio ends; null = nothing (stt-no-text-recognized). */
    var demoTranscript: String? = "Turn on the neon"

    /** Pretend calendar for the info cube: a work day tomorrow and a birthday (relative to now). */
    override suspend fun callWithResponse(domain: String, service: String, entityIds: List<String>, data: Map<String, Any?>): JsonObject? {
        if (domain == "sonos" && service == "get_queue") return JsonObject(mapOf(E.PLAYER to toJson((1..20).map {
            mapOf("media_title" to listOf("Night Drive", "Glass Coast", "Harbour Lights", "Slow Tide", "Afterglow")[it % 5] + " $it", "media_artist" to "Demo Artist")
        })))
        if (domain != "calendar" || service != "get_events") return null
        val z = java.time.ZoneId.systemDefault()
        val tomorrow = java.time.LocalDate.now(z).plusDays(1)
        fun at(h: Int, m: Int) = tomorrow.atTime(h, m).atZone(z).toOffsetDateTime().toString()
        val work = JsonObject(mapOf("start" to toJson(at(8, 0)), "end" to toJson(at(16, 30)), "summary" to toJson("Studio standup")))
        val bday = JsonObject(mapOf("start" to toJson(tomorrow.toString()), "end" to toJson(tomorrow.plusDays(1).toString()), "summary" to toJson("Sam's birthday")))
        return JsonObject(mapOf("calendar.work" to JsonObject(mapOf("events" to toJson(listOf(work)))),
            "calendar.birthdays" to JsonObject(mapOf("events" to toJson(listOf(bday))))))
    }

    override suspend fun listPipelines(): List<PipelineInfo>? =
        listOf(PipelineInfo("demo-piks-cloud", "Piks"), PipelineInfo("demo-piks-local", "Piks (local)"))

    /**
     * A pretend Assist pipeline: run-start at once, counts the audio, and on end-of-audio
     * answers with a transcript and a reply. It never acts on what it heard, and has no TTS.
     */
    override fun startAssist(request: JsonObject, onEvent: (JsonObject) -> Unit): AssistRun {
        synchronized(assistRequests) { assistRequests += request }
        var bytes = 0L
        var open = true
        fun ev(type: String, data: JsonObject = JsonObject(emptyMap())) =
            JsonObject(mapOf("type" to toJson(type), "data" to data))
        onEvent(ev("run-start", JsonObject(mapOf("runner_data" to JsonObject(mapOf("stt_binary_handler_id" to toJson(1)))))))
        return object : AssistRun {
            override fun sendFrame(frame: ByteArray, length: Int): Boolean {
                if (!open) return false
                if (length > 1) { bytes += length - 1; return true }
                open = false
                val heard = demoTranscript
                if (bytes == 0L || heard == null) {
                    onEvent(ev("error", JsonObject(mapOf("code" to toJson("stt-no-text-recognized"), "message" to toJson("No text recognized")))))
                } else {
                    onEvent(ev("stt-end", JsonObject(mapOf("stt_output" to JsonObject(mapOf("text" to toJson(heard)))))))
                    onEvent(ev("intent-end", toJson(mapOf("intent_output" to mapOf("response" to mapOf("speech" to mapOf("plain" to mapOf("speech" to "Demo house: nothing real moved."))))) ) as JsonObject))
                    onEvent(ev("run-end"))
                }
                return true
            }
            override fun close() { open = false }
        }
    }

    fun set(id: String, state: String, vararg attrs: Pair<String, Any?>) {
        val old = _entities.value[id]
        val merged = (old?.attributes ?: JsonObject(emptyMap())) + attrs.associate { it.first to toJson(it.second) }
        put(EntityState(id, state, JsonObject(merged), System.currentTimeMillis(), System.currentTimeMillis()))
    }

    /** Like [set], with an explicit last-changed time (alert rules that need "unlocked for 6 min"). */
    fun setAt(id: String, state: String, changedMs: Long, vararg attrs: Pair<String, Any?>) {
        val old = _entities.value[id]
        val merged = (old?.attributes ?: JsonObject(emptyMap())) + attrs.associate { it.first to toJson(it.second) }
        put(EntityState(id, state, JsonObject(merged), changedMs, changedMs))
    }

    private fun put(st: EntityState) {
        _entities.value = _entities.value + (st.entityId to st)
    }

    private fun attr(id: String, vararg attrs: Pair<String, Any?>) {
        val old = _entities.value[id] ?: return
        set(id, old.state, *attrs)
    }

    override fun call(call: ServiceCall) {
        synchronized(calls) { calls += call }
        Log.i("DemoHa", "demo call ${call.domain}.${call.service} ${call.entityId ?: ""} ${call.data}")
        val id = call.entityId
        val m = _entities.value
        when ("${call.domain}.${call.service}") {
            "light.turn_on" -> id?.let {
                val d = call.data
                val bri = (d["brightness_pct"] as? Number)?.let { p -> Math.round(p.toDouble() * 255 / 100).toInt() }
                    ?: m[it]?.attrDouble("brightness")?.toInt() ?: 153
                val extra = buildList<Pair<String, Any?>> {
                    add("brightness" to bri)
                    d["hs_color"]?.let { hs -> add("hs_color" to hs); add("color_mode" to "hs") }
                    d["color_temp_kelvin"]?.let { k -> add("color_temp_kelvin" to k); add("color_mode" to "color_temp") }
                }
                set(it, "on", *extra.toTypedArray())
            }
            "light.toggle" -> id?.let { val on = m[it]?.isOn == true; set(it, if (on) "off" else "on", "brightness" to if (on) null else 153) }
            "media_player.media_play_pause" -> id?.let { set(it, if (m[it]?.state == "playing") "paused" else "playing") }
            "media_player.media_next_track", "media_player.media_previous_track" ->
                id?.let { attr(it, "media_title" to if (call.service.contains("next")) "Next one" else "Previous one", "media_position" to 0) }
            "script.${E.CLUB_TV_TOGGLE}" -> set(E.TV, if (E.clubTvOn(m)) "off" else "on")
            "script.${E.BED_TV_TOGGLE}" -> { val on = E.bedTvOn(m); E.BED_TV.forEach { set(it, if (on) "off" else "on") } }
            "script.${E.VOLUME_SCRIPT}" -> {
                // Like the real script: the entity goes to level, the other grouped rooms move by delta.
                val ent = call.data["entity"] as? String ?: E.PLAYER
                val lvl = (call.data["level"] as? Number)?.toDouble() ?: 0.0
                val delta = (call.data["delta"] as? Number)?.toDouble() ?: 0.0
                attr(ent, "volume_level" to lvl.coerceIn(0.0, 1.0))
                m[ent]?.attrStringList("group_members").orEmpty().filter { it != ent }.forEach { other ->
                    val cur = _entities.value[other]?.attrDouble("volume_level") ?: return@forEach
                    attr(other, "volume_level" to (Math.round((cur + delta).coerceIn(0.0, 1.0) * 100) / 100.0))
                }
            }
            "media_player.volume_set" -> id?.let { attr(it, "volume_level" to ((call.data["volume_level"] as? Number)?.toDouble() ?: 0.0).coerceIn(0.0, 1.0)) }
            "climate.set_temperature" -> id?.let { attr(it, "temperature" to call.data["temperature"]) }
            "climate.set_hvac_mode" -> id?.let { set(it, call.data["hvac_mode"] as? String ?: "off") }
            "climate.set_fan_mode" -> id?.let { attr(it, "fan_mode" to call.data["fan_mode"]) }
            "cover.set_cover_position" -> id?.let { attr(it, "current_position" to call.data["position"]) }
            "lock.unlock" -> id?.let { set(it, "unlocked") }
            "input_boolean.turn_on", "input_boolean.turn_off" -> id?.let { set(it, if (call.service == "turn_on") "on" else "off") }
            "input_boolean.toggle" -> id?.let { set(it, if (_entities.value[it]?.isOn == true) "off" else "on") }
            "script.turn_on" -> {} // blinds_hold, intercom_let_in: nothing to show in the demo
            "cover.open_cover" -> id?.let { attr(it, "current_position" to if (E.BLINDS.firstOrNull { b -> b.cover == it }?.inverted == true) 0 else 100) }
            "cover.close_cover" -> id?.let { attr(it, "current_position" to if (E.BLINDS.firstOrNull { b -> b.cover == it }?.inverted == true) 100 else 0) }
            "media_player.volume_up", "media_player.volume_down" -> {}
            "button.press" -> when (id) {
                E.LOCK_BUTTON -> set(E.LOCK, "locked")
                E.TV_ON, E.TV_PLEX -> set(E.TV, "on")
                "button.ultrabar_tv_off" -> set(E.TV, "off")
                E.ALARM_SNOOZE -> { set(E.ALARM_RINGING, "off"); set(E.ALARM_SNOOZE_TIMER, "active") }
                E.ALARM_STOP -> set(E.ALARM_RINGING, "off")
                E.LIGHTS_OFF -> E.LAMPS.forEach { set(it.light, "off") }
                // script.open_blinds / close_blinds move the Sofa (inverted) blind only.
                E.BLINDS_OPEN -> attr("cover.blinds", "current_position" to 0)
                E.BLINDS_CLOSE -> attr("cover.blinds", "current_position" to 100)
                else -> E.MIXES.firstOrNull { it.button == id }?.let { mix ->
                    set(E.PLAYER, "playing", "media_title" to mix.hint, "media_artist" to mix.name, "media_position" to 0,
                        "entity_picture" to "/demo/art/${mix.name}")
                }
            }
            "switch.turn_on", "switch.turn_off" -> {
                val room = E.ROOMS.firstOrNull { it.switch == id }
                if (room != null) {
                    val members = m[E.PLAYER]?.attrStringList("group_members").orEmpty().toMutableList()
                    if (call.service == "turn_on") { if (room.player !in members) members += room.player } else members -= room.player
                    attr(E.PLAYER, "group_members" to members)
                } else if (id == E.AUTOMATIONS_SWITCH) {
                    set(E.AUTOMATIONS, if (call.service == "turn_on") "on" else "off")
                }
            }
        }
    }

    companion object {
        private fun st(id: String, state: String, vararg attrs: Pair<String, Any?>): Pair<String, EntityState> =
            id to EntityState(id, state, JsonObject(attrs.associate { it.first to toJson(it.second) }), lastChangedMs = 0L)

        /** A plausible Thursday evening in the Club. Names match the live friendly names. */
        fun demoSeed(): EntityMap = mapOf(
            st(E.NIGHT, "off", "friendly_name" to "Bæo night"),
            st(E.MUSIC_FOLLOWS, "on", "friendly_name" to "Music follows me"),
            st(E.SONOS_UNGROUP, "unknown", "friendly_name" to "UltraBar Sonos ungroup"),
            st(E.QUIET_HOURS, "off", "friendly_name" to "Quiet hours"),
            st(E.PLAYER, "playing",
                "friendly_name" to "Club", "media_title" to "Welcome to Paradise", "media_artist" to "PDM",
                "media_album_name" to "Pride Dance Mix", "entity_picture" to "/demo/art/PDM", "volume_level" to 0.32, "media_duration" to 3600,
                "media_position" to 1440, "media_position_updated_at" to null,
                "group_members" to listOf(E.PLAYER, "media_player.unnamed_room_5")),
            st("media_player.unnamed_room_5", "playing", "friendly_name" to "Living Room", "volume_level" to 0.26),
            st("media_player.bedroom_sonos", "idle", "friendly_name" to "Bedroom", "volume_level" to 0.18),
            st("media_player.bathroom_sonos", "idle", "friendly_name" to "Bathroom", "volume_level" to 0.3),
            st("media_player.office_sonos", "idle", "friendly_name" to "Office", "volume_level" to 0.12),
            // Music Assistant's twins of the Sonos players (the browser plays through these), as live 2026-12-12.
            st("media_player.club_2", "playing", "friendly_name" to "Club", "app_id" to "music_assistant", "mass_player_type" to "player"),
            st("media_player.living_room", "idle", "friendly_name" to "Living Room", "app_id" to "music_assistant", "mass_player_type" to "player"),
            st("media_player.unnamed_room_7", "idle", "friendly_name" to "Bedroom", "app_id" to "music_assistant", "mass_player_type" to "player"),
            st("media_player.bathroom_2", "idle", "friendly_name" to "Office", "app_id" to "music_assistant", "mass_player_type" to "player"),
            st("media_player.play_2", "unavailable", "friendly_name" to "Bathroom"),
            st(E.CLIMATE, "cool", "friendly_name" to "Aircon", "temperature" to 22, "current_temperature" to 24.5,
                "fan_mode" to "auto", "hvac_modes" to listOf("cool", "heat", "fan_only", "dry", "heat_cool", "off"),
                "fan_modes" to listOf("quiet", "low", "medium", "high", "auto", "strong"), "target_temp_step" to 1),
            st(E.BALCONY_DOOR, "off", "friendly_name" to "club balcony door"),
            st("cover.blinds", "open", "friendly_name" to "Blinds", "current_position" to 25), // inverted: 75% open
            st("cover.sheer_blinds", "open", "friendly_name" to "Sheer blinds", "current_position" to 100),
            // supported_color_modes as the live lights report them.
            st(E.LAMPS[0].light, "on", "friendly_name" to "XMAS", "brightness" to 153, "supported_color_modes" to listOf("color_temp", "xy"),
                "color_mode" to "xy", "hs_color" to listOf(300, 100), "min_color_temp_kelvin" to 2000, "max_color_temp_kelvin" to 6535),
            st("light.art_group", "on", "friendly_name" to "Art Lights", "brightness" to 153, "supported_color_modes" to listOf("brightness")),
            st("light.tv_art_lights", "off", "friendly_name" to "TV Art lights", "supported_color_modes" to listOf("onoff")),
            st("light.neon", "on", "friendly_name" to "neon", "brightness" to 255, "supported_color_modes" to listOf("brightness")),
            st("light.couch", "off", "friendly_name" to "under couch", "supported_color_modes" to listOf("color_temp", "hs", "xy"),
                "min_color_temp_kelvin" to 15, "max_color_temp_kelvin" to 6535),
            st("light.downlights", "off", "friendly_name" to "Ceiling", "brightness" to 200, "supported_color_modes" to listOf("brightness")),
            st("light.kitchen_group", "off", "friendly_name" to "Kitchen", "brightness" to 180, "supported_color_modes" to listOf("brightness")),
            st(E.BED_TV[0], "off", "friendly_name" to "Bedroom TV"), st(E.BED_TV[1], "off", "friendly_name" to "Bedroom Google TV"),
            st("light.bedroom_lights", "off", "friendly_name" to "Bedroom lights"), st("light.bed_lamp_right", "off", "friendly_name" to "Bed lamp"),
            st("light.bathroom_downlights", "on", "friendly_name" to "Bathroom downlights"), st("light.bathroom_mirror_led", "on", "friendly_name" to "Bathroom mirror"),
            st("light.office_lights", "off", "friendly_name" to "Office lights"),
            st("light.bar_spotlights", "off", "friendly_name" to "Bar", "brightness" to 160, "supported_color_modes" to listOf("brightness")),
            st(E.TV, "on", "friendly_name" to "55\" The Serif", "source" to "Google TV"),
            st(E.LOCK, "locked", "friendly_name" to "Front Door Lock"),
            st(E.AUTOMATIONS, "on", "friendly_name" to "Light automations"),
            st(E.ALARM_RINGING, "off", "friendly_name" to "Work alarm ringing"),
            st(E.ALARM_SNOOZE_TIMER, "idle"),
            st(E.WORK_START, "2026-12-10T21:15:00+00:00"),
            st("sensor.work_alarm_1", "2026-12-10T19:50:00+00:00"), st("sensor.work_alarm_2", "2026-12-10T20:00:00+00:00"),
            st("sensor.work_alarm_wfh", "unavailable"), st(E.WORK_ALARMS_ENABLED, "on"), st(E.WORK_ALARMS_OFF_TODAY, "off"),
            st(E.PHONE_NEXT_ALARM, "2026-12-10T20:10:00+00:00"),
            st(E.WEATHER, "partlycloudy", "temperature" to 19, "friendly_name" to "Home"),
            st(E.HOUSE_STATUS, "ok"), st(E.ZIGBEE, "on"),
            st(E.LEAK, "off"), st(E.WASHER_DONE, "off"), st(E.INTRUDER, "off"), st(E.KEEP_UNLOCKED, "off"),
            st(E.UNLOCK_HOLD, "off"), st(E.TAG_GRACE, "off"), st(E.LOCK_UNLOCKED_ALARM, "off"), st(E.FRONT_DOOR_OPEN, "off"),
            st(E.AUTO_STAY, "off", "friendly_name" to "Auto stay"),
            st(E.DOORBELL, "2026-12-06T08:22:17.429+00:00", "event_type" to "call_ended", "friendly_name" to "Comelit intercom Doorbell"),
            st(E.DOORBELL_CAMERA, "idle", "friendly_name" to "Comelit intercom Entrance"),
            st(E.FRONT_DOOR_CAMERA, "idle", "friendly_name" to "BLE Proxy S3 Cam Front Door"),
            st(E.LET_IN_SCRIPT, "off", "friendly_name" to "Intercom let in"),
            st(E.MIRROR_BALL, "off", "friendly_name" to "Mirror ball"),
        ) + (E.MIXES.map { it.button } + E.SCENES.map { it.button } + E.TV_ACTIONS.map { it.button } +
            listOf(E.BLINDS_OPEN, E.BLINDS_CLOSE, E.BLINDS_TOGGLE, E.LIGHTS_OFF, E.LOCK_BUTTON, E.ALARM_SNOOZE, E.ALARM_STOP) +
            E.ROOMS.map { it.switch } + E.AUTOMATIONS_SWITCH).associateWith { EntityState(it, "unknown") }
    }
}
