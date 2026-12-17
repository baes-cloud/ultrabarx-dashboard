package cloud.baes.ultrabar.core

import cloud.baes.ultrabar.input.DotKeys
import cloud.baes.ultrabar.input.Gesture
import cloud.baes.ultrabar.input.KeyId
import cloud.baes.ultrabar.input.Module

/** What a hardware gesture asks the bar to do. Pure data, so the map unit-tests on its own. */
sealed interface BarAction {
    data object None : BarAction
    data object PlayPause : BarAction
    data object Next : BarAction
    data object Previous : BarAction
    data object OpenPlaylists : BarAction
    data object ClosePlaylists : BarAction
    data class PlayMix(val index: Int) : BarAction
    data object BlindsHold : BarAction
    data object AlarmSnooze : BarAction
    data object AlarmStop : BarAction
    data object NextPage : BarAction
    /** Go to Media; [bringForward] also brings the bar's screen over another app. */
    data class Media(val bringForward: Boolean) : BarAction
    data object TvOn : BarAction
    data object TvPlex : BarAction
    data object NextScene : BarAction
    data object LightsOff : BarAction
    data object LightsOffOutsideClub : BarAction
    data object ToggleAircon : BarAction
    data object ToggleMirrorBall : BarAction
    data object ToggleSheerBlinds : BarAction
    data object ToggleSofaBlinds : BarAction
    data object StopBlinds : BarAction
    data object SonosTvUngroup : BarAction
    /** Push-to-talk: start on hold, stop (end of audio) on release. */
    data object VoiceStart : BarAction
    data object VoiceStop : BarAction
    /** The media browser (B10): knob push = open / Play now / pick, double = back, hold = close. */
    data object BrowserPush : BarAction
    data object BrowserBack : BarAction
    data object BrowserClose : BarAction
    /** Knob hold on Media when the browser was open in the last 2 minutes: back where it was. */
    data object BrowserReopen : BarAction
    /** Small top hold while the browser is open: speech to text into the browser's search. */
    data object VoiceSearchStart : BarAction
    /** Light popup (B14): knob push toggles the open lamp, hold closes. */
    data object LightToggle : BarAction
    data object LightClose : BarAction
    /** Plex browser on TV (B14): knob push opens/plays, double = back, hold = close / reopen. */
    data object PlexPush : BarAction
    data object PlexBack : BarAction
    data object PlexClose : BarAction
    data object PlexReopen : BarAction
    data object PlexVoiceSearchStart : BarAction
}

/** What the map needs to know about the bar right now. */
data class KeyContext(
    val page: Page = Page.MEDIA,
    val pickerOpen: Boolean = false,
    val alarmRinging: Boolean = false,
    /** Another app is in front (SDK appState = background). */
    val background: Boolean = false,
    /** Push-to-talk on the small top key's hold is switched on in Settings. */
    val voicePtt: Boolean = true,
    /** A push-to-talk started by this key is still listening. */
    val voiceHeld: Boolean = false,
    /** The media browser is showing on Media (B10). */
    val browserOpen: Boolean = false,
    /** The browser was open in the last 2 minutes (knob hold on Media reopens it). */
    val browserRecent: Boolean = false,
    /** The light popup is open on Lights (B14). */
    val lightPopupOpen: Boolean = false,
    /** The Plex browser is showing on TV (B14). */
    val plexOpen: Boolean = false,
    /** The Plex browser was open in the last 2 minutes (knob hold on TV reopens it). */
    val plexRecent: Boolean = false,
)

/**
 * The bar's key map, as a pure function of gesture + context.
 *
 *  KnobKey push        = play/pause, double = next, triple = previous, hold = Sonos TV input + ungroup
 *                        (Picker/LightPopup/Browser/Plex open: push acts, hold closes. Work alarm ringing: push = snooze, hold = stop.)
 *  DotKey big pill     = tap = toggle sheer blinds, double = stop moving blinds, hold = toggle sofa blinds
 *  DotKey small top    = tap = toggle aircon, double = toggle disco ball, hold = push-to-talk Assist (release ends it)
 *  DotKey small bottom = tap = next scene (downlight-safe), double = non-club lights off, hold = all lights off
 *
 * Keys by position (Bae, 2026-12-11, from the real bar; keyCodes in [DotKeys]).
 * With push-to-talk off in Settings, small top hold toggles aircon. No gesture ever
 * unlocks the door or lets anyone in.
 */
object KeyMap {
    /** How many taps a key can take, so a single press fires at once when there is no double. */
    fun maxTaps(id: KeyId, alarmRinging: Boolean): Int = when {
        id.module == Module.KNOB_KEY && alarmRinging -> 1
        id.module == Module.KNOB_KEY -> 3
        id.module == Module.DOT_KEY -> 2
        else -> 1
    }

