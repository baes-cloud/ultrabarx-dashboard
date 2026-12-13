package cloud.baes.ultrabar.browser

import androidx.compose.runtime.Immutable
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.EntityMap
import cloud.baes.ultrabar.ha.HaApi
import cloud.baes.ultrabar.ha.ServiceCall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SetsStatus { IDLE, LOADING, OK, OFFLINE }

/** Remembered between runs: the Fresh week Bae last opened (for the "N fresh" badge). */
interface BrowserPrefs {
    var freshSeenWeek: String
}

class SharedBrowserPrefs(private val sp: android.content.SharedPreferences) : BrowserPrefs {
    override var freshSeenWeek: String
        get() = sp.getString("fresh_seen_week", "") ?: ""
        set(v) { sp.edit().putString("fresh_seen_week", v).apply() }
}

class MemoryBrowserPrefs(override var freshSeenWeek: String = "") : BrowserPrefs

/** What the media browser shows. The stack's last level is on screen. */
@Immutable
data class BrowserState(
    val open: Boolean = false,
    val stack: List<Level> = listOf(Level.Root),
    /** Knob focus: index into the row (or into a page's actions then tracks). */
    val focus: Int = 0,
    /** Room the next play goes to (Play in). Back to Club when the browser closes. */
    val room: String = "Club",
    val setsStatus: SetsStatus = SetsStatus.IDLE,
    val library: SetsLibrary = SetsLibrary.EMPTY,
    val fresh: FreshFeed = FreshFeed.EMPTY,
    val freshUnseen: Boolean = false,
    /** MA root rows (filtered), null until loaded. */
    val maRoot: List<BrowseItem>? = null,
    /** Browse levels by [Level.Ma.key] / [Level.MaPage.key]: null value = failed, absent = loading. */
    val ma: Map<String, BrowseNode?> = emptyMap(),
    /** Sets album tracklists by album URI. */
    val tracks: Map<String, List<SetsTrack>> = emptyMap(),
    val search: Map<String, SearchResults> = emptyMap(),
    val rooms: List<MaRoom> = MaRooms.NAMES.map { MaRoom(it, null) },
    /** Items queued (Play next / Add to queue) this time the browser was open: "queued" tag. */
    val queued: Set<String> = emptySet(),
    /** A-Z jump bubble while the knob turns fast. */
    val letter: Char? = null,
    /** Voice search: what Whisper heard (the crumb), and the live words while listening. */
    val heard: String = "",
    val listening: Boolean = false,
    /** media_player.club (Sonos integration) is up: the Favourites source shows. */
    val sonosUp: Boolean = false,
    /** Rooms grouped with the Club right now (Sonos group_members), for "Club +1". */
    val joined: Set<String> = emptySet(),
) {
    val level: Level get() = stack.last()
    val atRoot: Boolean get() = stack.size == 1
    fun roomEntity(name: String = room): String? = rooms.firstOrNull { it.name == name }?.entity
}

@Immutable
data class SearchResults(
    val sets: SetsSearch? = null,
    val ma: List<BrowseItem>? = null,
    val streaming: List<BrowseItem>? = null,
    val done: Boolean = false,
)

/**
 * The media browser on the Media page (B10, ../b10-media-browser/SPEC.md): a stack of levels over
 * Bæo Sets (primary), Music Assistant through HA, and the Sonos favourites. Plays through HA's
 * `music_assistant.play_media` on the picked room's MA player (Sonos favourites: `media_player.play_media`
 * on media_player.club). Never groups rooms. Its state is kept 2 minutes after it closes.
 */
