package cloud.baes.ultrabar.input

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Hardware modules the app listens to. */
enum class Module { DOT_KEY, KNOB_KEY, SENSE_CUBE }

/**
 * The DotKey's three keys by SDK keyCode. Bae's CAN capture on the real bar (2026-12-11,
 * canId 0x054: the last data byte is the key index) and the desktop editor's Button 1/2/3 to
 * keyCode 2/1/0 table agree: 2 = small top, 1 = small bottom, 0 = the big pill (one key).
 */
object DotKeys {
    const val BIG = 0
    const val SMALL_BOTTOM = 1
    const val SMALL_TOP = 2
    fun name(key: Int): String = when (key) { BIG -> "big"; SMALL_BOTTOM -> "small bottom"; SMALL_TOP -> "small top"; else -> "key $key" }
}

/** Raw module events, already normalised from whichever source produced them. */
sealed interface ModuleEvent {
    /** True when another app was in front (SDK appState = background). */
    val background: Boolean

    /**
     * A key edge. [key] is the DotKey keyCode ([DotKeys]); the KnobKey's push button is key 0.
     * [repeat] climbs while a key is held (SDK repeatCount); gestures are timed, not counted.
     */
    data class Key(val module: Module, val key: Int, val down: Boolean, val repeat: Int = 0, override val background: Boolean = false) : ModuleEvent

    /** One KnobKey detent: +1 clockwise, -1 counter-clockwise. */
    data class Rotate(val delta: Int, override val background: Boolean = false) : ModuleEvent

    /** SenseCube reading (illuminance / temperature / humidity / presence). Kept for B1's MQTT. */
    data class Sense(val kind: String, val value: Double?, val present: Boolean? = null, val unit: String? = null, override val background: Boolean = true) : ModuleEvent
}

/** Where sources deliver events. */
fun interface ModuleEventSink {
    fun onEvent(e: ModuleEvent)
}

/**
 * Anything that produces module events: the LineOS SDK on the bar ([SdkModuleEvents]) or the
 * keyboard in the emulator ([FakeModuleEvents]). Both push into the same sink, so the
 * controller's key map and gesture timing are exercised identically by either.
 */
interface ModuleEventSource {
    val name: String
    /** Human-readable status for the settings screen ("registered", "no LineOS", ...). */
    val status: String
}

/** Merges every source into one stream; the controller collects [events]. */
class ModuleEventBus : ModuleEventSink {
    private val _events = MutableSharedFlow<ModuleEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<ModuleEvent> = _events.asSharedFlow()
    private val sources = mutableListOf<ModuleEventSource>()

    override fun onEvent(e: ModuleEvent) { _events.tryEmit(e) }
    fun register(s: ModuleEventSource) = synchronized(sources) { if (s !in sources) sources += s }
    fun unregister(s: ModuleEventSource) = synchronized(sources) { sources -= s }
    fun statuses(): List<String> = synchronized(sources) { sources.map { "${it.name}: ${it.status}" } }
}
