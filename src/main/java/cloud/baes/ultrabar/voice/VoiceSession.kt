package cloud.baes.ultrabar.voice

import android.util.Log
import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.core.VoiceControl
import cloud.baes.ultrabar.ha.AssistRun
import cloud.baes.ultrabar.ha.ConnState
import cloud.baes.ultrabar.ha.HaApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.math.sqrt

enum class VoicePhase { IDLE, STARTING, LISTENING, PROCESSING, SPEAKING, DONE, ERROR }

data class VoiceState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val transcript: String = "",
    val reply: String = "",
    val error: String? = null,
    /** 0..1 mic level for the overlay. */
    val level: Float = 0f,
    /** Mic streaming to HA's wake word engine; no overlay while armed. */
    val armed: Boolean = false,
    /** Started by the wake word rather than a held key. */
    val fromWakeWord: Boolean = false,
    /** Speech to text only (the media browser's search): no intent, no reply, no Assist overlay. */
    val sttOnly: Boolean = false,
)

/** Plays Assist's spoken reply (bytes already fetched from HA). */
fun interface ReplyPlayer {
    fun play(audio: ByteArray, onDone: () -> Unit)
}

/**
 * Home Assistant Assist on the bar, the same protocol as the Astrion remote's VoiceSession
 * (read for reference): `assist_pipeline/run` on the existing socket, HA answers `run-start`
 * with an stt_binary_handler_id, the mic streams 16 kHz mono 16-bit PCM as binary frames
 * `[handler id][pcm]`, a frame of just the id ends the audio, then stt-end (transcript),
 * intent-end (reply text), tts-end (reply audio URL), run-end.
 *
 * Push-to-talk (DotKey small top hold): the run starts at stt with `no_vad` (letting go of the key is
 * the end of speech, so HA's VAD can't cut a pause short) and [pttStop] sends end-of-audio.
 * Wake word (Settings, off by default): the run starts at wake_word, also `no_vad`, and the
 * session ends the audio itself after ~0.9 s of quiet, as the Astrion found HA's VAD fails
 * straight after a wake word.
 *
 * Only the configured local pipeline ("Piks (local)") is used. If HA doesn't list it the
 * session fails rather than falling back to the preferred (cloud) pipeline.
 *
 * Graceful on a bar without a mic: no permission, no device or a silent device all end in
 * an ERROR state with a plain message, and [micStatus] says what happened for Settings.
 */
