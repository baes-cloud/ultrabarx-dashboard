package cloud.baes.ultrabar.input

/**
 * Turns the SDK's ModuleEventPayload fields into [ModuleEvent]s. Kept free of SDK types so it
 * unit-tests on the JVM.
 *
 * Down/up: the SDK README says `event.action` 1 = down, 0 = up, but the event looks like a
 * forwarded Android KeyEvent, where ACTION_DOWN is 0. To be safe either way the parser learns
 * the mapping from the event itself: a down edge has eventTime == downTime (true of the
 * README sample, and of Android key events), and a repeatCount > 0 can only be a held key.
 * The first event that shows either fixes which action value means down; until then the
 * README's 1 = down is used. Verify on the bar on Friday (logcat tag UltraBarPlugin).
 */
class SdkEventParser {
    companion object {
        /**
         * LineOS occasionally tags events with `appState = "background"` even while MainActivity is
         * resumed (for example after a `showNewModule` popup or boot auto-launch). Trust our own
         * activity visibility when resumed so foreground UI (like VolumePopup) always shows.
         */
        fun effectiveAppState(sdkAppState: String?, visible: Boolean): String? =
            if (visible) "foreground" else sdkAppState
    }

    @Volatile var downAction: Int = 1
        private set
    @Volatile var downActionLearned = false
        private set

    fun parse(module: String?, action: String?, event: Any?, appState: String?): ModuleEvent? {
        val bg = appState == "background"
        val ev = event as? Map<*, *>
        return when (module) {
            "DOT_KEY" -> if (action == "button" && ev != null) key(Module.DOT_KEY, ev, bg) else null
            "KNOB_KEY" -> when (action) {
                "rotate" -> num(ev?.get("value"))?.toInt()?.takeIf { it != 0 }?.let { ModuleEvent.Rotate(it.coerceIn(-1, 1), bg) }
                "button" -> ev?.let { key(Module.KNOB_KEY, it, bg) }
                else -> null
            }
            "SENSE_CUBE" -> when (action) {
                "presence" -> ModuleEvent.Sense("presence", null, present = (event as? Boolean) ?: (ev?.get("value") as? Boolean))
                // "noise" is not in the SDK README but LineOS 1.0.10 sends it: {"unit":"dB","value":37} (bar log 2026-12-11).
                "illuminance", "temperature", "humidity", "noise" ->
                    ModuleEvent.Sense(action, num(ev?.get("value")), unit = ev?.get("unit")?.toString())
                else -> null
            }
            else -> null
        }
    }

    private fun key(m: Module, ev: Map<*, *>, bg: Boolean): ModuleEvent.Key? {
        val a = num(ev["action"])?.toInt() ?: return null
        val repeat = num(ev["repeatCount"])?.toInt() ?: 0
        if (!downActionLearned) {
            val downT = num(ev["downTime"])
            val evT = num(ev["eventTime"])
            when {
                repeat > 0 -> { downAction = a; downActionLearned = true }
                downT != null && evT != null && evT > downT -> { downAction = if (a == 0) 1 else 0; downActionLearned = true }
                downT != null && evT != null && evT == downT -> { downAction = a; downActionLearned = true }
            }
        }
        val code = if (m == Module.KNOB_KEY) 0 else (num(ev["keyCode"])?.toInt() ?: 0)
        return ModuleEvent.Key(m, code, down = a == downAction, repeat = repeat, background = bg)
    }

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }
}