    /** Context-aware tap cap so single-tap popups (picker, light popup) and 2-tap browsers respond faster. */
    fun maxTaps(id: KeyId, ctx: KeyContext): Int = when {
        id.module == Module.KNOB_KEY && ctx.alarmRinging -> 1
        id.module == Module.KNOB_KEY && !ctx.background && (ctx.pickerOpen || (ctx.lightPopupOpen && ctx.page == Page.LIGHTS)) -> 1
        id.module == Module.KNOB_KEY && !ctx.background && ((ctx.browserOpen && ctx.page == Page.MEDIA) || (ctx.plexOpen && ctx.page == Page.TV)) -> 2
        else -> maxTaps(id, ctx.alarmRinging)
    }

    fun map(id: KeyId, g: Gesture, ctx: KeyContext): BarAction = when (id.module) {
        Module.KNOB_KEY -> knob(g, ctx)
        Module.DOT_KEY -> dot(id.key, g, ctx)
        Module.SENSE_CUBE -> BarAction.None
    }

    private fun knob(g: Gesture, ctx: KeyContext): BarAction {
        if (ctx.alarmRinging) return when (g) {
            is Gesture.Tap -> BarAction.AlarmSnooze
            Gesture.Hold -> BarAction.AlarmStop
            Gesture.HoldEnd -> BarAction.None
        }
        if (ctx.pickerOpen && !ctx.background) return when (g) {
            is Gesture.Tap -> BarAction.PlayMix(-1) // -1 = the picker's current row
            Gesture.Hold -> BarAction.ClosePlaylists
            Gesture.HoldEnd -> BarAction.None
        }
        if (ctx.lightPopupOpen && ctx.page == Page.LIGHTS && !ctx.background) return when (g) {
            is Gesture.Tap -> BarAction.LightToggle
            Gesture.Hold -> BarAction.LightClose
            Gesture.HoldEnd -> BarAction.None
        }
        if (ctx.browserOpen && ctx.page == Page.MEDIA && !ctx.background) return when (g) {
            is Gesture.Tap -> when (g.count) {
                1 -> BarAction.BrowserPush
                2 -> BarAction.BrowserBack
                else -> BarAction.None
            }
            Gesture.Hold -> BarAction.BrowserClose
            Gesture.HoldEnd -> BarAction.None
        }
        if (ctx.plexOpen && ctx.page == Page.TV && !ctx.background) return when (g) {
            is Gesture.Tap -> when (g.count) {
                1 -> BarAction.PlexPush
                2 -> BarAction.PlexBack
                else -> BarAction.None
            }
            Gesture.Hold -> BarAction.PlexClose
            Gesture.HoldEnd -> BarAction.None
        }
        return when (g) {
            is Gesture.Tap -> when (g.count) {
                1 -> BarAction.PlayPause
                2 -> BarAction.Next
                else -> BarAction.Previous
            }
            Gesture.Hold -> BarAction.SonosTvUngroup
            Gesture.HoldEnd -> BarAction.None
        }
    }

    private fun dot(key: Int, g: Gesture, ctx: KeyContext): BarAction = when (key) {
        DotKeys.BIG -> when (g) {
            is Gesture.Tap -> if (g.count >= 2) BarAction.StopBlinds else BarAction.ToggleSheerBlinds
            Gesture.Hold -> BarAction.ToggleSofaBlinds
            Gesture.HoldEnd -> BarAction.None
        }
        DotKeys.SMALL_TOP -> when (g) {
            is Gesture.Tap -> if (g.count >= 2) BarAction.ToggleMirrorBall else BarAction.ToggleAircon
            Gesture.Hold -> when {
                !ctx.voicePtt -> BarAction.ToggleAircon
                ctx.browserOpen && ctx.page == Page.MEDIA && !ctx.background -> BarAction.VoiceSearchStart
                ctx.plexOpen && ctx.page == Page.TV && !ctx.background -> BarAction.PlexVoiceSearchStart
                else -> BarAction.VoiceStart
            }
            Gesture.HoldEnd -> if (ctx.voiceHeld) BarAction.VoiceStop else BarAction.None
        }
        DotKeys.SMALL_BOTTOM -> when (g) {
            is Gesture.Tap -> if (g.count >= 2) BarAction.LightsOffOutsideClub else BarAction.NextScene
            Gesture.Hold -> BarAction.LightsOff
            Gesture.HoldEnd -> BarAction.None
        }
        else -> BarAction.None
    }
}
