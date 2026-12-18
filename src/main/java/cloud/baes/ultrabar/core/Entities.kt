package cloud.baes.ultrabar.core

/**
 * Every HA entity the bar reads or calls, in one place. `button.ultrabar_*` and
 * `switch.ultrabar_*` come from `ha/ultrabar.yaml` (entity ids are HA's slugs of the names
 * there). Parameterised moves (volume level, setpoint, blind stops, light steps) call the
 * underlying services directly, the same calls the Club knob makes. Read from the live
 * system 2026-12-10.
 */
object E {
    const val NIGHT = "binary_sensor.baeo_night"

    // Media
    const val PLAYER = "media_player.club"
    const val VOLUME_SCRIPT = "rotary_volume" // script.rotary_volume {entity, level, delta}
    /** script.long_music (the remotes' Music hold): stops a ringing work alarm, unjoins the other rooms, Club Sonos to TV input. */
    const val SONOS_TV_SCRIPT = "long_music"
    const val PLAYLIST_TIMEOUT_MS = 12_000L
    /** BÆOLINK (as on the Astrion Zones tab): music follows Bae from room to room. */
    const val MUSIC_FOLLOWS = "input_boolean.music_follows_me"
    /** script.ungroup_sonos via the package button: every room leaves the Club. */
    const val SONOS_UNGROUP = "button.ultrabar_sonos_ungroup"
    /** Quiet hours (VIC noise rules, packages/noise): the bar's own chimes play softer. */
    const val QUIET_HOURS = "binary_sensor.quiet_hours"

    /** [short] is what the bar shows (Bae, 2026-12-18: "Living Rm" so the text can be larger); [name] matches MA/HA. */
    data class Room(val name: String, val player: String, val switch: String, val short: String = name)
    val ROOMS = listOf(
        Room("Living Room", "media_player.unnamed_room_5", "switch.ultrabar_sonos_living_room", short = "Living Rm"),
        Room("Bedroom", "media_player.bedroom_sonos", "switch.ultrabar_sonos_bedroom"),
        Room("Bathroom", "media_player.bathroom_sonos", "switch.ultrabar_sonos_bathroom"),
        Room("Office", "media_player.office_sonos", "switch.ultrabar_sonos_office"),
    )

    data class Mix(val name: String, val button: String, val hint: String)
    val MIXES = listOf(
        Mix("PDM", "button.ultrabar_play_pdm", "Welcome to Paradise"),
        Mix("DFP", "button.ultrabar_play_dfp", "Dimitri"),
        Mix("Disco", "button.ultrabar_play_disco", "mix"),
        Mix("MOS", "button.ultrabar_play_mos", "Ministry"),
        Mix("GAY", "button.ultrabar_play_dj", "mix"),
        Mix("Trap", "button.ultrabar_play_trap", "mix"),
    )

    /**
     * Music Assistant players the media browser plays to (B10), as seen 2026-12-12. Only subscribed to:
     * browser/MaRooms maps rooms by friendly name + app_id, never by these slugs (Office = bathroom_2).
     */
    val MA_PLAYERS = listOf("media_player.club_2", "media_player.living_room", "media_player.unnamed_room_7", "media_player.bathroom_2", "media_player.play_2")

    // Climate
    const val CLIMATE = "climate.aircon"
    const val AIRCON_TOGGLE_SCRIPT = "long_aircon" // script.long_aircon: climate.toggle on climate.aircon
    const val BALCONY_DOOR = "binary_sensor.club_balcony_door"
    const val SETPOINT_MIN = 16.0
    const val SETPOINT_MAX = 32.0

    // Disco / mirror ball
    const val MIRROR_BALL = "fan.mirror_ball"

    // Blinds. cover.blinds (Sofa, blackout) reports inverted: HA position 0 = physically open.
    data class Blind(val name: String, val cover: String, val inverted: Boolean)
    val BLINDS = listOf(
        Blind("Blackout", "cover.blinds", inverted = true),
        Blind("Sheer", "cover.sheer_blinds", inverted = false),
    )
    val BLIND_STOPS = listOf(0, 25, 50, 75, 100) // open %
    const val BLINDS_OPEN = "button.ultrabar_blinds_open"
    const val BLINDS_CLOSE = "button.ultrabar_blinds_close"
    const val BLINDS_TOGGLE = "button.ultrabar_blinds_toggle" // script.club_blinds_all (inverted Sofa blind toggle)
    const val BLINDS_HOLD_SCRIPT = "blinds_hold" // script.blinds_hold: start, or stop if moving

