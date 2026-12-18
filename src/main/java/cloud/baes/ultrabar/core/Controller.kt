package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.EntityMap
import cloud.baes.ultrabar.ha.HaApi
import cloud.baes.ultrabar.ha.ServiceCall
import cloud.baes.ultrabar.input.Gesture
import cloud.baes.ultrabar.input.KeyGestures
import cloud.baes.ultrabar.input.KeyId
import cloud.baes.ultrabar.input.Module
import cloud.baes.ultrabar.input.ModuleEvent
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Page(val label: String) { MEDIA("Media"), CLIMATE("Climate"), BLINDS("Blinds"), LIGHTS("Lights"), TV("TV"), APPS("Apps") }

/** What the screen shows that isn't HA state. HA state is read straight from the entity map. */
data class UiState(
    val page: Page = Page.MEDIA,
    /** Playlists picker (knob hold): index into [E.MIXES], null = closed. */
    val pickIndex: Int? = null,
    val selectedBlind: Int = 0,
    /** Blind targets in open %, by index into [E.BLINDS], while a move is pending. */
    val blindTargets: Map<Int, Int> = emptyMap(),
    /** Setpoint being dialled in, before HA confirms it. */
    val setpoint: Double? = null,
    /** Volume being dialled in (0..1), before HA confirms it. */
    val volume: Double? = null,
    val toast: String? = null,
    val screensaver: Boolean = false,
    /** Screen off (SenseCube double tap): black, backlight down, until the next touch, turn, key or tap. Implies [screensaver]. */
    val screenOff: Boolean = false,
    val sceneIndex: Int = -1,
    val lastMix: Int? = null,
    val settingsOpen: Boolean = false,
    /** Alerts to show, most urgent first (dismissed ones already removed). */
    val alerts: List<Alert> = emptyList(),
    /** PIN pad in front of Settings, null = closed. */
    val pin: PinPrompt? = null,
    /** Volume popup (room dials over the page), shown by a knob turn on Media or TV (Sonos). */
    val volumeShown: Boolean = false,
    /** What the knob moves while the popup shows: null = the whole group, else an index into [E.ROOMS]. */
    val volumeRoom: Int? = null,
    /** Per-room volume being dialled in (0..1), by index into [E.ROOMS], before HA confirms it. */
    val roomVolumes: Map<Int, Double> = emptyMap(),
    /** Light popup (long press on a lamp tile, B8): index into [E.LAMPS], null = closed. */
    val lightPopup: Int? = null,
    /** The Up next panel (the player's list button) over the Media page. */
    val queueShown: Boolean = false,
    /** What it lists; null = still asking. */
    val queue: UpNext? = null,
    /** What the popup is sending, shown until HA catches up. */
    val lightEdit: LightEdit = LightEdit(),
)

enum class PinMode { SET, CONFIRM, ENTER }

data class PinPrompt(val mode: PinMode, val entered: String = "", val message: String? = null, val first: String = "")

/** Push-to-talk, implemented by VoiceSession (kept as an interface so tests can fake it). */
interface VoiceControl {
    val busy: Boolean
    fun pttStart()
    fun pttStop()
    fun cancel()
}

/** Plays an alert sound (ToneGenerator on the bar, a list in tests). */
fun interface AlertSounds {
    fun play(sound: AlertSound)
}

/**
 * The bar's brain: key map, pages, idle return, debounced sends. UI taps and module events
 * both land here, so the emulator keyboard and the real KnobKey/DotKey behave the same.
 * Plain Kotlin on a coroutine scope (Main on the device, a test scope in unit tests).
 *
 * Key map (PLAN.md):
 *  KnobKey turn  = the thing this page is about: volume (Media, Apps), setpoint (Climate),
 *                  blind stops (Blinds), brightness of lamps already on (Lights), TV volume (TV)
 *  KnobKey push  = play/pause, double = next, triple = previous, hold = Playlists
 *                  (Blinds page: hold = script.blinds_hold). While the work alarm rings:
 *                  push = snooze, hold = stop.
 *  DotKey big pill     = next page, hold = Media (from another app it brings the bar back)
 *  DotKey small top    = hold = push-to-talk Assist, double = Plex, tap = TV on (One Touch Play + Google TV)
 *  DotKey small bottom = next scene, hold = all lights off
 *  The mapping itself is [KeyMap]; this class carries the actions out.
 *  The door is never unlocked from a hardware key: only an on-screen hold does that.
 *  While the screensaver shows, the first touch, turn or knob push only wakes the bar. DotKey
 *  presses wake it AND act (Bae, 2026-12-18): their actions don't depend on what's on screen.
 *  With the screen turned off on purpose, every key only wakes.
 */
