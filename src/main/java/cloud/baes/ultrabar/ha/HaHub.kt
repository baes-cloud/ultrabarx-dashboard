package cloud.baes.ultrabar.ha

import cloud.baes.ultrabar.core.E
import cloud.baes.ultrabar.core.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.io.File

/** No URL/token yet: shows nothing and says so when a button is pressed. */
class NoHa : HaApi {
    override val connection: StateFlow<ConnState> = MutableStateFlow(ConnState.NOT_CONFIGURED)
    override val entities: StateFlow<EntityMap> = MutableStateFlow(emptyMap())
    private val _outcomes = MutableSharedFlow<CallOutcome>(extraBufferCapacity = 4)
    override val outcomes: SharedFlow<CallOutcome> = _outcomes.asSharedFlow()
    override fun start() {}
    override fun stop() {}
    override fun call(call: ServiceCall) { _outcomes.tryEmit(CallOutcome(call, false, "set up HA in Settings")) }
    override suspend fun fetchBytes(path: String): ByteArray? = null
}

/**
 * The app's one HaApi. Swaps the real client, the demo house or [NoHa] when settings change,
 * and exposes whichever is current through stable flows.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HaHub(
    private val scope: CoroutineScope,
    private val cacheDir: File?,
    initial: HaApi = NoHa(),
) : HaApi {
    private val current = MutableStateFlow(initial)
    val currentApi: StateFlow<HaApi> = current.asStateFlow()
    private var key: List<Any>? = null

    override val connection: StateFlow<ConnState> =
        current.flatMapLatest { it.connection }.stateIn(scope, SharingStarted.Eagerly, initial.connection.value)
    override val entities: StateFlow<EntityMap> =
        current.flatMapLatest { it.entities }.stateIn(scope, SharingStarted.Eagerly, initial.entities.value)
    private val _outcomes = MutableSharedFlow<CallOutcome>(extraBufferCapacity = 16)
    override val outcomes: SharedFlow<CallOutcome> = _outcomes.asSharedFlow()

    init {
        current.flatMapLatest { it.outcomes }.onEach { _outcomes.emit(it) }.launchIn(scope)
    }

    fun configure(s: Settings) {
        val extras = listOf(s.plexAdbEntity.trim(), s.plexTvEntity.trim(), s.plexPlayEntity.trim()).filter { it.isNotBlank() }
        val k = listOf(s.demo, s.haUrl.trim(), s.token.trim(), extras)
        if (k == key) return
        key = k
        val next: HaApi = when {
            s.demo -> DemoHa()
            s.haConfigured -> HaClient(
                baseUrl = s.haUrl.trim(),
                token = s.token.trim(),
                watchIds = E.WATCH + extras,
                cache = cacheDir?.let { FileEntityCache(File(it, "entities.json")) },
            )
            else -> NoHa()
        }
        val old = current.value
        current.value = next
        old.stop()
        next.start()
    }

    /** For tests and previews: use this exact HaApi. */
    fun use(api: HaApi) {
        key = null
        val old = current.value
        current.value = api
        if (old !== api) old.stop()
        api.start()
    }

    override fun start() {}
    override fun stop() { current.value.stop() }
    override fun call(call: ServiceCall) = current.value.call(call)
    override suspend fun fetchBytes(path: String): ByteArray? = current.value.fetchBytes(path)
    override fun onNetworkAvailable() = current.value.onNetworkAvailable()
    override fun startAssist(request: kotlinx.serialization.json.JsonObject, onEvent: (kotlinx.serialization.json.JsonObject) -> Unit): AssistRun? =
        current.value.startAssist(request, onEvent)
    override suspend fun listPipelines(): List<PipelineInfo>? = current.value.listPipelines()
    override suspend fun callWithResponse(domain: String, service: String, entityIds: List<String>, data: Map<String, Any?>) =
        current.value.callWithResponse(domain, service, entityIds, data)
    override suspend fun command(msg: kotlinx.serialization.json.JsonObject, timeoutMs: Long) = current.value.command(msg, timeoutMs)
}