    // Lights
    data class Lamp(val name: String, val light: String)
    val LAMPS = listOf(
        Lamp("XMAS", "light.xmas_group"),
        Lamp("Art", "light.art_group"),
        Lamp("TV art", "light.tv_art_lights"),
        Lamp("Neon", "light.neon"),
        Lamp("Couch", "light.couch"),
        Lamp("Ceiling", "light.downlights"),
        Lamp("Kitchen", "light.kitchen_group"),
        Lamp("Bar", "light.bar_spotlights"),
    )
    /** [LAMPS] from here on are the Kitchen and Bar, past the divider on the Lights page. */
    const val CLUB_LAMPS = 6

    /**
     * The other rooms' tiles on the Lights page (Bae, 2026-12-18): lit while anything in [lights] is
     * on; a tap turns those off and never turns anything on. One entry per thing you'd call a light
     * (a group counts once), so the number on the tile makes sense. No backlights or proxy LEDs.
     */
    data class LightArea(val name: String, val lights: List<String>)
    val LIGHT_AREAS = listOf(
        LightArea("Bedroom", listOf("light.bedroom_lights", "light.bed_lamp_left", "light.bed_lamp_right", "light.bedroom_candles", "light.bedroom_led", "light.bedroom_cupboard")),
        LightArea("Bathroom", listOf("light.bathroom_downlights", "light.bathroom_mirror_led", "light.bathroom_lights", "light.bathroom_lights_2")),
        LightArea("Office", listOf("light.office_lights", "light.hue_lightstrip_1", "light.wardrobes")),
    )
    data class Scene(val name: String, val button: String)
    // Only scenes that never turn on light.downlights (scene.white removed).
    val SCENES = listOf(
        Scene("Bae", "button.ultrabar_scene_bae"),
        Scene("Tokyo", "button.ultrabar_scene_tokyo"),
        Scene("Miami", "button.ultrabar_scene_miami"),
        Scene("Santorini", "button.ultrabar_scene_santorini"),
        Scene("Soho", "button.ultrabar_scene_soho"),
        Scene("Night", "button.ultrabar_scene_night"),
    )
    const val LIGHTS_OFF = "button.ultrabar_lights_off"
    /**
     * Real lights outside the Club (Kitchen, Bedroom, Office, Bathroom; no display backlights or
     * proxy LEDs). Checked against HA areas 2026-12-18: light.office_all covers the office dimmer,
     * Hue lightstrip 1 and the wardrobe lights; the bathroom's 2-channel USB lights are not in
     * light.bathroom_all, so they are listed on their own.
     */
    val NON_CLUB_LIGHTS = listOf(
        "light.kitchen_group",
        "light.kitchen_console_candles",
        "light.kitchen_art",
        "light.bedroom_lights",
        "light.bedlamps",
        "light.bedroom_led",
        "light.bedroom_cupboard",
        "light.office_all",
        "light.bathroom_all",
        "light.bathroom_lights",
        "light.bathroom_lights_2",
    )
    const val LIGHT_STEP_SCRIPT = "rotary_light_step" // script.rotary_light_step {area, step}
    const val LIGHT_AREA = "club"

    // TV
    const val TV = "media_player.55_the_serif_3"
    /**
     * What's on the TV, with a poster (B13): Plex's own player first (titles, episode, poster),
     * then the Cast view of the TV. Shown instead of the Club speaker when the Club is just
     * playing the TV's sound, so the bar shows the film, not a "C".
     */
    val VIDEO_PLAYERS = listOf("media_player.plex_plex_for_android_tv_tv", "media_player.the_club_tv")

    /** The player to show and control: the video on the TV when the Club is on the TV input (or idle), else the Club. */
    fun shownPlayer(e: Map<String, cloud.baes.ultrabar.ha.EntityState>): cloud.baes.ultrabar.ha.EntityState? {
        val club = e[PLAYER]
        val clubOnTv = club?.attrString("source") == "TV" || club?.attrString("media_title") == "TV" ||
            club?.state !in setOf("playing", "paused")
        if (clubOnTv) VIDEO_PLAYERS.firstNotNullOfOrNull { id -> e[id]?.takeIf { it.state == "playing" || it.state == "paused" } }?.let { return it }
        return club
    }

