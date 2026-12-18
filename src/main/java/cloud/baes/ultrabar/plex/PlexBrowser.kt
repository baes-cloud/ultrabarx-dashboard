package cloud.baes.ultrabar.plex

import androidx.compose.runtime.Immutable
import cloud.baes.ultrabar.browser.Fmt
import cloud.baes.ultrabar.browser.Thumbs
import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.DemoHa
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
import kotlinx.coroutines.withTimeoutOrNull

/** Where the Plex browser is in its navigation stack. */
@Immutable
sealed interface PlexLevel {
    val alphabetical: Boolean get() = false

    /** Root shelves (On Deck, New TV, Added TV, Added Movies) with quick access to every library. */
    data class Shelves(val shelf: PlexShelf = PlexShelf.ON_DECK) : PlexLevel

    /** Full library poster strip (Movies, TV, MTV) with A-Z, Recently added, Unwatched + paging. */
    data class Library(val section: PlexSection, val sort: PlexSort = PlexSort.TITLE) : PlexLevel {
        override val alphabetical: Boolean get() = sort.alphabetical
        val pageKey: String get() = "${section.key}:${sort.name}"
    }

    /** TV show drill-down: season chips (starting on first unwatched season, or [initialSeasonKey]) + 16:9 episode cards. */
    data class Show(val key: String, val title: String, val initialSeasonKey: String? = null) : PlexLevel

    /** Typed or voice search across Movies, TV shows, Episodes and MTV. */
    data class Search(val query: String = "") : PlexLevel

    /** Whisper STT-only listening state (from the mic button or DotKey small-top hold). */
    data object Listening : PlexLevel
}

@Immutable
data class PlexState(
    val open: Boolean = false,
    val stack: List<PlexLevel> = listOf(PlexLevel.Shelves()),
    val focus: Int = 0,
    val letter: Char? = null,
    val sections: List<PlexSection> = PlexUrl.DEFAULT_SECTIONS,
    val machineId: String? = null,
    val shelves: Map<PlexShelf, PlexPage> = emptyMap(),
    val libraries: Map<String, PlexPage> = emptyMap(),
    val seasons: Map<String, List<PlexEntry>> = emptyMap(),
    val pickedSeason: Map<String, Int> = emptyMap(),
    val episodes: Map<String, List<PlexEntry>> = emptyMap(),
    val showErrors: Map<String, String> = emptyMap(),
    val searchQuery: String = "",
    val searchGroups: List<Pair<String, List<PlexEntry>>>? = null,
    val searchError: String? = null,
    val searchBusy: Boolean = false,
    val listening: Boolean = false,
    val playStatus: String? = null,
    val loadingKey: String? = null,
) {
    val level: PlexLevel get() = stack.last()
    val atRoot: Boolean get() = stack.size == 1

    /** Flat list of entries currently shown in the horizontal row (for knob focus and push). */
    fun currentEntries(): List<PlexEntry> = when (val lv = level) {
        is PlexLevel.Shelves -> shelves[lv.shelf]?.items.orEmpty()
        is PlexLevel.Library -> libraries[lv.pageKey]?.items.orEmpty()
        is PlexLevel.Show -> {
            val sn = seasons[lv.key].orEmpty().getOrNull(pickedSeason[lv.key] ?: 0)
            sn?.let { episodes[it.key] }.orEmpty()
        }
        is PlexLevel.Search -> searchGroups.orEmpty().flatMap { it.second }
        PlexLevel.Listening -> emptyList()
    }
}

/**
 * Plex browser on the TV tab (B14): full parity with the Astrion remote's PlexCard + PlexBrowseCard
 * + PlexPlayback. Direct LAN/HTTPS metadata & transcoded posters, cold-TV wake + CEC One Touch Play
 * + Plex Android TV deep link via Home Assistant, plus KnobKey navigation and Whisper voice search.
 */