class Controller(
    private val scope: CoroutineScope,
    private val ha: HaApi,
    private val settings: StateFlow<Settings>,
    private val clock: () -> Long = { System.currentTimeMillis() },
    var voice: VoiceControl? = null,
    var sounds: AlertSounds? = null,
    /** Settings PIN; null = no PIN (screenshot tests). */
    var pinLock: PinLock? = null,
) {
    companion object {
        const val TOAST_MS = 1_600L
        const val VOLUME_STEP = 0.02
        /** Streaming throttle interval while turning the knob or dragging a volume arc. */
        const val VOLUME_SEND_MS = 230L
        /** The volume popup hides this long after the last knob turn or tap, then goes back to the group. */
        const val VOLUME_POPUP_MS = 6_000L
        const val TICK_MS = 1_000L
        /** v1.2.0: Climate and Blinds share one page (Page.BLINDS = that page with the knob on the blinds). */
        val CYCLE = listOf(Page.MEDIA, Page.CLIMATE, Page.LIGHTS, Page.TV)
        /** A swipe in from the left edge: how far in it may start, and how far it must travel. */
        const val EDGE_START_DP = 28f
        const val EDGE_TRAVEL_DP = 70f
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Asks the app to bring MainActivity to the front (a key pressed while another app shows). */
    private val _foreground = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val foregroundRequests: SharedFlow<Unit> = _foreground.asSharedFlow()

    @Volatile private var lastInteraction = clock()
    /** Time of the last touch, key or turn (MQTT ultrabar/last_used). */
    private val _interactions = MutableStateFlow(lastInteraction)
    val interactions: StateFlow<Long> = _interactions.asStateFlow()
    private val ents: EntityMap get() = ha.entities.value

    private val gestures = KeyGestures(scope, { KeyMap.maxTaps(it, keyContext(background = false)) }, ::onGesture, clock = clock)
    /** Keys whose press woke the screensaver: their gesture is swallowed until they go up. */
    private val swallowUntilUp = HashSet<KeyId>()
    /** The key whose hold started push-to-talk, so its release can stop it. */
    private var voiceKey: KeyId? = null
    private val alertBook = AlertBook()

    /**
     * The media browser on the Media page (B10). Set by the app graph and the tests; null = no browser
     * (the Sets tile and Library chip then do nothing).
     */
    var browser: cloud.baes.ultrabar.browser.MediaBrowser? = null
        set(b) {
            field = b
            if (b == null) return
            b.toast = ::toast
            b.onClosed = { touch() }
            scope.launch { ha.entities.collect { b.updateRooms(it) } }
        }

    val browserOpen: Boolean get() = browser?.isOpen == true && _state.value.page == Page.MEDIA

    /** The Plex browser on the TV page (B14). Set by the app graph and tests; null = no browser. */
    var plex: cloud.baes.ultrabar.plex.PlexBrowser? = null
        set(p) {
            field = p
            if (p == null) return
            p.toast = ::toast
            p.onClosed = { touch() }
        }

    val plexOpen: Boolean get() = plex?.isOpen == true && _state.value.page == Page.TV

    /** Sets tile (at Sets > Newest) or the Library chip (the root). */
    fun openBrowser(at: cloud.baes.ultrabar.browser.Level = cloud.baes.ultrabar.browser.Level.Root) {
        touch()
        val b = browser ?: return
        hideVolume()
        plex?.hide()
        _state.update { it.copy(page = Page.MEDIA, pickIndex = null, lightPopup = null, queueShown = false) }
        b.open(at)
    }

    fun closeBrowser() { touch(); browser?.close() }

    /** Opens the Plex browser on the TV page (default: On Deck shelves). */
    fun openPlex(at: cloud.baes.ultrabar.plex.PlexLevel = cloud.baes.ultrabar.plex.PlexLevel.Shelves()) {
        touch()
        val p = plex ?: return
        hideVolume()
        browser?.hide()
        _state.update { it.copy(page = Page.TV, pickIndex = null, lightPopup = null, queueShown = false) }
        p.open(at)
    }

    fun closePlex() { touch(); plex?.close() }

    private fun keyContext(background: Boolean, id: KeyId? = null): KeyContext {
        val st = _state.value
        return KeyContext(
            page = st.page, pickerOpen = st.pickIndex != null, alarmRinging = alarmRinging, background = background,
            voicePtt = settings.value.voicePtt, voiceHeld = id != null && voiceKey == id,
            browserOpen = browserOpen, browserRecent = browser?.recentlyOpen() == true,
            lightPopupOpen = st.lightPopup != null,
            plexOpen = plexOpen, plexRecent = plex?.recentlyOpen() == true,
        )
    }

    init {
        scope.launch { ha.outcomes.collect { o -> if (!o.ok) toast("Didn't work: ${o.call.label ?: describe(o.call)} (${o.error})") } }
        scope.launch { ha.entities.map { Alerts.active(it, clock()) }.distinctUntilChanged().collect { evaluateAlerts() } }
        scope.launch {
            while (isActive) {
                delay(TICK_MS)
                tick()
            }
        }
    }

    fun attach(events: Flow<ModuleEvent>) {
        scope.launch { events.collect { onModuleEvent(it) } }
    }

    // ---- derived state ----------------------------------------------------------------------

    val alarmRinging: Boolean get() = ents[E.ALARM_RINGING]?.isOn == true
    val night: Boolean get() = ents[E.NIGHT]?.isOn == true

    fun blindOpenPct(i: Int): Int? {
        val b = E.BLINDS[i]
        val pos = ents[b.cover]?.attrDouble("current_position") ?: return null
        val p = pos.roundToInt().coerceIn(0, 100)
        return if (b.inverted) 100 - p else p
    }

    // ---- module events ----------------------------------------------------------------------

    fun onModuleEvent(e: ModuleEvent) {
        if (e is ModuleEvent.Sense) return // MQTT reads SenseCube events straight off the bus
        if (e.background && !settings.value.keysInBackground) return
        val asleep = _state.value.screensaver
        when (e) {
            is ModuleEvent.Rotate -> {
                touch()
                if (!asleep) onRotate(e.delta, e.background)
            }
            is ModuleEvent.Key -> {
                val id = KeyId(e.module, e.key)
                val wakeOnly = asleep && (e.module != Module.DOT_KEY || _state.value.screenOff)
                if (e.down && wakeOnly) { swallowUntilUp += id; touch(); return }
                if (id in swallowUntilUp) { if (!e.down) swallowUntilUp -= id; touch(); return }
                touch()
                gestures.onKey(e)
            }
            is ModuleEvent.Sense -> {}
        }
    }

    /** Resets gesture state after a module reconnect (a lost key-up must not leave a key dead). */
    fun resetKeys() {
        gestures.reset()
        swallowUntilUp.clear()
        if (voiceKey != null) { voiceKey = null; voice?.pttStop() }
    }

    private fun onGesture(id: KeyId, g: Gesture, background: Boolean) {
        touch()
        val st = _state.value
        // Hardware keys never fire HA actions behind the Settings screen or PIN pad.
        if ((st.settingsOpen || st.pin != null) && !background) {
            if (voiceKey == id && g == Gesture.HoldEnd) voiceStop()
            return
        }
        val ctx = keyContext(background, id)
        when (val a = KeyMap.map(id, g, ctx)) {
            BarAction.None -> {}
            BarAction.PlayPause -> playPause()
            BarAction.Next -> mediaCall("media_next_track", "Next")
            BarAction.Previous -> mediaCall("media_previous_track", "Previous")
            BarAction.OpenPlaylists -> openPlaylists()
            BarAction.ClosePlaylists -> closePlaylists()
            is BarAction.PlayMix -> playMix(if (a.index < 0) st.pickIndex ?: 0 else a.index)
            BarAction.BlindsHold -> blindsHold()
            BarAction.AlarmSnooze -> alarmSnooze()
            BarAction.AlarmStop -> alarmStop()
            BarAction.NextPage -> cyclePage()
            is BarAction.Media -> { selectPage(Page.MEDIA); if (a.bringForward) _foreground.tryEmit(Unit) }
            BarAction.TvOn -> tvPress(E.TV_ON, "TV on")
            BarAction.TvPlex -> tvPress(E.TV_PLEX, "Plex")
            BarAction.NextScene -> nextScene()
            BarAction.LightsOff -> lightsOff()
            BarAction.LightsOffOutsideClub -> lightsOffOutsideClub()
            BarAction.ToggleAircon -> toggleAircon()
            BarAction.ToggleMirrorBall -> toggleMirrorBall()
            BarAction.ToggleSheerBlinds -> toggleSheerBlinds()
            BarAction.ToggleSofaBlinds -> toggleSofaBlinds()
            BarAction.StopBlinds -> stopBlinds()
            BarAction.SonosTvUngroup -> sonosTvUngroup()
            BarAction.VoiceStart -> voiceStart(id, background)
            BarAction.VoiceStop -> voiceStop()
            BarAction.BrowserPush -> browser?.push()
            BarAction.BrowserBack -> browser?.back()
            BarAction.BrowserClose -> closeBrowser()
            BarAction.BrowserReopen -> { hideVolume(); _state.update { it.copy(pickIndex = null) }; browser?.reopen() }
            BarAction.VoiceSearchStart -> { voiceKey = id; browser?.startVoiceSearch() }
            BarAction.LightToggle -> st.lightPopup?.let { toggleLamp(it) }
            BarAction.LightClose -> closeLight()
            BarAction.PlexPush -> plex?.push()
            BarAction.PlexBack -> plex?.back()
            BarAction.PlexClose -> closePlex()
            BarAction.PlexReopen -> { hideVolume(); _state.update { it.copy(pickIndex = null) }; plex?.reopen() }
            BarAction.PlexVoiceSearchStart -> { voiceKey = id; plex?.startVoiceSearch() }
        }
    }

    // ---- voice ------------------------------------------------------------------------------

    private fun voiceStart(id: KeyId?, background: Boolean) {
        val v = voice
        if (v == null) { toast("Voice isn't available"); return }
        voiceKey = id
        if (background) _foreground.tryEmit(Unit) // the overlay lives on our screen
        v.pttStart()
    }

    private fun voiceStop() {
        voiceKey = null
        voice?.pttStop()
    }

    /** The on-screen mic: press and hold to talk. */
    fun micDown() { touch(); voiceStart(null, false) }
    fun micUp() { if (voiceKey == null) voice?.pttStop() }
    fun voiceDismiss() { touch(); voiceKey = null; voice?.cancel() }

    private fun onRotate(delta: Int, background: Boolean) {
        val st = _state.value
        if (alarmRinging) return
        if ((st.settingsOpen || st.pin != null) && !background) return
        if (st.pickIndex != null && !background) {
            val n = E.MIXES.size
            _state.update { it.copy(pickIndex = ((st.pickIndex + delta) % n + n) % n) }
            return
        }
        if (background) { volumeStep(delta); return }
        when (st.page) {
            // While the browser is open the knob scrolls it; tapping the volume line hands it back to volume (4 s).
            Page.MEDIA -> if (browserOpen && !st.volumeShown) browser!!.turn(delta) else popupVolumeStep(delta)
            Page.APPS -> volumeStep(delta)
            Page.CLIMATE -> setpointStep(delta)
            Page.BLINDS -> blindStep(delta)
            Page.LIGHTS -> if (st.lightPopup != null) lightPopupStep(delta) else lightStep(delta)
            Page.TV -> if (plexOpen && !st.volumeShown) plex!!.turn(delta) else if (tvKnobIsSonos()) popupVolumeStep(delta) else tvVolumeStep(delta)
        }
    }

    private fun tvKnobIsSonos() = settings.value.tvVolumeTarget == TvVolumeTarget.SONOS_CLUB

    // ---- idle, screensaver, toasts ----------------------------------------------------------

    /** Any touch or key: restarts the screensaver clock and wakes the screensaver. */
    fun touch() {
        lastInteraction = clock()
        _interactions.value = lastInteraction
        if (_state.value.screensaver) _state.update { it.copy(screensaver = false, screenOff = false) }
    }

    /** Party mode (input_boolean.auto_stay): the screen stays up, as on the Club knob. */
    val partyMode: Boolean get() = ents[E.AUTO_STAY]?.isOn == true

    internal fun tick() {
        val idle = clock() - lastInteraction
        val st = _state.value
        if (st.pin != null && idle >= 30_000) _state.update { it.copy(pin = null) }
        if (st.settingsOpen) return
        if (st.pickIndex != null && idle >= E.PLAYLIST_TIMEOUT_MS) _state.update { it.copy(pickIndex = null) }
        // No idle return to Media any more (B8, Bae): a page stays until the screensaver comes on,
        // and the screensaver is what resets the bar to Media, so waking it lands there.
        val after = settings.value.screensaverSec * 1000L
        val keepAwake = alarmRinging || partyMode || voice?.busy == true
        if (!st.screensaver && after > 0 && idle >= after && !keepAwake) sleep(off = false)
        // Party mode keeps the clock away, but a screen Bae turned off on purpose stays off.
        val wakeNow = if (st.screenOff) alarmRinging || voice?.busy == true else keepAwake
        if (st.screensaver && wakeNow) _state.update { it.copy(screensaver = false, screenOff = false) }
        evaluateAlerts()
        // Pending blind targets clear once the blind gets there (or after 90 s).
        if (st.blindTargets.isNotEmpty()) {
            val keep = st.blindTargets.filter { (i, t) -> blindOpenPct(i)?.let { abs(it - t) > 3 } != false && clock() - (blindSentAt[i] ?: 0L) < 90_000 }
            if (keep != st.blindTargets) _state.update { it.copy(blindTargets = keep) }
        }
    }

    /**
     * SenseCube double tap (a LineOS binding to the plugin action "baeo.screen_off"): the
     * screen goes black with the backlight right down, until the next touch, turn, key or tap.
     * Android itself stays awake, so module events keep coming.
     */
    fun screenOff() { if (!alarmRinging) sleep(off = true) }

    /** Screensaver (or screen off) on, and the bar reset to Media underneath it, popups closed. */
    private fun sleep(off: Boolean) {
        history.clear()
        hideVolume()
        browser?.clear()
        plex?.clear()
        _state.update { it.copy(screensaver = true, screenOff = off || it.screenOff, page = Page.MEDIA, pickIndex = null, lightPopup = null, queueShown = false) }
    }

    /** SenseCube single tap ("baeo.wake"): wake the bar and go back to Media. */
    fun tapWake() = selectPage(Page.MEDIA)

    /** What 3 min idle does, now (screenshots, and a future "sleep" button). */
    fun startScreensaver() { if (!alarmRinging && !partyMode) sleep(off = false) }

    private var toastJob: Job? = null
    fun toast(msg: String) {
        _state.update { it.copy(toast = msg) }
        toastJob?.cancel()
        toastJob = scope.launch { delay(TOAST_MS); _state.update { it.copy(toast = null) } }
    }

    // ---- navigation -------------------------------------------------------------------------

    /** Pages visited, newest last, for the edge swipe's "back" (Climate and Blinds count as one). */
    private val history = ArrayDeque<Page>()

    private fun samePage(a: Page, b: Page) = a == b || (a in CLIMATE_PAGES && b in CLIMATE_PAGES)
    private val CLIMATE_PAGES = setOf(Page.CLIMATE, Page.BLINDS)

    /**
     * Swipe in from the left edge (v1.2.0), like Android's back: closes the top-most thing that
     * is open (PIN pad, Settings, voice card, volume dials, light popup, Playlists picker), steps
     * back in the media or Plex browser, and otherwise goes back to the previous page (Media if
     * there is none). Alerts are left alone: they need a deliberate Dismiss.
     * Returns what it did, for the tests.
     */
    fun back(): String {
        touch()
        val st = _state.value
        when {
            st.pin != null -> { pinCancel(); return "pin" }
            st.settingsOpen -> { openSettings(false); return "settings" }
            voice?.busy == true || voiceShownForBack -> { voiceDismiss(); return "voice" }
            st.volumeShown -> { hideVolume(); return "volume" }
            st.lightPopup != null -> { closeLight(); return "light" }
            st.queueShown -> { closeQueue(); return "queue" }
            st.pickIndex != null -> { closePlaylists(); return "playlists" }
            st.page == Page.MEDIA && browser?.isOpen == true -> { browser?.back(); return "browser" }
            st.page == Page.TV && plex?.isOpen == true -> { plex?.back(); return "plex" }
            st.page == Page.BLINDS -> { selectPage(Page.CLIMATE, record = false); return "page" }
        }
        while (history.isNotEmpty()) {
            val prev = history.removeLast()
            if (!samePage(prev, st.page)) { selectPage(prev, record = false); return "page" }
        }
        if (st.page != Page.MEDIA) { selectPage(Page.MEDIA, record = false); return "page" }
        return "none"
    }

    /** Set by the UI while the voice card shows after a reply (VoiceSession is idle but the card is up). */
    var voiceShownForBack: Boolean = false

    fun selectPage(p: Page) = selectPage(p, record = true)

    private fun selectPage(p: Page, record: Boolean) {
        touch()
        val from = _state.value.page
        if (record && !samePage(p, from)) { history.addLast(from); while (history.size > 8) history.removeFirst() }
        if (p != from) hideVolume()
        browser?.let { b ->
            when {
                // The Media tab while the browser shows closes it (kept 2 min for the knob hold).
                p == Page.MEDIA && from == Page.MEDIA -> if (b.isOpen) b.close()
                from == Page.MEDIA -> b.hide()
                p == Page.MEDIA -> b.showIfHidden()
            }
        }
        plex?.let { px ->
            when {
                // The TV tab while the Plex browser shows closes it (kept 2 min for the knob hold).
                p == Page.TV && from == Page.TV -> if (px.isOpen) px.close()
                from == Page.TV -> px.hide()
                p == Page.TV -> px.showIfHidden()
            }
        }
        _state.update { it.copy(page = p, pickIndex = null, queueShown = false, lightPopup = if (p == it.page) it.lightPopup else null) }
    }

    fun cyclePage() {
        val cur = _state.value.page
        val i = CYCLE.indexOf(cur)
        selectPage(if (i < 0) Page.MEDIA else CYCLE[(i + 1) % CYCLE.size])
    }

    fun openSettings(open: Boolean) {
        touch()
        if (open) hideVolume()
        _state.update { it.copy(settingsOpen = open, pin = null) }
    }

    // ---- Settings PIN (reached by holding the BÆO wordmark for 2 s) ---------------------------

    fun requestSettings() {
        touch()
        hideVolume()
        val l = pinLock ?: return openSettings(true)
        _state.update { it.copy(pin = PinPrompt(if (l.hasPin) PinMode.ENTER else PinMode.SET)) }
    }

    fun pinDigit(d: Char) {
        touch()
        val p = _state.value.pin ?: return
        if (!d.isDigit() || p.entered.length >= PinLock.MAX_LEN) return
        _state.update { it.copy(pin = p.copy(entered = p.entered + d, message = null)) }
    }

    fun pinBackspace() {
        touch()
        val p = _state.value.pin ?: return
        _state.update { it.copy(pin = p.copy(entered = p.entered.dropLast(1), message = null)) }
    }

    fun pinCancel() = _state.update { it.copy(pin = null) }

    fun pinSubmit() {
        touch()
        val p = _state.value.pin ?: return
        val l = pinLock ?: return openSettings(true)
        val next: PinPrompt? = when (p.mode) {
            PinMode.SET ->
                if (p.entered.length in PinLock.MIN_LEN..PinLock.MAX_LEN) PinPrompt(PinMode.CONFIRM, first = p.entered)
                else p.copy(entered = "", message = "${PinLock.MIN_LEN} to ${PinLock.MAX_LEN} digits")
            PinMode.CONFIRM ->
                if (p.entered == p.first && l.set(p.entered)) null
                else PinPrompt(PinMode.SET, message = "Those didn't match, start again")
            PinMode.ENTER -> when {
                l.lockedForMs() > 0 -> p.copy(entered = "", message = "Locked, try again in ${l.lockedForMs() / 1000 + 1} s")
                l.check(p.entered) -> null
                l.lockedForMs() > 0 -> p.copy(entered = "", message = "Too many tries, locked for a minute")
                else -> p.copy(entered = "", message = "Wrong PIN")
            }
        }
        if (next == null) openSettings(true) else _state.update { it.copy(pin = next) }
    }

    fun wake() = touch()

    // ---- calls ------------------------------------------------------------------------------

    private fun call(domain: String, service: String, entity: String? = null, label: String? = null, vararg data: Pair<String, Any?>) {
        ha.call(ServiceCall(domain, service, entity, data.toMap(), label))
    }

    /** Presses a `button.ultrabar_*` from ha/ultrabar.yaml, or says the package is missing. */
    fun pressButton(id: String, label: String) {
        touch()
        val connected = ha.connection.value == ConnState.CONNECTED || ha.connection.value == ConnState.DEMO
        if (connected && ents.isNotEmpty() && ents[id] == null) {
            toast("$label: $id missing, deploy ha/ultrabar.yaml")
            return
        }
        call("button", "press", id, label)
    }

    private fun describe(c: ServiceCall) = "${c.domain}.${c.service}"

    // Media ---------------------------------------------------------------------------------

    fun playPause() {
        touch()
        val shown = E.shownPlayer(ents)
        val s = shown?.state
        if (s == null || s == "idle" || s == "off" || s == "standby" || s == "unavailable") {
            openPlaylists() // nothing to resume: pick something, like the knob did
            return
        }
        call("media_player", "media_play_pause", shown.entityId, "Play/pause")
    }

    fun mediaCall(service: String, label: String) {
        touch()
        call("media_player", service, E.shownPlayer(ents)?.entityId ?: E.PLAYER, label)
        toast(label)
    }

    fun openPlaylists() {
        touch()
        hideVolume()
        browser?.close()
        plex?.close()
        _state.update { it.copy(page = Page.MEDIA, pickIndex = it.lastMix ?: 0, lightPopup = null, queueShown = false) }
    }

    // Up next ---------------------------------------------------------------------------------

    fun toggleQueue() {
        touch()
        if (_state.value.queueShown) { closeQueue(); return }
        hideVolume()
        _state.update { it.copy(queueShown = true, queue = null, pickIndex = null) }
    }

    fun closeQueue() = _state.update { it.copy(queueShown = false) }

    /** Asks Sonos and Music Assistant what's queued (read-only). The panel calls it when it opens and on every new track. */
    suspend fun loadQueue() {
        val ma = browser?.state?.value?.roomEntity("Club") ?: E.MA_PLAYERS.first()
        val sonos = ha.callWithResponse("sonos", "get_queue", listOf(E.PLAYER))?.get(E.PLAYER) as? kotlinx.serialization.json.JsonArray
        val maQueue = ha.callWithResponse("music_assistant", "get_queue", listOf(ma))?.get(ma) as? kotlinx.serialization.json.JsonObject
        _state.update { it.copy(queue = UpNextParser.parse(ents[E.PLAYER], sonos, maQueue)) }
    }

    /** A tap on a track: jumps the Sonos queue to it. */
    fun playQueueItem(item: UpNextItem) {
        touch()
        call("sonos", "play_queue", E.PLAYER, item.title, "queue_position" to (item.position ?: return))
        toast("Playing ${item.title}")
    }

    fun closePlaylists() = _state.update { it.copy(pickIndex = null) }

    fun playMix(i: Int) {
        val mix = E.MIXES.getOrNull(i) ?: return
        pressButton(mix.button, mix.name)
        _state.update { it.copy(lastMix = i, pickIndex = null) }
        toast("Playing ${mix.name}")
    }

    /** BÆOLINK on/off (input_boolean.music_follows_me). */
    fun toggleBaeoLink() {
        touch()
        val on = ents[E.MUSIC_FOLLOWS]?.isOn == true
        call("input_boolean", "toggle", E.MUSIC_FOLLOWS, "BÆOLINK")
        toast(if (on) "BÆOLINK off" else "BÆOLINK on: music follows you")
    }

    /** Every other room leaves the Club (script.ungroup_sonos). */
    fun unjoinAll() {
        pressButton(E.SONOS_UNGROUP, "Unjoin all")
        toast("Club only")
    }

    fun roomJoined(i: Int, e: EntityMap = ents): Boolean {
        val members = e[E.PLAYER]?.attrStringList("group_members").orEmpty()
        return E.ROOMS[i].player in members
    }

    fun toggleRoom(i: Int, showToast: Boolean = true) {
        val r = E.ROOMS[i]
        val joined = roomJoined(i)
        touch()
        call("switch", if (joined) "turn_off" else "turn_on", r.switch, r.name)
        if (showToast) toast(if (joined) "${r.name} left" else "${r.name} joined")
    }

    // Volume dials (B5 / v1.1.7) ----------------------------------------------------------
    //
    // A knob turn on Media (or TV, knob = Sonos) shows the popup: one dial per room. The knob
    // moves the whole group (script.rotary_volume) unless a room is selected, then only that
    // room (media_player.volume_set). Dragging any room's arc left/right adjusts that room's
    // volume directly regardless of whether it is grouped, and never joins/groups on touch.
    // While adjusting (knob or drag), the current desired level is streamed every 230 ms.

    /** Club speaker volume 0..100 for the now-playing dial (the value being dialled in first). */
    fun clubVolumePct(): Int? = (_state.value.volume ?: ents[E.PLAYER]?.attrDouble("volume_level"))?.let { (it * 100).roundToInt() }

    /** Room [i]'s own volume 0..1: the value being dialled in, else HA's. */
    fun roomVolume(i: Int, e: EntityMap = ents): Double? = _state.value.roomVolumes[i] ?: e[E.ROOMS[i].player]?.attrDouble("volume_level")

    private var popupJob: Job? = null

    private fun bumpVolumePopup() {
        _state.update { if (it.volumeShown) it else it.copy(volumeShown = true, volumeRoom = null) }
        popupJob?.cancel()
        popupJob = scope.launch { delay(VOLUME_POPUP_MS); hideVolume() }
    }

    fun hideVolume() {
        popupJob?.cancel()
        _state.update { it.copy(volumeShown = false, volumeRoom = null) }
    }

    /** Knob turn while the popup is the thing: shows it, moves the selected room or the group. */
    private fun popupVolumeStep(n: Int) {
        bumpVolumePopup()
        val room = _state.value.volumeRoom
        if (room != null) roomVolumeStep(room, n) else volumeStep(n, showToast = false)
    }

    /** A tap on a room's dial in the popup: selects/deselects it for the knob without grouping it. */
    fun volumeRoomTap(i: Int) {
        touch()
        if (i !in E.ROOMS.indices) return
        bumpVolumePopup()
        _state.update { it.copy(volumeRoom = if (it.volumeRoom == i) null else i) }
    }

    /** A long press on a room pill (Media): the volume popup, with that room on the knob. */
    fun openRoomVolume(i: Int) {
        touch()
        if (i !in E.ROOMS.indices) return
        bumpVolumePopup()
        _state.update { it.copy(volumeRoom = i) }
    }

    /** A tap on the Club dial (now playing): the knob goes back to the whole group. */
    fun volumeGroupTap() {
        touch()
        val pg = _state.value.page
        if (pg != Page.MEDIA && !(pg == Page.TV && tvKnobIsSonos())) selectPage(Page.MEDIA)
        bumpVolumePopup()
        _state.update { it.copy(volumeRoom = null) }
    }

    private val roomJobs = HashMap<Int, Job>()
    private val roomClearJobs = HashMap<Int, Job>()
    private val roomLastSent = HashMap<Int, Double>()

    /** Directly sets room [i]'s volume (0..1) from an arc drag, regardless of group state, streamed every 230 ms. */
    fun setRoomVolume(i: Int, level: Double) {
        val r = E.ROOMS.getOrNull(i) ?: return
        touch()
        bumpVolumePopup()
        val v = (level * 100).roundToInt().coerceIn(0, 100) / 100.0
        if (_state.value.roomVolumes[i] == null) {
            roomLastSent[i] = ents[r.player]?.attrDouble("volume_level") ?: Double.NaN
        }
        _state.update { it.copy(roomVolumes = it.roomVolumes + (i to v)) }
        scheduleRoomVolumeSend(i, r.player, r.name)
    }

    /** One room alone via knob: accumulated and streamed every 230 ms while turning. */
    fun roomVolumeStep(i: Int, n: Int) {
        val r = E.ROOMS.getOrNull(i) ?: return
        val base = roomVolume(i) ?: 0.0
        if (_state.value.roomVolumes[i] == null) {
            roomLastSent[i] = ents[r.player]?.attrDouble("volume_level") ?: Double.NaN
        }
        val v = ((base + n * VOLUME_STEP) * 100).roundToInt().coerceIn(0, 100) / 100.0
        _state.update { it.copy(roomVolumes = it.roomVolumes + (i to v)) }
        scheduleRoomVolumeSend(i, r.player, r.name)
    }

    private fun scheduleRoomVolumeSend(i: Int, player: String, name: String) {
        roomClearJobs[i]?.cancel()
        if (roomJobs[i]?.isActive == true) return
        roomJobs[i] = scope.launch {
            while (true) {
                delay(VOLUME_SEND_MS)
                val target = _state.value.roomVolumes[i] ?: break
                if (roomLastSent[i] == target) break
                call("media_player", "volume_set", player, "$name volume", "volume_level" to target)
                roomLastSent[i] = target
            }
            roomClearJobs[i] = scope.launch {
                delay(2_000)
                roomLastSent.remove(i)
                _state.update { it.copy(roomVolumes = it.roomVolumes - i) }
            }
        }
    }

    private var volSent: Double? = null
    private var volJob: Job? = null
    private var volClearJob: Job? = null

    fun volumeStep(n: Int, showToast: Boolean = true) {
        val haVol = ents[E.PLAYER]?.attrDouble("volume_level") ?: 0.0
        val base = _state.value.volume ?: haVol
        if (_state.value.volume == null) volSent = haVol
        sendVolume(((base + n * VOLUME_STEP) * 100).roundToInt().coerceIn(0, 100) / 100.0, haVol, showToast)
    }

    /** Dragging the Club dial: the Club to [level] (0..1), grouped rooms move with it as they do on the knob. */
    fun setClubVolume(level: Double) {
        touch()
        bumpVolumePopup()
        val haVol = ents[E.PLAYER]?.attrDouble("volume_level") ?: return
        if (_state.value.volume == null) volSent = haVol
        sendVolume((level * 100).roundToInt().coerceIn(0, 100) / 100.0, haVol, showToast = false)
    }

    private fun sendVolume(v: Double, haVol: Double, showToast: Boolean) {
        _state.update { it.copy(volume = v) }
        if (showToast) toast("Volume ${(v * 100).roundToInt()}")
        volClearJob?.cancel()
        if (volJob?.isActive == true) return
        volJob = scope.launch {
            while (true) {
                delay(VOLUME_SEND_MS)
                val target = _state.value.volume ?: break
                val sent = volSent ?: haVol
                if (target == sent) break
                call("script", E.VOLUME_SCRIPT, null, "Volume",
                    "entity" to E.PLAYER, "level" to target, "delta" to ((target - sent) * 100).roundToInt() / 100.0)
                volSent = target
            }
            volClearJob = scope.launch { delay(2_000); _state.update { it.copy(volume = null) } }
        }
    }

    // Climate -------------------------------------------------------------------------------

    private var spJob: Job? = null
    fun setpointStep(n: Int) {
        val c = ents[E.CLIMATE]
        val step = c?.attrDouble("target_temp_step")?.takeIf { it > 0 && it <= 1 } ?: 1.0
        val base = _state.value.setpoint ?: c?.attrDouble("temperature") ?: 22.0
        val sp = (base + n * step).coerceIn(E.SETPOINT_MIN, E.SETPOINT_MAX)
        _state.update { it.copy(setpoint = sp) }
        toast("Set ${fmtTemp(sp)}")
        spJob?.cancel()
        // Sent when the turning stops, so the aircon beeps once (same 600 ms as the knob).
        spJob = scope.launch {
            delay(600)
            call("climate", "set_temperature", E.CLIMATE, "Setpoint", "temperature" to sp)
            delay(4_000)
            _state.update { it.copy(setpoint = null) }
        }
    }

    fun setHvac(mode: String) { touch(); call("climate", "set_hvac_mode", E.CLIMATE, "Aircon mode", "hvac_mode" to mode) }
    fun setFan(mode: String) { touch(); call("climate", "set_fan_mode", E.CLIMATE, "Fan", "fan_mode" to mode) }

    fun toggleAircon() {
        touch()
        val isOn = ents[E.CLIMATE]?.state?.let { it != "off" && it != "unavailable" && it != "unknown" } == true
        call("script", E.AIRCON_TOGGLE_SCRIPT, null, "Aircon")
        toast(if (isOn) "Aircon off" else "Aircon on")
    }

    fun toggleMirrorBall() {
        touch()
        val isOn = ents[E.MIRROR_BALL]?.isOn == true
        call("fan", "toggle", E.MIRROR_BALL, "Disco ball")
        toast(if (isOn) "Disco ball off" else "Disco ball on")
    }

    fun sonosTvUngroup() {
        touch()
        // long_music already unjoins every other room before switching to TV; a second,
        // parallel script.ungroup_sonos only raced it.
        call("script", E.SONOS_TV_SCRIPT, null, "TV audio")
        toast("Sonos → TV (ungrouped)")
    }

    // Blinds --------------------------------------------------------------------------------

    private val blindSentAt = HashMap<Int, Long>()
    private val blindJobs = HashMap<Int, Job>()

    /** Picks a blind on the Climate page; the knob then moves it (the page becomes Page.BLINDS). */
    fun selectBlind(i: Int) { touch(); _state.update { it.copy(selectedBlind = i, page = if (it.page == Page.CLIMATE) Page.BLINDS else it.page) } }

    /** A touch on the aircon card of the Climate page: the knob goes back to the setpoint. */
    fun focusClimate() { touch(); _state.update { if (it.page == Page.BLINDS) it.copy(page = Page.CLIMATE) else it } }

    fun blindStep(n: Int) {
        lastBlindTurn = n.coerceIn(-1, 1)
        lastBlindTurnAt = clock()
        val i = _state.value.selectedBlind
        val stops = E.BLIND_STOPS
        val cur = _state.value.blindTargets[i] ?: blindOpenPct(i) ?: 0
        val next = if (n > 0) stops.firstOrNull { it > cur } ?: stops.last() else stops.lastOrNull { it < cur } ?: stops.first()
        setBlind(i, next, 700)
    }

    /** Open % for blind [i]; the inverted Sofa cover gets 100 - target, as the knob does. */
    fun setBlind(i: Int, openPct: Int, debounceMs: Long = 250) {
        touch()
        val b = E.BLINDS[i]
        _state.update { it.copy(selectedBlind = i, blindTargets = it.blindTargets + (i to openPct)) }
        blindSentAt[i] = clock()
        toast("${b.name} ${stopLabel(openPct)}")
        blindJobs[i]?.cancel()
        blindJobs[i] = scope.launch {
            delay(debounceMs)
            blindSentAt[i] = clock()
            call("cover", "set_cover_position", b.cover, b.name, "position" to if (b.inverted) 100 - openPct else openPct)
        }
    }

    /**
     * Both panes: the Sofa blind through script.open_blinds (package button; cover.blinds is
     * inverted, so never directly), the sheers through cover.sheer_blinds, the template cover
     * that drives both sheer motors (what the remotes and voice use). HA has no both-panes script.
     */
    fun openBlinds() {
        pressButton(E.BLINDS_OPEN, "Open blinds")
        call("cover", "open_cover", E.BLINDS[1].cover, "Open sheers")
        _state.update { it.copy(blindTargets = mapOf(0 to 100, 1 to 100)) }
    }

    fun closeBlinds() {
        pressButton(E.BLINDS_CLOSE, "Close blinds")
        call("cover", "close_cover", E.BLINDS[1].cover, "Close sheers")
        _state.update { it.copy(blindTargets = mapOf(0 to 0, 1 to 0)) }
    }

    private var lastBlindTurn = 0
    private var lastBlindTurnAt = 0L

    /**
     * Knob hold on Blinds: script.blinds_hold starts the Sofa blind travelling (or stops it if
     * it already is). It needs a direction or it always closes: the last knob turn's direction
     * if it was in the last 30 s, else away from where the blind is (open -> down, shut -> up).
     */
    fun blindsDirection(): String {
        if (lastBlindTurn != 0 && clock() - lastBlindTurnAt < 30_000) return if (lastBlindTurn > 0) "up" else "down"
        val open = blindOpenPct(0) ?: 0
        return if (open >= 50) "down" else "up"
    }

    fun blindsHold() {
        touch()
        val dir = blindsDirection()
        call("script", "turn_on", "script.${E.BLINDS_HOLD_SCRIPT}", "Blinds", "variables" to mapOf("direction" to dir))
        toast(if (dir == "up") "Blinds up (hold again to stop)" else "Blinds down (hold again to stop)")
    }

    fun toggleSheerBlinds() {
        touch()
        // No position (cover unavailable or restarting): fall back to its state, never guess "shut".
        val open = blindOpenPct(1)?.let { it >= 50 } ?: (ents[E.BLINDS[1].cover]?.state in setOf("open", "opening"))
        call("cover", if (open) "close_cover" else "open_cover", E.BLINDS[1].cover, "Sheer blinds")
        _state.update { it.copy(blindTargets = it.blindTargets + (1 to if (open) 0 else 100)) }
        toast(if (open) "Closing sheer blinds" else "Opening sheer blinds")
    }

    fun toggleSofaBlinds() {
        touch()
        val open = (blindOpenPct(0) ?: 0) >= 50
        pressButton(E.BLINDS_TOGGLE, "Blackout blinds")
        _state.update { it.copy(blindTargets = it.blindTargets + (0 to if (open) 0 else 100)) }
        toast(if (open) "Closing sofa blinds" else "Opening sofa blinds")
    }

    fun stopBlinds() {
        touch()
        val moving = E.BLINDS.filter { b ->
            val st = ents[b.cover]?.state
            st == "opening" || st == "closing"
        }
        val targets = if (moving.isNotEmpty()) moving else E.BLINDS
        targets.forEach { b -> call("cover", "stop_cover", b.cover, "Stop ${b.name}") }
        _state.update { it.copy(blindTargets = emptyMap()) }
        toast("Blinds stopped")
    }

    // Lights --------------------------------------------------------------------------------

    private var lightAcc = 0
    private var lightJob: Job? = null
    fun lightStep(n: Int) {
        lightAcc += n
        toast(if (lightAcc >= 0) "Brighter +${lightAcc * 10}%" else "Dimmer ${lightAcc * 10}%")
        lightJob?.cancel()
        lightJob = scope.launch {
            delay(350)
            val step = lightAcc * 10
            lightAcc = 0
            if (step != 0) call("script", E.LIGHT_STEP_SCRIPT, null, "Brightness", "area" to E.LIGHT_AREA, "step" to step)
        }
    }

    fun toggleLamp(i: Int) {
        val l = E.LAMPS[i]
        touch()
        if (_state.value.lightPopup == i) {
            lightSendJob?.cancel()
            _state.update { it.copy(lightEdit = LightEdit()) }
        }
        call("light", "toggle", l.light, l.name)
    }

    // Light popup (B8) -----------------------------------------------------------------------
    //
    // Long press on a lamp tile opens it. Opening sends nothing; only moving a slider or tapping
    // a swatch does: light.turn_on with brightness_pct / hs_color / color_temp_kelvin, the same
    // service path as every other call (the non-admin ultrabar user may call light services).
    // Drags are sent 200 ms after they pause, so a slide is one or two calls, not fifty.

    fun lightCaps(i: Int): LightCaps = LightCaps.of(E.LAMPS.getOrNull(i)?.let { ents[it.light] })

    fun openLight(i: Int) {
        touch()
        if (i !in E.LAMPS.indices) return
        hideVolume()
        lightSendJob?.cancel()
        _state.update { it.copy(lightPopup = i, lightEdit = LightEdit()) }
    }

    fun closeLight() { touch(); _state.update { it.copy(lightPopup = null, lightEdit = LightEdit()) } }

    /** Brightness 0..100 the popup shows: being dialled in, else HA's. */
    fun lightBrightnessPct(i: Int): Int? {
        _state.value.lightEdit.brightnessPct?.takeIf { _state.value.lightPopup == i }?.let { return it }
        val st = ents[E.LAMPS[i].light] ?: return null
        if (!st.isOn) return 0
        return st.attrDouble("brightness")?.let { (it * 100 / 255).roundToInt() }
    }

    fun setLightBrightness(pct: Int) = lightEdit(LightEdit(brightnessPct = pct.coerceIn(1, 100)))
    fun setLightHue(hue: Int) = lightEdit(LightEdit(hue = ((hue % 360) + 360) % 360), debounceMs = 0)
    fun setLightKelvin(k: Int) = lightEdit(LightEdit(kelvin = k))

    private fun lightPopupStep(n: Int) {
        val i = _state.value.lightPopup ?: return
        setLightBrightness((lightBrightnessPct(i) ?: 0) + n * 5)
    }

    private var lightSendJob: Job? = null
    private var lightClearJob: Job? = null

    private fun lightEdit(e: LightEdit, debounceMs: Long = 200) {
        touch()
        val i = _state.value.lightPopup ?: return
        val l = E.LAMPS[i]
        // A new colour replaces a temperature and the other way round; brightness stays.
        val merged = _state.value.lightEdit.let { old ->
            LightEdit(
                brightnessPct = e.brightnessPct ?: old.brightnessPct,
                hue = e.hue ?: if (e.kelvin != null) null else old.hue,
                kelvin = e.kelvin ?: if (e.hue != null) null else old.kelvin,
            )
        }
        _state.update { it.copy(lightEdit = merged) }
        lightClearJob?.cancel()
        lightSendJob?.cancel()
        lightSendJob = scope.launch {
            delay(debounceMs)
            val data = buildList<Pair<String, Any?>> {
                e.brightnessPct?.let { add("brightness_pct" to it) }
                e.hue?.let { add("hs_color" to listOf(it, 100)) }
                e.kelvin?.let { add("color_temp_kelvin" to it) }
            }
            call("light", "turn_on", l.light, l.name, *data.toTypedArray())
            lightClearJob = scope.launch { delay(3_000); _state.update { it.copy(lightEdit = LightEdit()) } }
        }
    }

    fun scene(i: Int) {
        val s = E.SCENES.getOrNull(i) ?: return
        pressButton(s.button, s.name)
        _state.update { it.copy(sceneIndex = i) }
        toast("Scene: ${s.name}")
    }

    fun nextScene() {
        val i = (_state.value.sceneIndex + 1) % E.SCENES.size
        _state.update { it.copy(page = Page.LIGHTS) }
        scene(i)
    }

    fun lightsOff() { pressButton(E.LIGHTS_OFF, "Lights off"); toast("All lights off") }

    /** The lights that are on in [a] right now. */
    fun areaLightsOn(a: E.LightArea): List<String> = a.lights.filter { ents[it]?.isOn == true }

    /** A room tile on the Lights page: turns off what's on there, and only that. */
    fun areaLightsOff(i: Int) {
        val a = E.LIGHT_AREAS.getOrNull(i) ?: return
        touch()
        val on = areaLightsOn(a)
        if (on.isEmpty()) { toast("${a.name} lights are already off"); return }
        call("light", "turn_off", null, "${a.name} lights off", "entity_id" to on)
        toast("${a.name} lights off")
    }

    fun lightsOffOutsideClub() {
        touch()
        call("light", "turn_off", null, "Lights off outside club", "entity_id" to E.NON_CLUB_LIGHTS)
        toast("Lights off outside club")
    }

    // TV ------------------------------------------------------------------------------------

    /** Club TV / Bed TV tile: on if it's off, off if it's on. The script decides from HA's own state. */
    fun toggleClubTv() = toggleTv(E.CLUB_TV_TOGGLE, "Club TV", E.clubTvOn(ents))
    fun toggleBedTv() = toggleTv(E.BED_TV_TOGGLE, "Bed TV", E.bedTvOn(ents))
    private fun toggleTv(script: String, name: String, on: Boolean) {
        touch()
        call("script", script, null, name)
        toast("Turning $name ${if (on) "off" else "on"}")
    }

    fun tvPress(button: String, label: String) {
        pressButton(button, label)
        _state.update { it.copy(page = Page.TV) }
        toast(label)
    }

    private var tvAcc = 0
    private var tvJob: Job? = null
    fun tvVolumeStep(n: Int) {
        tvAcc += n
        toast(if (tvAcc > 0) "TV volume +$tvAcc" else "TV volume $tvAcc")
        tvJob?.cancel()
        tvJob = scope.launch {
            delay(150)
            val k = tvAcc.coerceIn(-10, 10)
            tvAcc = 0
            repeat(abs(k)) { call("media_player", if (k > 0) "volume_up" else "volume_down", E.TV, "TV volume") }
        }
    }

    // Door, automations ---------------------------------------------------------------------

    fun lockDoor() { pressButton(E.LOCK_BUTTON, "Lock door"); toast("Locking the door") }

    /** Only ever called by the on-screen hold control, never by a module key. */
    fun unlockDoorFromScreenHold() {
        touch()
        call("lock", "unlock", E.LOCK, "Unlock")
        toast("Unlocking the door")
    }

    fun toggleAutomations() {
        touch()
        val on = ents[E.AUTOMATIONS]?.isOn == true
        call("switch", if (on) "turn_off" else "turn_on", E.AUTOMATIONS_SWITCH, "Automations")
    }

    // Work alarm ----------------------------------------------------------------------------

    fun alarmSnooze() { pressButton(E.ALARM_SNOOZE, "Snooze"); toast("Snoozed") }
    fun alarmStop() { pressButton(E.ALARM_STOP, "Stop alarm"); toast("Alarm off for today") }

    // Alerts --------------------------------------------------------------------------------

    fun dismissAlert(a: Alert) {
        touch()
        alertBook.dismiss(a, clock())
        evaluateAlerts()
    }

    /** From the alert card only (taps, or the on-screen hold for Let in). Never from a key. */
    fun runAlertAction(alert: Alert, a: AlertAction) {
        touch()
        if (a.button != null) pressButton(a.button, a.label)
        else if (a.service != null) call(a.service.substringBefore('.'), a.service.substringAfter('.'), a.entity, a.label)
        if (a.dismisses) { alertBook.dismiss(alert, clock()); evaluateAlerts() }
        toast(a.label)
    }

    /**
     * Recomputes the visible alerts. A newly shown alert (or one back from a snooze) wakes the
     * screensaver if it [Alert.wakes], and plays its sound once if "Alert sounds" is on.
     */
    internal fun evaluateAlerts() {
        val now = clock()
        val up = alertBook.update(Alerts.active(ents, now), now)
        if (up.visible != _state.value.alerts) _state.update { it.copy(alerts = up.visible) }
        if (up.fresh.isEmpty()) return
        if (up.fresh.any { it.wakes }) touch()
        // The doorbell always rings on the bar (Bae, 2026-12-18); other alert sounds follow the setting.
        up.fresh.map { it.sound }
            .filter { settings.value.alertSounds || it == AlertSound.DOORBELL }
            .maxByOrNull { it.ordinal }?.takeIf { it != AlertSound.NONE }?.let { s -> sounds?.play(softenForQuietHours(s)) }
    }

    fun activeAlerts(): List<Alert> = _state.value.alerts

    /**
     * The bar's speaker in quiet hours (binary_sensor.quiet_hours, or Bæo night): chimes play
     * soft. The leak alarm stays loud; a burst pipe at 2 am should wake the house.
     */
    internal fun softenForQuietHours(s: AlertSound): AlertSound {
        val quiet = ents[E.QUIET_HOURS]?.isOn == true || ents[E.NIGHT]?.isOn == true
        if (!quiet) return s
        return when (s) {
            AlertSound.CHIME -> AlertSound.CHIME_SOFT
            AlertSound.DOORBELL -> AlertSound.DOORBELL_SOFT
            else -> s
        }
    }
}

fun fmtTemp(t: Double): String = if (abs(t - t.roundToInt()) < 0.05) "${t.roundToInt()}°" else String.format(java.util.Locale.US, "%.1f°", t)

fun stopLabel(openPct: Int): String = when (openPct) { 0 -> "Closed"; 100 -> "Open"; else -> "$openPct%" }