    fun isVideo(mp: cloud.baes.ultrabar.ha.EntityState?): Boolean =
        mp?.attrString("media_content_type") in setOf("movie", "tvshow", "episode", "video")
    data class TvAction(val name: String, val button: String)
    val TV_ACTIONS = listOf(
        TvAction("TV on", "button.ultrabar_tv_on"),
        TvAction("ABC", "button.ultrabar_tv_abc_iview"),
        TvAction("Plex", "button.ultrabar_tv_plex"),
        TvAction("BBC", "button.ultrabar_tv_bbc_news"),
    )
    /** The two TVs: the same power scripts as the Astrion remotes (Samsung and Google TV together). */
    const val CLUB_TV_TOGGLE = "club_tv_power_toggle"
    const val BED_TV_TOGGLE = "bedroom_tv_power_toggle"
    /** The bedroom Samsung, then its Google TV over the remote protocol and over adb. */
    val BED_TV = listOf("media_player.bedroom_tv", "media_player.bedroom_tv_cast", "media_player.bedroom_android_tv")
    private val TV_LIVE = setOf("on", "playing", "paused", "idle")
    /** Same test as the bedroom script makes, so the tile shows what a tap will do. */
    fun bedTvOn(e: Map<String, cloud.baes.ultrabar.ha.EntityState>): Boolean = BED_TV.any { e[it]?.state in TV_LIVE }
    fun clubTvOn(e: Map<String, cloud.baes.ultrabar.ha.EntityState>): Boolean =
        e[TV]?.state.let { it != null && it !in setOf("off", "unavailable", "unknown", "standby") }
    const val TV_ON = "button.ultrabar_tv_on"
    const val TV_PLEX = "button.ultrabar_tv_plex"
    /** Cold-TV wake + Plex deep link entities (configured in Settings or import.json). */
    const val PLEX_ADB = "media_player.living_room_android_tv"
    const val PLEX_TV = "media_player.living_room_tv_remote"
    const val PLEX_PLAY = "media_player.plex_plex_for_android_tv_tv"

    // Door lock: lock by tap (package button), unlock only by an on-screen hold (lock.unlock).
    const val LOCK = "lock.front_door"
    const val LOCK_BUTTON = "button.ultrabar_lock_door"
    const val UNLOCK_HOLD_MS = 1_500L

    const val AUTOMATIONS = "input_boolean.light_automations"
    const val AUTOMATIONS_SWITCH = "switch.ultrabar_light_automations"

    // Work alarm (was the Club knob's popup)
    const val ALARM_RINGING = "input_boolean.work_alarm_ringing"
    const val ALARM_SNOOZE_TIMER = "timer.work_alarm_snooze"
    const val WORK_START = "sensor.work_start"
    const val ALARM_SNOOZE = "button.ultrabar_alarm_snooze"
    const val ALARM_STOP = "button.ultrabar_alarm_stop"
    /** packages/work_alarms.yaml: the three alarm times, master switch and "off for today" (B9 info cube). */
    val WORK_ALARMS = listOf("sensor.work_alarm_1", "sensor.work_alarm_2", "sensor.work_alarm_wfh")
    const val WORK_ALARMS_ENABLED = "input_boolean.work_alarms_enabled"
    const val WORK_ALARMS_OFF_TODAY = "input_boolean.work_alarms_off_today"
    /** The phone's own next alarm (companion app). HA can show it but cannot dismiss it. */
    const val PHONE_NEXT_ALARM = "sensor.phone_next_alarm"

    // VivoCube info cube (B9): HA side in ha/ultrabar_cube.yaml.
    /** Gated let-in: refuses unless the intercom rang in the last 60 s, logs every request, then script.intercom_let_in. */
    const val CUBE_LET_IN = "script.ultrabar_cube_let_in"
    /** Gated alarm stop: only while the work alarm rings or is snoozed, then script.work_alarm_stop. */
    const val CUBE_ALARM_STOP = "script.ultrabar_cube_alarm_stop"
    /** Calendars shown on the idle card. */
    val CUBE_CALENDARS = listOf("calendar.work", "calendar.family", "calendar.birthdays", "calendar.holidays")