class PlexBrowser(
    private val scope: CoroutineScope,
    private val ha: HaApi,
    private val settings: StateFlow<Settings>,
    private val sourceFor: ((Settings) -> PlexSource)? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val liveApi = PlexApi { settings.value }
    companion object {
        const val KEEP_MS = 120_000L
        const val PAGE_SIZE = 60
        const val PLEX_APP = "com.plexapp.android"
        const val WAKE_TIMEOUT_MS = 25_000L
        const val OPEN_TIMEOUT_MS = 10_000L
        const val FAST_WINDOW_MS = 200L
        const val FAST_DETENTS = 4
        const val LETTER_FADE_MS = 600L
        const val SEARCH_DEBOUNCE_MS = 400L
    }

    private val _state = MutableStateFlow(PlexState())
    val state: StateFlow<PlexState> = _state.asStateFlow()

    var toast: (String) -> Unit = {}
    var onClosed: () -> Unit = {}
    var voiceSearch: ((onText: (String?) -> Unit) -> Boolean)? = null
    var voiceStop: () -> Unit = {}
    var micLevel: StateFlow<Float>? = null
    var thumbs: Thumbs? = null

    var knobUsed: Boolean = false
        private set

    private var closedAt = 0L
    private var hiddenAt = 0L
    private var lastSourceKey: String? = null
    private var playJob: Job? = null
    private var searchJob: Job? = null
    private var letterJob: Job? = null
    private val turnTimes = ArrayDeque<Long>()

    val isOpen: Boolean get() = _state.value.open
    fun source(): PlexSource = sourceFor?.invoke(settings.value) ?: if (settings.value.demo) DemoPlexSource else liveApi
    fun recentlyOpen(): Boolean = isOpen || (closedAt > 0 && clock() - closedAt < KEEP_MS)

    private fun sourceKey(): String {
        val s = settings.value
        return "${s.demo}|${s.plexUrl.trim()}|${s.plexToken.trim().hashCode()}"
    }

    // ---- open / close / hide ---------------------------------------------------------------

    fun open(at: PlexLevel = PlexLevel.Shelves()) {
        val sk = sourceKey()
        if (lastSourceKey != null && lastSourceKey != sk) resetCache()
        lastSourceKey = sk
        knobUsed = false
        val stack = if (at is PlexLevel.Shelves) listOf(at) else listOf(PlexLevel.Shelves(), at)
        _state.update { it.copy(open = true, stack = stack, focus = 0, letter = null, listening = false, playStatus = null) }
        scope.launch { loadIdentityAndSections() }
        // Stale-while-revalidate when opening onto a shelf so On Deck stays fresh after watching.
        if (at is PlexLevel.Shelves) loadShelf(at.shelf, force = true) else onLevel(at)
    }

    /**
     * The TV page's On Deck preview (v1.2.0): loads the server's sections and On Deck without
     * opening the browser, so the knob and keys keep their TV meaning until Bae opens it.
     */
    fun preload(force: Boolean = false) {
        if (!source().configured) return
        scope.launch { loadIdentityAndSections() }
        loadShelf(PlexShelf.ON_DECK, force)
    }

    fun reopen() {
        if (clock() - closedAt >= KEEP_MS && clock() - hiddenAt >= KEEP_MS) { open(); return }
        _state.update { it.copy(open = true) }
        val lv = _state.value.level
        if (lv is PlexLevel.Shelves) loadShelf(lv.shelf, force = true) else onLevel(lv)
    }

    fun close() {
        if (!isOpen) return
        if (_state.value.listening) voiceStop()
        closedAt = clock()
        _state.update { it.copy(open = false, listening = false, letter = null) }
    }

    fun hide() {
        if (!isOpen) return
        if (_state.value.listening) voiceStop()
        hiddenAt = clock()
        _state.update { it.copy(open = false, listening = false, letter = null) }
    }

    fun showIfHidden(): Boolean {
        if (isOpen || hiddenAt == 0L || clock() - hiddenAt >= KEEP_MS) return false
        hiddenAt = 0
        _state.update { it.copy(open = true) }
        return true
    }

    fun clear() {
        playJob?.cancel()
        searchJob?.cancel()
        closedAt = 0; hiddenAt = 0
        _state.update { PlexState(sections = it.sections, machineId = it.machineId) }
    }

    private fun resetCache() {
        _state.update {
            it.copy(
                machineId = null, sections = PlexUrl.DEFAULT_SECTIONS,
                shelves = emptyMap(), libraries = emptyMap(),
                seasons = emptyMap(), pickedSeason = emptyMap(), episodes = emptyMap(),
                searchGroups = null, searchError = null,
            )
        }
    }

    // ---- navigation ------------------------------------------------------------------------

    fun go(level: PlexLevel) {
        _state.update { it.copy(stack = it.stack + level, focus = 0, letter = null, listening = level == PlexLevel.Listening) }
        onLevel(level)
    }

    fun replace(level: PlexLevel) {
        _state.update { it.copy(stack = it.stack.dropLast(1) + level, focus = 0, letter = null, listening = level == PlexLevel.Listening) }
        onLevel(level)
    }

    fun back() {
        val s = _state.value
        if (s.listening) voiceStop()
        if (s.atRoot) { close(); onClosed(); return }
        _state.update { it.copy(stack = it.stack.dropLast(1), focus = 0, letter = null, listening = false) }
    }

    fun selectShelf(shelf: PlexShelf) {
        replace(PlexLevel.Shelves(shelf))
    }

    fun openSection(section: PlexSection, sort: PlexSort = PlexSort.TITLE) {
        val cur = _state.value.level
        val lv = PlexLevel.Library(section, sort)
        if (cur is PlexLevel.Library) replace(lv) else go(lv)
    }

    fun selectSort(sort: PlexSort) {
        val cur = _state.value.level as? PlexLevel.Library ?: return
        if (cur.sort == sort) return
        replace(cur.copy(sort = sort))
    }

    fun openSearch(initialQuery: String = "") {
        val lv = PlexLevel.Search(initialQuery)
        _state.update { it.copy(searchQuery = initialQuery) }
        if (_state.value.level is PlexLevel.Search) replace(lv) else go(lv)
    }

    fun selectSeason(showKey: String, index: Int) {
        val season = _state.value.seasons[showKey]?.getOrNull(index) ?: return
        _state.update { it.copy(pickedSeason = it.pickedSeason + (showKey to index), focus = 0) }
        loadEpisodes(showKey, season.key)
    }

    fun openEntry(e: PlexEntry) {
        when {
            e.playable -> play(e)
            e.type == "show" -> go(PlexLevel.Show(e.key, e.title))
            e.type == "season" -> go(PlexLevel.Show(e.parentKey ?: e.key, e.title, initialSeasonKey = e.key))
        }
    }

    fun refreshCurrent() {
        val lv = _state.value.level
        when (lv) {
            is PlexLevel.Shelves -> loadShelf(lv.shelf, force = true)
            is PlexLevel.Library -> {
                _state.update { it.copy(libraries = it.libraries - lv.pageKey) }
                loadMoreLibrary(lv)
            }
            is PlexLevel.Show -> loadShow(lv.key, lv.initialSeasonKey, force = true)
            is PlexLevel.Search -> if (_state.value.searchQuery.trim().length >= 2) runSearch(_state.value.searchQuery)
            PlexLevel.Listening -> {}
        }
    }

    private fun onLevel(level: PlexLevel) {
        when (level) {
            is PlexLevel.Shelves -> loadShelf(level.shelf, force = false)
            is PlexLevel.Library -> {
                val existing = _state.value.libraries[level.pageKey]
                if (existing == null || existing.error != null) loadMoreLibrary(level)
            }
            is PlexLevel.Show -> loadShow(level.key, level.initialSeasonKey, force = false)
            is PlexLevel.Search -> if (level.query.trim().length >= 2) runSearch(level.query)
            PlexLevel.Listening -> {}
        }
    }

    // ---- data loading ----------------------------------------------------------------------

    private suspend fun loadIdentityAndSections() {
        val src = source()
        if (!src.configured) return
        if (_state.value.machineId == null) {
            src.machineId()?.let { mid -> _state.update { it.copy(machineId = mid) } }
        }
        src.sections()?.let { secs ->
            if (secs.isNotEmpty()) _state.update { it.copy(sections = secs) }
        }
    }

    private fun loadShelf(shelf: PlexShelf, force: Boolean) {
        if (!force && _state.value.shelves[shelf]?.items?.isNotEmpty() == true) return
        val key = "shelf:${shelf.name}"
        if (_state.value.loadingKey == key) return
        _state.update { it.copy(loadingKey = key) }
        scope.launch {
            val src = source()
            val secs = _state.value.sections
            // All four shelves use 2:3 show/movie poster style (matching Astrion's PlexCard).
            val page = src.shelf(shelf.path(secs), shelfStyle = true)
            _state.update { st ->
                val keepPrev = page.error != null && st.shelves[shelf]?.items?.isNotEmpty() == true
                val next = if (keepPrev) st.shelves[shelf]!! else page
                st.copy(shelves = st.shelves + (shelf to next), loadingKey = if (st.loadingKey == key) null else st.loadingKey)
            }
        }
    }

    /** Paged fetch matching Astrion's `LibraryGrid.loadMore()`. */
    fun loadMoreLibrary(lv: PlexLevel.Library) {
        val pk = lv.pageKey
        val cur = _state.value.libraries[pk]
        if (cur != null && cur.error == null && cur.items.size >= cur.total) return
        if (_state.value.loadingKey == pk) return
        val start = if (cur?.error != null) 0 else cur?.items?.size ?: 0
        _state.update { it.copy(loadingKey = pk) }
        scope.launch {
            val page = source().library(lv.section.key, lv.sort, start, PAGE_SIZE)
            _state.update { st ->
                val prev = if (start == 0) emptyList() else st.libraries[pk]?.items.orEmpty()
                val merged = (prev + page.items).distinctBy { it.key }
                val next = PlexPage(merged, maxOf(page.total, merged.size), if (merged.isEmpty()) page.error else null)
                st.copy(libraries = st.libraries + (pk to next), loadingKey = if (st.loadingKey == pk) null else st.loadingKey)
            }
        }
    }

    private fun loadShow(showKey: String, initialSeasonKey: String?, force: Boolean) {
        if (!force && _state.value.seasons[showKey] != null) {
            val list = _state.value.seasons[showKey].orEmpty()
            val idx = initialSeasonKey?.let { sk -> list.indexOfFirst { it.key == sk }.takeIf { it >= 0 } }
                ?: _state.value.pickedSeason[showKey] ?: 0
            _state.update { it.copy(pickedSeason = it.pickedSeason + (showKey to idx)) }
            list.getOrNull(idx)?.let { loadEpisodes(showKey, it.key) }
            return
        }
        val key = "show:$showKey"
        _state.update { it.copy(loadingKey = key, showErrors = it.showErrors - showKey) }
        scope.launch {
            val seasons = source().children(showKey)
            if (seasons == null) {
                _state.update {
                    it.copy(
                        showErrors = it.showErrors + (showKey to "Can't load seasons from Plex"),
                        loadingKey = if (it.loadingKey == key) null else it.loadingKey,
                    )
                }
                return@launch
            }
            // Start on the requested season, else the first season with something unwatched.
            val picked = initialSeasonKey?.let { sk -> seasons.indexOfFirst { it.key == sk }.takeIf { it >= 0 } }
                ?: seasons.indexOfFirst { !it.watched }.takeIf { it >= 0 } ?: 0
            _state.update {
                it.copy(
                    seasons = it.seasons + (showKey to seasons),
                    pickedSeason = it.pickedSeason + (showKey to picked),
                    showErrors = it.showErrors - showKey,
                    loadingKey = if (it.loadingKey == key) null else it.loadingKey,
                )
            }
            seasons.getOrNull(picked)?.let { loadEpisodes(showKey, it.key) }
        }
    }

    private fun loadEpisodes(showKey: String, seasonKey: String) {
        if (_state.value.episodes[seasonKey] != null) return
        val key = "season:$seasonKey"
        _state.update { it.copy(loadingKey = key, showErrors = it.showErrors - showKey) }
        scope.launch {
            val eps = source().children(seasonKey)
            if (eps == null) {
                _state.update {
                    it.copy(
                        showErrors = it.showErrors + (showKey to "Can't load episodes from Plex"),
                        loadingKey = if (it.loadingKey == key) null else it.loadingKey,
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    episodes = it.episodes + (seasonKey to eps),
                    showErrors = it.showErrors - showKey,
                    loadingKey = if (it.loadingKey == key) null else it.loadingKey,
                )
            }
        }
    }

    // ---- search (typed + Whisper voice STT) ------------------------------------------------

    fun updateQuery(q: String) {
        _state.update { it.copy(searchQuery = q, searchError = null) }
        searchJob?.cancel()
        val trimmed = q.trim()
        if (trimmed.length < 2) {
            _state.update { it.copy(searchGroups = null, searchBusy = false) }
            return
        }
        searchJob = scope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            runSearch(trimmed)
        }
    }

    fun runSearch(q: String) {
        val trimmed = q.trim()
        if (trimmed.length < 2) return
        searchJob?.cancel()
        _state.update { it.copy(searchQuery = trimmed, searchBusy = true, searchError = null) }
        searchJob = scope.launch {
            val (groups, err) = source().search(trimmed)
            _state.update { it.copy(searchGroups = groups, searchError = err, searchBusy = false, focus = 0) }
        }
    }

    fun startVoiceSearch() {
        val v = voiceSearch ?: run { toast("Voice isn't available"); return }
        if (!isOpen) return
        val started = v { text -> scope.launch { heard(text) } }
        if (!started) { toast("Voice is busy"); return }
        if (_state.value.level == PlexLevel.Listening) return
        _state.update { it.copy(listening = true) }
        go(PlexLevel.Listening)
    }

    fun heard(text: String?) {
        val onListening = _state.value.level == PlexLevel.Listening
        _state.update { it.copy(listening = false) }
        if (text.isNullOrBlank()) {
            toast("Didn't catch that")
            if (onListening) back()
            return
        }
        val lv = PlexLevel.Search(text)
        _state.update { it.copy(searchQuery = text) }
        when {
            onListening && _state.value.stack.dropLast(1).lastOrNull() is PlexLevel.Search -> {
                _state.update { it.copy(stack = it.stack.dropLast(2) + lv, focus = 0, letter = null, listening = false) }
                onLevel(lv)
            }
            onListening || _state.value.level is PlexLevel.Search -> replace(lv)
            else -> go(lv)
        }
    }

    // ---- playback (exact Astrion cold-TV wake + CEC + Plex deep link) ----------------------

    fun play(item: PlexEntry) {
        playJob?.cancel()
        playJob = scope.launch {
            val ok = dispatchPlay(item) { msg -> _state.update { it.copy(playStatus = msg) } }
            delay(if (ok) 1_200L else 3_500L)
            _state.update { it.copy(playStatus = null) }
            if (ok) { close(); onClosed() }
        }
    }

    internal suspend fun dispatchPlay(item: PlexEntry, status: (String?) -> Unit): Boolean {
        val s = settings.value
        if (s.demo) {
            status("Playing ${item.title} on the TV")
            (ha as? DemoHa)?.set(
                E.VIDEO_PLAYERS.first(), "playing",
                "media_content_type" to if (item.type == "episode") "episode" else "movie",
                "media_title" to item.title,
                "app_name" to "Plex",
            )
            toast("Playing ${item.title}")
            return true
        }
        val connected = ha.connection.value == ConnState.CONNECTED
        if (!connected) {
            status("Home Assistant is offline")
            return false
        }
        val mid = _state.value.machineId ?: source().machineId()?.also { m -> _state.update { it.copy(machineId = m) } }
        if (mid == null) {
            status("Plex server unreachable")
            return false
        }
        val adbEntity = s.plexAdbEntity.trim().ifBlank { null }
        val tvEntity = s.plexTvEntity.trim().ifBlank { null }
        val playEntity = s.plexPlayEntity.trim().ifBlank { null }

        if (adbEntity == null) {
            val entity = playEntity ?: run { status("Set TV ADB or Plex player in Settings > Plex"); return false }
            val id = "plex://$mid/${item.key}" + if (item.resume) "?resume=1" else ""
            ha.call(ServiceCall("media_player", "play_media", entity, mapOf("media_content_type" to item.type, "media_content_id" to id), item.title))
            status("Playing ${item.title} on the TV")
            return true
        }

        status("Starting ${item.title}…")
        if (isAsleep(ha.entities.value[adbEntity]?.state)) {
            if (tvEntity != null) {
                ha.call(ServiceCall("media_player", "turn_on", tvEntity, label = "Wake TV"))
                status("Waking the TV…")
            }
            val awake = withTimeoutOrNull(WAKE_TIMEOUT_MS) {
                while (isAsleep(ha.entities.value[adbEntity]?.state)) delay(500)
                true
            }
            if (awake == null) {
                status("TV didn't wake. Try again")
                return false
            }
        }
        status("Opening Plex…")
        ha.call(ServiceCall("androidtv", "adb_command", adbEntity, mapOf("command" to PlexUrl.deepLink(mid, item.key)), item.title))
        val opened = withTimeoutOrNull(OPEN_TIMEOUT_MS) {
            while (ha.entities.value[adbEntity]?.attrString("app_id") != PLEX_APP) delay(500)
            true
        }
        val app = ha.entities.value[adbEntity]?.attrString("app_id")
        status(when {
            opened == true -> "Playing on the TV"
            app != null -> "Plex didn't open on the TV (showing $app)"
            else -> "Sent to TV"
        })
        return opened == true || app == null
    }

    private fun isAsleep(state: String?): Boolean =
        state == null || state == "off" || state == "unavailable" || state == "unknown"

    // ---- hardware knob navigation ----------------------------------------------------------

    fun turn(delta: Int) {
        knobUsed = true
        val now = clock()
        turnTimes.addLast(now)
        while (turnTimes.isNotEmpty() && now - turnTimes.first() > FAST_WINDOW_MS) turnTimes.removeFirst()
        val fast = turnTimes.size >= FAST_DETENTS
        val s = _state.value
        val items = s.currentEntries()
        if (items.isEmpty()) return

        if (fast && s.level.alphabetical) {
            val cur = Fmt.letter(items.getOrNull(s.focus)?.title ?: "")
            val idx = if (delta > 0) items.indexOfFirst { Fmt.letter(it.title) > cur }.takeIf { it >= 0 } ?: s.focus
            else {
                val prev = items.take(s.focus).lastOrNull { Fmt.letter(it.title) < cur }?.let { Fmt.letter(it.title) }
                if (prev == null) 0 else items.indexOfFirst { Fmt.letter(it.title) == prev }
            }
            _state.update { it.copy(focus = idx, letter = Fmt.letter(items.getOrNull(idx)?.title ?: "")) }
            letterJob?.cancel()
            letterJob = scope.launch { delay(LETTER_FADE_MS); _state.update { it.copy(letter = null) } }
            maybePageAhead(s.level, idx, items.size)
            return
        }

        val step = if (fast) 3 * delta else delta
        val next = (s.focus + step).coerceIn(0, items.lastIndex)
        _state.update { it.copy(focus = next) }
        maybePageAhead(s.level, next, items.size)
    }

    private fun maybePageAhead(lv: PlexLevel, idx: Int, size: Int) {
        if (lv is PlexLevel.Library && idx >= size - 10) loadMoreLibrary(lv)
    }

    fun push() {
        knobUsed = true
        val s = _state.value
        s.currentEntries().getOrNull(s.focus)?.let(::openEntry)
    }
}