class MediaBrowser(
    private val scope: CoroutineScope,
    private val ha: HaApi,
    private val sets: SetsSource,
    private val prefs: BrowserPrefs = MemoryBrowserPrefs(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    val artLog: ArtLog = ArtLog(null),
) {
    companion object {
        const val KEEP_MS = 120_000L
        const val LIBRARY_MAX_AGE_MS = 10 * 60_000L
        const val CLOSE_AFTER_PLAY_MS = 1_500L
        const val FAST_WINDOW_MS = 200L
        const val FAST_DETENTS = 4
        const val LETTER_FADE_MS = 600L
    }

    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    val art = ArtResolver(ha, sets, { _state.value.library.takeIf { it.built > 0 || it.sets.isNotEmpty() } }, artLog)

    /** Toasts go through the controller's toast (one place, one style). */
    var toast: (String) -> Unit = {}
    /** Called after Play now's 1.5 s, and on hold: the controller closes and touches. */
    var onClosed: () -> Unit = {}
    /**
     * Voice search: starts an STT-only Assist run and hands back the words (null = nothing heard or
     * it failed). Returns false if voice can't start. Null = no voice on this bar (no mic button).
     */
    var voiceSearch: ((onText: (String?) -> Unit) -> Boolean)? = null
    /** End of speech (the mic button let go). */
    var voiceStop: () -> Unit = {}
    /** The mic level 0..1 while listening (the bars in the Listening state). */
    var micLevel: StateFlow<Float>? = null

    /** Tile thumbnails (memory + disk LRU). Null in plain unit tests: the generated tile shows. */
    var thumbs: Thumbs? = null

    /**
     * The focus frame shows once the knob has moved or pushed while the browser is open (touch
     * users don't need it). Reset when the browser opens.
     */
    var knobUsed: Boolean = false
        private set

    private var closedAt = 0L
    private var hiddenAt = 0L
    private var libraryAt = 0L
    private var closeJob: Job? = null
    private var letterJob: Job? = null
    private val turnTimes = ArrayDeque<Long>()

    val isOpen: Boolean get() = _state.value.open

    /** Opened, or closed less than 2 minutes ago (knob hold on Media reopens it then). */
    fun recentlyOpen(): Boolean = isOpen || (closedAt > 0 && clock() - closedAt < KEEP_MS)

    // ---- opening and closing ---------------------------------------------------------------

    /** Sets tile = Sets > Newest; Library chip = the root. */
    fun open(at: Level = Level.Root) {
        closeJob?.cancel()
        val stack = if (at == Level.Root) listOf(Level.Root) else listOf(Level.Root, at)
        knobUsed = false
        _state.update { it.copy(open = true, stack = stack, focus = 0, letter = null) }
        onLevel(at)
        refresh()
    }

    /** Back to where it was (knob hold within 2 min, or arriving back on Media). */
    fun reopen() {
        closeJob?.cancel()
        if (clock() - closedAt >= KEEP_MS && clock() - hiddenAt >= KEEP_MS) { open(); return }
        _state.update { it.copy(open = true) }
        refresh()
    }

    /** ✕, back at the root, knob hold, the Media tab, Play now. State is kept 2 min. */
    fun close() {
        closeJob?.cancel()
        if (!isOpen) return
        closedAt = clock()
        _state.update { it.copy(open = false, room = "Club", listening = false, letter = null, queued = emptySet()) }
    }

    /** Leaving the Media page: hidden, back where it was if Media shows again within 2 min. */
    fun hide() {
        if (!isOpen) return
        hiddenAt = clock()
        _state.update { it.copy(open = false, listening = false, letter = null) }
    }

    /** Arriving on Media again. */
    fun showIfHidden(): Boolean {
        if (isOpen || hiddenAt == 0L || clock() - hiddenAt >= KEEP_MS) return false
        hiddenAt = 0
        _state.update { it.copy(open = true) }
        return true
    }

    /** The screensaver: forget everything (it already resets the bar to Media). */
    fun clear() {
        closeJob?.cancel()
        closedAt = 0; hiddenAt = 0
        _state.update { BrowserState(library = it.library, fresh = it.fresh, setsStatus = it.setsStatus, maRoot = it.maRoot, rooms = it.rooms, sonosUp = it.sonosUp, freshUnseen = it.freshUnseen) }
    }

    // ---- navigation ------------------------------------------------------------------------

    fun go(level: Level) {
        _state.update { it.copy(stack = it.stack + level, focus = 0, letter = null) }
        onLevel(level)
    }

    /** Same depth, different filter (chips). */
    fun replace(level: Level) {
        _state.update { it.copy(stack = it.stack.dropLast(1) + level, focus = 0, letter = null) }
        onLevel(level)
    }

    /** Back one level; at the root, close. */
    fun back() {
        val s = _state.value
        if (s.atRoot) { close(); onClosed(); return }
        _state.update { it.copy(stack = it.stack.dropLast(1), focus = 0, letter = null, listening = false) }
    }

    /** A crumb: that level. */
    fun crumb(index: Int) {
        val s = _state.value
        if (index !in s.stack.indices || index == s.stack.lastIndex) return
        _state.update { it.copy(stack = it.stack.take(index + 1), focus = 0, letter = null) }
    }

    fun openPlayIn() {
        if (_state.value.level == Level.PlayIn) { back(); return }
        val i = MaRooms.NAMES.indexOf(_state.value.room).coerceAtLeast(0)
        go(Level.PlayIn)
        _state.update { it.copy(focus = i) }
    }

    fun pickRoom(name: String) {
        val r = _state.value.rooms.firstOrNull { it.name == name }
        if (r?.entity == null) { toast("$name isn't in Music Assistant"); return }
        _state.update { it.copy(room = name) }
        if (_state.value.level == Level.PlayIn) back()
        toast("Playing in $name")
    }

    private fun onLevel(level: Level) {
        when (level) {
            is Level.Ma -> loadMa(level.key, level.entity, level.id, level.type)
            is Level.MaPage -> if (level.item.canExpand) loadMa(level.key, level.entity, level.item.contentId, level.item.contentType)
            is Level.AlbumPage -> loadTracks(level.album.uri)
            is Level.Fresh -> markFreshSeen()
            else -> {}
        }
    }

    // ---- tiles and actions ------------------------------------------------------------------

    /** The tile at [i] in the current row: open it, or play it. */
    fun tap(i: Int) {
        val t = Rows.row(_state.value).getOrNull(i) ?: return
        _state.update { it.copy(focus = i) }
        activate(t)
    }

    fun activate(t: Tile) {
        if (!t.enabled) { t.sub?.let { toast("${t.title}: $it") }; return }
        when (val a = t.action) {
            is TileAction.Open -> go(a.level)
            is TileAction.Play -> play(a.target, Enqueue.NOW, t.key)
            is TileAction.Room -> pickRoom(a.name)
            is TileAction.Chip -> searchChip(a.chip)
            TileAction.Retry -> retry()
            TileAction.None -> {}
        }
    }

    /** The corner play button: Play now straight away. */
    fun playCorner(t: Tile) { t.play?.let { play(it, Enqueue.NOW, t.key) } }

    enum class Enqueue(val ha: String) { NOW("replace"), NEXT("next"), ADD("add") }

    /** A page's button. */
    fun pageAction(a: PageAction) {
        val lv = _state.value.level
        when (a.kind) {
            PageAction.Kind.PLAY_NOW -> a.target?.let { play(it, Enqueue.NOW, pageKey(lv)) }
            PageAction.Kind.PLAY_NEXT -> a.target?.let { play(it, Enqueue.NEXT, pageKey(lv)) }
            PageAction.Kind.ADD -> a.target?.let { play(it, Enqueue.ADD, pageKey(lv)) }
            PageAction.Kind.KEEP -> freshVerdict(lv, keep = true)
            PageAction.Kind.SKIP -> freshVerdict(lv, keep = false)
        }
    }

    private fun pageKey(lv: Level): String = when (lv) {
        is Level.SetPage -> lv.set.id
        is Level.AlbumPage -> lv.album.id
        is Level.MaPage -> lv.item.contentId
        is Level.FreshPage -> lv.item.id
        else -> lv.crumb
    }

    /** A track card on an album page: the album from that track. */
    fun playTrack(i: Int) {
        val lv = _state.value.level
        val t = Rows.trackTargets(_state.value).getOrNull(i) ?: return
        play(t, Enqueue.NOW, pageKey(lv))
    }

    fun play(t: PlayTarget, how: Enqueue, key: String) {
        val s = _state.value
        val connected = ha.connection.value == ConnState.CONNECTED || ha.connection.value == ConnState.DEMO
        if (!connected) { toast("Didn't work: HA offline"); return }
        if (t.sonos) {
            ha.call(ServiceCall("media_player", "play_media", E.PLAYER, buildMap {
                put("media_content_id", t.mediaId); put("media_content_type", t.mediaType)
                if (how != Enqueue.NOW) put("enqueue", how.ha)
            }, t.label))
        } else {
            val entity = s.roomEntity()
            if (entity == null) { toast("${s.room} isn't in Music Assistant"); return }
            ha.call(ServiceCall("music_assistant", "play_media", entity, buildMap {
                put("media_id", t.mediaId); put("media_type", t.mediaType); put("enqueue", how.ha)
                if (t.album || t.mediaType == "track") put("shuffle", false)
                t.startItem?.let { put("start_item", it) }
            }, t.label))
        }
        when (how) {
            Enqueue.NOW -> {
                toast("Playing ${t.label}" + if (s.room != "Club") " in ${s.room}" else "")
                closeJob?.cancel()
                closeJob = scope.launch { delay(CLOSE_AFTER_PLAY_MS); close(); onClosed() }
            }
            Enqueue.NEXT -> { toast("Next: ${t.label}"); _state.update { it.copy(queued = it.queued + key) } }
            Enqueue.ADD -> { toast("Queued: ${t.label}"); _state.update { it.copy(queued = it.queued + key) } }
        }
    }

    // ---- knob --------------------------------------------------------------------------------

    /** How many targets the knob moves over on this level. */
    private fun targetCount(s: BrowserState): Int = if (s.level.isPage) Rows.pageActions(s).size + Rows.trackTargets(s).size else Rows.row(s).size

    /** A knob detent (or several): moves the focus; fast turns move 3 per detent, or a letter on A-Z lists. */
    fun turn(delta: Int) {
        knobUsed = true
        val now = clock()
        turnTimes.addLast(now)
        while (turnTimes.isNotEmpty() && now - turnTimes.first() > FAST_WINDOW_MS) turnTimes.removeFirst()
        val fast = turnTimes.size >= FAST_DETENTS
        val s = _state.value
        val n = targetCount(s)
        if (n == 0) return
        if (fast && s.level.alphabetical && !s.level.isPage) {
            val row = Rows.row(s)
            val cur = Fmt.letter(row.getOrNull(s.focus)?.title ?: "")
            val idx = if (delta > 0) row.indexOfFirst { Fmt.letter(it.title) > cur }.takeIf { it >= 0 } ?: s.focus
            else {
                val prev = row.take(s.focus).lastOrNull { Fmt.letter(it.title) < cur }?.let { Fmt.letter(it.title) }
                if (prev == null) 0 else row.indexOfFirst { Fmt.letter(it.title) == prev }
            }
            _state.update { it.copy(focus = idx, letter = Fmt.letter(row.getOrNull(idx)?.title ?: "")) }
            letterJob?.cancel()
            letterJob = scope.launch { delay(LETTER_FADE_MS); _state.update { it.copy(letter = null) } }
            return
        }
        val step = if (fast) 3 * delta else delta
        _state.update { it.copy(focus = (it.focus + step).coerceIn(0, n - 1)) }
    }

    /** Knob push: open the focused tile; on a page, the focused button (Play now first); in Play in, that room. */
    fun push() {
        knobUsed = true
        val s = _state.value
        if (s.level.isPage) {
            val acts = Rows.pageActions(s)
            if (s.focus < acts.size) pageAction(acts[s.focus]) else playTrack(s.focus - acts.size)
            return
        }
        Rows.row(s).getOrNull(s.focus)?.let(::activate)
    }

    // ---- data -------------------------------------------------------------------------------

    /** Sets library (cached copy first, refetched when over 10 min old), MA root, rooms. */
    fun refresh() {
        scope.launch { loadLibrary(force = false) }
        scope.launch { loadFresh() }
        scope.launch { loadMaRoot() }
        updateRooms(ha.entities.value)
        scope.launch { resolveRoomsFromHa() }
    }

    fun retry() { scope.launch { loadLibrary(force = true) } }

    private suspend fun loadLibrary(force: Boolean) {
        val s = _state.value
        if (s.library.sets.isEmpty()) (sets as? SetsApi)?.cachedLibrary()?.let { lib -> _state.update { it.copy(library = lib, setsStatus = SetsStatus.OK) } }
        if (!force && clock() - libraryAt < LIBRARY_MAX_AGE_MS && _state.value.setsStatus == SetsStatus.OK) return
        if (_state.value.library.sets.isEmpty()) _state.update { it.copy(setsStatus = SetsStatus.LOADING) }
        val lib = sets.library()
        if (lib != null) {
            libraryAt = clock()
            _state.update { it.copy(library = lib, setsStatus = SetsStatus.OK) }
        } else if (_state.value.library.sets.isEmpty()) {
            _state.update { it.copy(setsStatus = SetsStatus.OFFLINE) }
        }
    }

    private suspend fun loadFresh() {
        val f = sets.fresh() ?: return
        _state.update { it.copy(fresh = f, freshUnseen = f.items.isNotEmpty() && f.week != prefs.freshSeenWeek) }
    }

    private fun markFreshSeen() {
        val w = _state.value.fresh.week
        if (w.isNotEmpty()) prefs.freshSeenWeek = w
        _state.update { it.copy(freshUnseen = false) }
    }

    private fun freshVerdict(lv: Level, keep: Boolean) {
        val item = (lv as? Level.FreshPage)?.item ?: return
        scope.launch {
            val ok = if (keep) sets.keep(item.id) else sets.skip(item.id)
            toast(when {
                !ok -> "Didn't work: Bæo Sets didn't answer"
                keep -> "Kept: it goes to the Inbox"
                else -> "Skipped"
            })
            if (ok) back()
        }
    }

    private suspend fun loadMaRoot() {
        if (_state.value.maRoot != null) return
        val entity = _state.value.roomEntity("Club") ?: "media_player.club_2"
        val root = HaBrowse.browse(ha, entity) ?: return
        val radio = root.children.firstOrNull { it.contentId == "radio" }?.let { HaBrowse.browse(ha, entity, it.contentId, it.contentType)?.children?.size } ?: 0
        _state.update { it.copy(maRoot = HaBrowse.maRoot(root.children, radio)) }
    }

    private fun loadMa(key: String, entity: String, id: String, type: String) {
        if (_state.value.ma[key] != null) return
        scope.launch {
            val node = HaBrowse.browse(ha, entity, id, type)
            _state.update { it.copy(ma = it.ma + (key to node)) }
        }
    }

    private fun loadTracks(uri: String) {
        if (_state.value.tracks.containsKey(uri)) return
        scope.launch { sets.tracks(uri)?.let { t -> _state.update { it.copy(tracks = it.tracks + (uri to t)) } } }
    }

    /** From the watched entities; Sonos favourites only while media_player.club is up. */
    fun updateRooms(ents: EntityMap) {
        val rooms = MaRooms.resolve(ents.values)
        val sonos = ents[E.PLAYER]?.let { it.state != "unavailable" } == true
        val members = ents[E.PLAYER]?.attrStringList("group_members").orEmpty()
        val joined = E.ROOMS.filter { it.player in members }.map { it.name }.toSet()
        _state.update { s -> s.copy(rooms = if (MaRooms.complete(rooms) || s.rooms.none { it.entity != null }) rooms else s.rooms, sonosUp = sonos, joined = joined) }
    }

    /** MA reloads rename players: when the watched ids don't cover every room, ask HA for all states once. */
    private var roomsAskedAt = 0L
    private suspend fun resolveRoomsFromHa() {
        if (MaRooms.complete(_state.value.rooms) || clock() - roomsAskedAt < LIBRARY_MAX_AGE_MS) return
        roomsAskedAt = clock()
        val all = MaRooms.parseStates(ha.command(kotlinx.serialization.json.buildJsonObject { put("type", kotlinx.serialization.json.JsonPrimitive("get_states")) }, 15_000))
        if (all.isNotEmpty()) _state.update { it.copy(rooms = MaRooms.resolve(all)) }
    }

    // ---- search (step 5) ---------------------------------------------------------------------

    /** The mic in the header (and the small top key held while the browser is open). */
    fun startVoiceSearch() {
        val v = voiceSearch ?: run { toast("Voice isn't available"); return }
        if (!isOpen) return
        val started = v { text -> scope.launch { heard(text) } }
        if (!started) { toast("Voice is busy"); return }
        if (_state.value.level == Level.Listening) return
        _state.update { it.copy(listening = true) }
        go(Level.Listening)
    }

    /** What Whisper heard: the results level replaces Listening (a second hold searches again). */
    fun heard(text: String?) {
        val s = _state.value
        val onListening = s.level == Level.Listening
        _state.update { it.copy(listening = false) }
        if (text.isNullOrBlank()) {
            toast("Didn't catch that")
            if (onListening) back()
            return
        }
        val lv = Level.Search(text)
        if (onListening) replace(lv) else go(lv)
        search(text)
    }

    /** Typed or heard: Bæo Sets and MA's library at once; streaming only on the Streaming chip. */
    fun search(q: String) {
        _state.update { it.copy(heard = q, search = it.search + (q to SearchResults())) }
        val entity = _state.value.roomEntity("Club") ?: "media_player.club_2"
        scope.launch {
            val r = sets.search(q, streaming = false)
            _state.update { st -> st.copy(search = st.search + (q to (st.search[q] ?: SearchResults()).copy(sets = r ?: SetsSearch(emptyList(), emptyList(), emptyList())))) }
        }
        scope.launch {
            val all = HaBrowse.search(ha, entity, q).orEmpty()
            val lib = all.filter { it.contentId.startsWith("library://") }
            val streaming = all.filter { !it.contentId.startsWith("library://") }
            _state.update { st -> st.copy(search = st.search + (q to (st.search[q] ?: SearchResults()).copy(ma = lib, streaming = streaming, done = true))) }
        }
    }

    fun searchChip(chip: SearchChip) {
        val lv = _state.value.level as? Level.Search ?: return
        replace(lv.copy(chip = if (lv.chip == chip) SearchChip.All else chip))
    }
}