class VoiceSession(
    private val scope: CoroutineScope,
    private val ha: HaApi,
    private val mic: Mic,
    private val settings: () -> Settings,
    private val player: ReplyPlayer? = null,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : VoiceControl {
    companion object {
        private const val TAG = "UltraBarVoice"
        const val SAMPLE_RATE = 16_000
        /** 80 ms per frame, the window openWakeWord works in. */
        const val CHUNK_SAMPLES = 1280
        const val MAX_LISTEN_MS = 15_000L
        const val WAKE_TIMEOUT_S = 3_600
        private const val ROLLOVER_EARLY_S = 90
        private const val SPEECH_FACTOR = 2.5
        private const val MIN_SPEECH_RMS = 0.006
        private const val WAKE_SETTLE_MS = 300L
        private const val END_SILENCE_MS = 900L
        private const val NO_SPEECH_MS = 5_000L
        /** This long of pure digital silence = the "mic" is a dummy. */
        const val SILENT_MIC_MS = 2_500L
        private const val WAKE_BACKOFF_MIN_MS = 30_000L
        private const val WAKE_BACKOFF_MAX_MS = 10 * 60_000L
    }

    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    /** "untested", "ok", "no permission", "unavailable: ...", "silent", for Settings. */
    private val _micStatus = MutableStateFlow("untested")
    val micStatus: StateFlow<String> = _micStatus.asStateFlow()

    /** Asks the activity to show Android's mic permission dialog. */
    private val _permissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val permissionRequests: SharedFlow<Unit> = _permissionRequests.asSharedFlow()

    /** Fires when the wake word is heard (wakes the screen). */
    private val _wakeHeard = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val wakeHeard: SharedFlow<Unit> = _wakeHeard.asSharedFlow()

    @Volatile private var run: AssistRun? = null
    /** Where an STT-only run's text goes (null text = nothing heard or it failed). */
    @Volatile private var sttTarget: ((String?) -> Unit)? = null
    @Volatile private var handlerId: Int? = null
    @Volatile private var streaming = false
    @Volatile private var stopRequested = false
    @Volatile private var generation = 0
    private var startJob: Job? = null
    private var recordJob: Job? = null
    private var resetJob: Job? = null
    @Volatile private var listenStartedAt = 0L
    @Volatile private var armedSince = 0L
    @Volatile private var endpointing = false
    private var noiseFloor = 0.0
    private var speechSeen = false
    private var lastLoudAt = 0L
    private var cachedPipeline: Pair<String, String>? = null // name -> id
    private var wakeFailures = 0
    @Volatile private var wakeRetryAt = 0L

    override val busy: Boolean get() = _state.value.phase in setOf(VoicePhase.STARTING, VoicePhase.LISTENING, VoicePhase.PROCESSING, VoicePhase.SPEAKING)

    // ---- push-to-talk ----------------------------------------------------------------------

    /**
     * The media browser's voice search (B10): the same mic and pipeline, but `end_stage: stt`, so
     * only the words come back. Nothing is understood as a command, nothing plays or switches.
     * Release (pttStop) ends the audio as for Assist. Returns false if voice can't start.
     */
    fun sttStart(onText: (String?) -> Unit): Boolean {
        if (busy) return false
        sttTarget = onText
        pttStart(sttOnly = true)
        return _state.value.phase == VoicePhase.STARTING
    }

    /** Key held: open the mic and start a run. */
    override fun pttStart() = pttStart(sttOnly = false)

    private fun pttStart(sttOnly: Boolean) {
        if (busy) return
        if (!sttOnly) sttTarget = null
        if (_state.value.armed) disarm()
        if (!mic.hasPermission) {
            _micStatus.value = "no permission"
            _permissionRequests.tryEmit(Unit)
            fail("Mic permission needed (allow it, or adb shell pm grant cloud.baes.ultrabar android.permission.RECORD_AUDIO)")
            return
        }
        if (ha.connection.value != ConnState.CONNECTED && ha.connection.value != ConnState.DEMO) {
            fail("Voice needs Home Assistant")
            return
        }
        stopRequested = false
        endpointing = false
        resetJob?.cancel()
        val gen = ++generation
        _state.value = VoiceState(phase = VoicePhase.STARTING, sttOnly = sttOnly)
        startJob = scope.launch { beginRun(gen, wake = false) }
    }

    /** Key let go: end of speech. HA carries on with the intent and the reply. */
    override fun pttStop() {
        val st = _state.value
        if (st.phase == VoicePhase.STARTING) { stopRequested = true; return }
        if (st.phase == VoicePhase.LISTENING && !st.fromWakeWord) endAudio()
    }

    /** Overlay tapped away, or the bar went to sleep. */
    override fun cancel() {
        sttTarget?.let { t -> sttTarget = null; t(null) }
        generation++
        startJob?.cancel()
        teardown(sendEnd = streaming)
        _state.value = VoiceState()
    }

    // ---- wake word -------------------------------------------------------------------------

    /**
     * Called every second by the app. Arms the wake word run when the flag is on and nothing
     * stands in the way; disarms when it goes off. Failures back off (30 s doubling to 10 min).
     */
    fun maintainWakeWord() {
        val s = settings()
        val want = s.wakeWord && !s.demo && ha.connection.value == ConnState.CONNECTED && mic.hasPermission
        val st = _state.value
        if (!want) { if (st.armed) disarm(); return }
        if (st.armed || st.phase != VoicePhase.IDLE || clock() < wakeRetryAt) return
        val gen = ++generation
        _state.value = VoiceState(armed = true)
        noiseFloor = 0.0
        armedSince = clock()
        startJob = scope.launch { beginRun(gen, wake = true) }
    }

    fun disarm() {
        if (!_state.value.armed) return
        generation++
        teardown(sendEnd = streaming)
        _state.value = VoiceState()
    }

    // ---- the run ---------------------------------------------------------------------------

    private suspend fun beginRun(gen: Int, wake: Boolean) {
        val pipeline = resolvePipeline()
        if (gen != generation) return
        if (pipeline == null) {
            fail("Assist pipeline \"${settings().assistPipeline}\" not found in HA")
            return
        }
        val req = buildJsonObject {
            put("type", "assist_pipeline/run")
            put("start_stage", if (wake) "wake_word" else "stt")
            put("end_stage", if (_state.value.sttOnly) "stt" else "tts")
            put("pipeline", pipeline)
            if (wake) put("timeout", WAKE_TIMEOUT_S + 120)
            put("input", buildJsonObject {
                put("sample_rate", SAMPLE_RATE)
                put("no_vad", true)
                if (wake) put("timeout", WAKE_TIMEOUT_S)
            })
        }
        if (!wake) listenStartedAt = clock()
        val r = ha.startAssist(req) { ev -> onEvent(gen, ev) }
        if (gen != generation) { r?.close(); return }
        if (r == null) { fail("Not connected to Home Assistant"); return }
        run = r
    }

    /** The configured pipeline's id: by name or id from HA's list; known id if HA won't list. */
    internal suspend fun resolvePipeline(): String? {
        val want = settings().assistPipeline.trim().ifEmpty { Settings.DEFAULT_PIPELINE }
        cachedPipeline?.let { (n, id) -> if (n == want) return id }
        val list = ha.listPipelines()
        val id = if (list == null) {
            if (want.equals(Settings.DEFAULT_PIPELINE, ignoreCase = true)) Settings.PIKS_LOCAL_ID.ifEmpty { null } else null
        } else {
            list.firstOrNull { it.name.equals(want, ignoreCase = true) }?.id ?: list.firstOrNull { it.id == want }?.id
        }
        if (id != null && list != null) cachedPipeline = want to id
        return id
    }

    private fun onEvent(gen: Int, ev: JsonObject) {
        if (gen != generation) return
        val data = ev["data"] as? JsonObject
        when ((ev["type"] as? JsonPrimitive)?.contentOrNull) {
            "run-start" -> {
                val hid = ((data?.get("runner_data") as? JsonObject)?.get("stt_binary_handler_id") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                if (hid == null) { fail("HA gave no audio handler"); return }
                handlerId = hid
                if (!_state.value.armed) {
                    if (stopRequested) { fail("Hold the small top key while you talk"); return }
                    _state.value = _state.value.copy(phase = VoicePhase.LISTENING)
                }
                startRecording(gen, hid)
            }
            "wake_word-end" -> {
                val heard = data?.get("wake_word_output") as? JsonObject
                if (_state.value.armed && !heard.isNullOrEmpty()) {
                    listenStartedAt = clock()
                    speechSeen = false
                    lastLoudAt = listenStartedAt
                    endpointing = true
                    wakeFailures = 0
                    _state.value = VoiceState(phase = VoicePhase.LISTENING, fromWakeWord = true)
                    _wakeHeard.tryEmit(Unit)
                }
            }
            "stt-end" -> {
                val text = (((data?.get("stt_output") as? JsonObject)?.get("text")) as? JsonPrimitive)?.contentOrNull.orEmpty()
                streaming = false
                _state.value = _state.value.copy(phase = VoicePhase.PROCESSING, transcript = text, level = 0f)
                if (_state.value.sttOnly) {
                    val t = sttTarget; sttTarget = null
                    finish()
                    t?.invoke(text.trim().trimEnd('.', '?', '!').ifBlank { null })
                }
            }
            "intent-end" -> {
                val speech = ((((((data?.get("intent_output") as? JsonObject)?.get("response") as? JsonObject)
                    ?.get("speech") as? JsonObject)?.get("plain") as? JsonObject)?.get("speech")) as? JsonPrimitive)?.contentOrNull.orEmpty()
                _state.value = _state.value.copy(reply = speech)
            }
            "tts-end" -> {
                val url = ((data?.get("tts_output") as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull
                val p = player
                if (url != null && p != null && settings().voiceReplyOnBar) {
                    _state.value = _state.value.copy(phase = VoicePhase.SPEAKING)
                    scope.launch {
                        val bytes = withContext(io) { ha.fetchBytes(url) }
                        if (gen != generation) return@launch
                        if (bytes == null) finish() else runCatching { p.play(bytes) { scope.launch { if (gen == generation) finish() } } }.onFailure { finish() }
                    }
                }
            }
            "run-end" -> {
                if (_state.value.armed) { teardown(sendEnd = false); _state.value = VoiceState(); return }
                if (_state.value.phase != VoicePhase.SPEAKING) finish()
                run?.close(); run = null
            }
            "error" -> {
                val code = (data?.get("code") as? JsonPrimitive)?.contentOrNull
                val msg = (data?.get("message") as? JsonPrimitive)?.contentOrNull ?: "Assist error"
                if (_state.value.armed) {
                    val expected = code == "wake-word-timeout" || code == "timeout"
                    teardown(sendEnd = false)
                    if (!expected) backOffWake("wake word run ended: $code")
                    _state.value = VoiceState()
                    return
                }
                fail(if (code == "stt-no-text-recognized") "Didn't catch that" else msg)
            }
        }
    }

    private fun startRecording(gen: Int, hid: Int) {
        val stream = mic.open(SAMPLE_RATE)
        if (stream == null) {
            val why = mic.lastError ?: "microphone unavailable"
            _micStatus.value = "unavailable: $why"
            if (_state.value.armed) { teardown(sendEnd = false); backOffWake(why); _state.value = VoiceState() }
            else fail("No microphone on the bar ($why)")
            return
        }
        streaming = true
        recordJob = scope.launch(io) {
            val frame = ByteArray(1 + CHUNK_SAMPLES * 2)
            frame[0] = hid.toByte()
            val openedAt = clock()
            var anySound = false
            try {
                while (isActive && streaming && gen == generation) {
                    val read = stream.read(frame, 1, frame.size - 1)
                    if (read <= 0) { if (read < 0) { failFromIo(gen, "Recording failed ($read)"); break }; continue }
                    if (!streaming || gen != generation) break
                    val r = run
                    if (r == null) { delay(10); continue }
                    if (!r.sendFrame(frame, 1 + read)) { failFromIo(gen, "Lost HA while streaming"); break }
                    val rms = rms(frame, 1, read)
                    if (rms > 0.0) anySound = true
                    if (!anySound && clock() - openedAt > SILENT_MIC_MS) {
                        _micStatus.value = "silent (mic gives only zeros)"
                        failFromIo(gen, "The bar's mic gives silence")
                        break
                    }
                    if (anySound && _micStatus.value != "ok") _micStatus.value = "ok"
                    if (_state.value.armed) {
                        noiseFloor = if (noiseFloor == 0.0) rms else noiseFloor * 0.95 + rms * 0.05
                        if (armedSince > 0 && clock() - armedSince > (WAKE_TIMEOUT_S - ROLLOVER_EARLY_S) * 1000L) {
                            endAudio(); scope.launch { if (gen == generation) { teardown(false); _state.value = VoiceState() } }
                            break
                        }
                        continue
                    }
                    _state.value = _state.value.copy(level = (rms * 4.0).coerceIn(0.0, 1.0).toFloat())
                    if (endpointing && speechEnded(rms)) { endAudio(); break }
                    if (clock() - listenStartedAt > MAX_LISTEN_MS) { endAudio(); break }
                }
            } catch (e: Exception) {
                if (streaming) failFromIo(gen, "Recording failed: ${e.javaClass.simpleName}")
            } finally {
                stream.close()
            }
        }
    }

    private fun failFromIo(gen: Int, msg: String) { scope.launch { if (gen == generation) fail(msg) } }

    private fun endAudio() {
        if (!streaming) return
        streaming = false
        handlerId?.let { hid -> run?.sendFrame(byteArrayOf(hid.toByte()), 1) }
        if (_state.value.phase == VoicePhase.LISTENING) _state.value = _state.value.copy(phase = VoicePhase.PROCESSING, level = 0f)
    }

    private fun speechEnded(rms: Double): Boolean {
        val now = clock()
        if (now - listenStartedAt < WAKE_SETTLE_MS) return false
        if (rms > maxOf(noiseFloor * SPEECH_FACTOR, MIN_SPEECH_RMS)) { speechSeen = true; lastLoudAt = now }
        val quiet = now - lastLoudAt
        return if (speechSeen) quiet > END_SILENCE_MS else quiet > NO_SPEECH_MS
    }

    private fun rms(buf: ByteArray, off: Int, len: Int): Double {
        var sum = 0.0
        var n = 0
        var i = off
        while (i + 1 < off + len) {
            val s = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort().toInt()
            sum += (s * s).toDouble(); n++; i += 2
        }
        return if (n == 0) 0.0 else sqrt(sum / n) / 32768.0
    }

    private fun teardown(sendEnd: Boolean) {
        if (sendEnd) handlerId?.let { hid -> run?.sendFrame(byteArrayOf(hid.toByte()), 1) }
        streaming = false
        endpointing = false
        armedSince = 0L
        recordJob?.cancel(); recordJob = null
        run?.close(); run = null
        handlerId = null
    }

    private fun backOffWake(why: String) {
        wakeFailures++
        val wait = (WAKE_BACKOFF_MIN_MS shl (wakeFailures - 1).coerceAtMost(5)).coerceAtMost(WAKE_BACKOFF_MAX_MS)
        wakeRetryAt = clock() + wait
        Log.w(TAG, "wake word off for ${wait / 1000}s: $why")
    }

    private fun finish() {
        teardown(sendEnd = false)
        _state.value = _state.value.copy(phase = VoicePhase.DONE, level = 0f)
        resetJob?.cancel()
        resetJob = scope.launch { delay(4_000); if (_state.value.phase == VoicePhase.DONE) _state.value = VoiceState() }
    }

    private fun fail(msg: String) {
        Log.w(TAG, "voice: $msg")
        sttTarget?.let { t -> sttTarget = null; t(null) }
        teardown(sendEnd = streaming)
        _state.value = _state.value.copy(phase = VoicePhase.ERROR, error = msg, level = 0f, armed = false)
        resetJob?.cancel()
        resetJob = scope.launch { delay(4_000); if (_state.value.phase == VoicePhase.ERROR) _state.value = VoiceState() }
    }
}
