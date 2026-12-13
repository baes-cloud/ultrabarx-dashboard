package cloud.baes.ultrabar.voice

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.util.Log
import cloud.baes.ultrabar.core.AlertSound
import cloud.baes.ultrabar.core.AlertSounds
import java.io.File

/** Plays Assist's reply from a private temp file (the bytes came from HA with the token). */
class AndroidReplyPlayer(private val context: Context) : ReplyPlayer {
    private var mp: MediaPlayer? = null

    override fun play(audio: ByteArray, onDone: () -> Unit) {
        runCatching { mp?.release() }
        val f = File(context.cacheDir, "assist-reply")
        f.writeBytes(audio)
        val p = MediaPlayer()
        mp = p
        try {
            @Suppress("DEPRECATION") p.setAudioStreamType(AudioManager.STREAM_MUSIC)
            p.setDataSource(f.absolutePath)
            p.setOnCompletionListener { onDone(); runCatching { it.release() }; f.delete() }
            p.setOnErrorListener { _, what, extra -> Log.w("UltraBarVoice", "reply playback $what/$extra"); onDone(); true }
            p.setOnPreparedListener { it.start() }
            p.prepareAsync()
        } catch (e: Exception) {
            Log.w("UltraBarVoice", "no speaker? ${e.javaClass.simpleName}")
            onDone()
        }
    }
}

/** Alert sounds from the system tone generator: no sound files, works on any speaker. */
class ToneAlertSounds : AlertSounds {
    override fun play(sound: AlertSound) {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
            when (sound) {
                AlertSound.CHIME -> tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
                AlertSound.ALARM -> tg.startTone(ToneGenerator.TONE_CDMA_HIGH_L, 1_500)
                AlertSound.NONE -> {}
            }
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { tg.release() } }, 2_000)
        }.onFailure { Log.w("UltraBar", "alert sound failed: ${it.javaClass.simpleName}") }
    }
}
