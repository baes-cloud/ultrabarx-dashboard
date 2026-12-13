package cloud.baes.ultrabar.input

import android.view.KeyEvent

/**
 * Keyboard stand-in for the modules, for the emulator (or a USB keyboard on the bar):
 *
 *   1 / 2 / 3                 DotKey big pill / small top / small bottom (hold for a long press)
 *   [ and ]  or  , and .      KnobKey turn left / right, one detent per press (auto-repeat spins)
 *   Space, Enter or K         KnobKey push (tap, double, triple, hold)
 *
 * Scriptable too: `adb shell input keyevent KEYCODE_2`, `adb shell input keyevent KEYCODE_RIGHT_BRACKET`.
 * Only active when "Keyboard as modules" is on (default in debug builds) and no text field
 * has focus (MainActivity checks).
 */
class FakeModuleEvents(private val sink: ModuleEventSink) : ModuleEventSource {
    override val name = "Keyboard"
    @Volatile var enabled = false
    override val status: String get() = if (enabled) "on (1 2 3 = DotKey big / top / bottom, [ ] = knob, Space = knob push)" else "off"

    /** Returns true if the key was turned into a module event (and should be swallowed). */
    fun handle(e: KeyEvent): Boolean {
        if (!enabled) return false
        val down = when (e.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return false
        }
        return when (e.keyCode) {
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> key(Module.DOT_KEY, DotKeys.BIG, down, e.repeatCount)
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> key(Module.DOT_KEY, DotKeys.SMALL_TOP, down, e.repeatCount)
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> key(Module.DOT_KEY, DotKeys.SMALL_BOTTOM, down, e.repeatCount)
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                key(Module.KNOB_KEY, 0, down, e.repeatCount)
            KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_COMMA -> { if (down) sink.onEvent(ModuleEvent.Rotate(-1)); true }
            KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_PERIOD -> { if (down) sink.onEvent(ModuleEvent.Rotate(+1)); true }
            else -> false
        }
    }

    private fun key(m: Module, k: Int, down: Boolean, repeat: Int): Boolean {
        sink.onEvent(ModuleEvent.Key(m, k, down, repeat))
        return true
    }
}