    // Screensaver
    const val WEATHER = "weather.forecast_home"
    /** Party mode: keeps the screen awake while active. */
    const val AUTO_STAY = "input_boolean.auto_stay"

    // Alerts overlay (see Alerts.kt for the rules)
    const val LEAK = "binary_sensor.laundry_water_leak"
    /** One line on how the house is doing, posted by your own monitoring (see [HouseLine]). */
    const val HOUSE_STATUS = "sensor.house_status"
    /** Zigbee2MQTT's own bridge state: off = Z2M down, unavailable = the broker is. */
    const val ZIGBEE = "binary_sensor.zigbee2mqtt_bridge_connection_state"
    const val WASHER_DONE = "input_boolean.washer_done"
    /** Building intercom event. State = time of the last event; attribute event_type ring / internal_call / call_ended. */
    const val DOORBELL = "event.comelit_intercom_doorbell_2"
    const val DOORBELL_CAMERA = "camera.comelit_intercom_entrance"
    /** Front door camera. */
    const val FRONT_DOOR_CAMERA = "camera.front_door"
    /** Releases the elevator, then the main door (HA script). On-screen hold only. */
    const val LET_IN_SCRIPT = "script.intercom_let_in"
    const val INTRUDER = "input_boolean.intruder_alert_active"
    const val KEEP_UNLOCKED = "input_boolean.front_door_keep_unlocked"
    const val UNLOCK_HOLD = "input_boolean.front_door_unlock_hold"
    const val TAG_GRACE = "input_boolean.front_door_tag_grace"
    const val LOCK_UNLOCKED_ALARM = "binary_sensor.front_door_unlocked_alarm"
    const val FRONT_DOOR_OPEN = "binary_sensor.front_door_open"
    /** HA auto-locks after 30 s to 10 min; 5 min unlocked means that didn't happen. */
    const val DOOR_UNLOCKED_ALERT_MS = 5 * 60_000L

    /** What subscribe_entities is limited to. */
    val WATCH: Set<String> by lazy {
        buildSet {
            add(NIGHT); add(MUSIC_FOLLOWS); add(SONOS_UNGROUP); add(QUIET_HOURS); add(PLAYER); add(CLIMATE); add(BALCONY_DOOR); add(MIRROR_BALL); add(TV); add(LOCK)
            add(AUTOMATIONS); add(ALARM_RINGING); add(ALARM_SNOOZE_TIMER); add(WORK_START); add(WEATHER); add(AUTO_STAY)
            add(HOUSE_STATUS); add(ZIGBEE); add(LEAK); add(WASHER_DONE); add(DOORBELL); add(INTRUDER); add(KEEP_UNLOCKED)
            add(UNLOCK_HOLD); add(TAG_GRACE); add(LOCK_UNLOCKED_ALARM); add(FRONT_DOOR_OPEN)
            add(DOORBELL_CAMERA); add(FRONT_DOOR_CAMERA); add(LET_IN_SCRIPT)
            ROOMS.forEach { add(it.player); add(it.switch) }
            MIXES.forEach { add(it.button) }
            BLINDS.forEach { add(it.cover) }
            add(BLINDS_OPEN); add(BLINDS_CLOSE); add(BLINDS_TOGGLE)
            LAMPS.forEach { add(it.light) }
            LIGHT_AREAS.forEach { addAll(it.lights) }
            SCENES.forEach { add(it.button) }
            add(LIGHTS_OFF)
            TV_ACTIONS.forEach { add(it.button) }
            addAll(BED_TV)
            add(LOCK_BUTTON); add(AUTOMATIONS_SWITCH); add(ALARM_SNOOZE); add(ALARM_STOP)
            addAll(WORK_ALARMS); add(WORK_ALARMS_ENABLED); add(WORK_ALARMS_OFF_TODAY); add(PHONE_NEXT_ALARM)
            add(CUBE_LET_IN); add(CUBE_ALARM_STOP)
            addAll(VIDEO_PLAYERS)
            add(PLEX_ADB); add(PLEX_TV)
            addAll(MA_PLAYERS)
        }
    }
}
