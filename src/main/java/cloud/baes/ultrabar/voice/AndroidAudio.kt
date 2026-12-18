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

/**
 * Alert sounds on the bar's own speaker. DOORBELL plays res/raw/doorbell if you add one, else the chime. CHIME is a two-note "ding dong"
 * (E5 then C5, soft attack, bell-like decay) synthesised into an AudioTrack; CHIME_SOFT is the
 * same at a third of the level (quiet hours); ALARM stays the system's long high tone.
 */
class ToneAlertSounds(private val context: Context) : AlertSounds {
    private var doorbell: MediaPlayer? = null

    override fun play(sound: AlertSound) {
        when (sound) {
            AlertSound.DOORBELL -> playDoorbell(0.9f)
            AlertSound.DOORBELL_SOFT -> playDoorbell(0.3f)
            AlertSound.CHIME -> playChime(0.55f)
            AlertSound.CHIME_SOFT -> playChime(0.18f)
            AlertSound.ALARM -> runCatching {
                val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
                tg.startTone(ToneGenerator.TONE_CDMA_HIGH_L, 1_500)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { tg.release() } }, 2_000)
            }.onFailure { Log.w("UltraBar", "alarm tone failed: ${it.javaClass.simpleName}") }
            AlertSound.NONE -> {}
        }
    }

    /**
     * The doorbell: your own clip if you add one as `src/main/res/raw/doorbell.ogg` (or .mp3, .wav),
     * otherwise the built-in chime. No clip ships with the repo.
     */
    private fun playDoorbell(gain: Float) {
        // Looked up by name so the build works with or without the clip.
        @Suppress("DiscouragedApi")
        val clip = context.resources.getIdentifier("doorbell", "raw", context.packageName)
        if (clip == 0) { playChime(gain * 0.6f); return }
        runCatching {
            doorbell?.let { if (it.isPlaying) return }
            runCatching { doorbell?.release() }
            val p = MediaPlayer()
            doorbell = p
            p.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            context.resources.openRawResourceFd(clip).use { fd ->
                p.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            p.setVolume(gain, gain)
            p.setOnCompletionListener { runCatching { it.release() }; if (doorbell === it) doorbell = null }
            p.setOnErrorListener { mp, what, extra -> Log.w("UltraBar", "doorbell $what/$extra"); runCatching { mp.release() }; if (doorbell === mp) doorbell = null; true }
            p.setOnPreparedListener { it.start() }
            p.prepareAsync()
        }.onFailure { Log.w("UltraBar", "doorbell failed: ${it.javaClass.simpleName}"); playChime(gain * 0.6f) }
    }

    private fun playChime(gain: Float) {
        Thread {
            runCatching {
                val pcm = Chime.pcm(gain)
                val track = android.media.AudioTrack.Builder()
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        android.media.AudioFormat.Builder()
                            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(Chime.RATE)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(Chime.DURATION_MS + 200L)
                track.release()
            }.onFailure { Log.w("UltraBar", "chime failed: ${it.javaClass.simpleName}") }
        }.start()
    }
}

/** The doorbell chime as 16-bit mono PCM: pure maths, so it is unit tested. */
object Chime {
    const val RATE = 22_050
    const val DURATION_MS = 1_500
    private const val E5 = 659.25
    private const val C5 = 523.25

    fun pcm(gain: Float): ShortArray {
        val n = RATE * DURATION_MS / 1000
        val second = (RATE * 0.42).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            var v = note(i, E5)
            if (i >= second) v += note(i - second, C5)
            out[i] = (v * 0.5 * gain * Short.MAX_VALUE).coerceIn(-32767.0, 32767.0).toInt().toShort()
        }
        return out
    }

    /** One bell-ish note: fundamental plus a soft octave, 8 ms attack, exponential decay. */
    private fun note(i: Int, f: Double): Double {
        val t = i.toDouble() / RATE
        val env = minOf(1.0, t / 0.008) * kotlin.math.exp(-t * 3.2)
        return env * (kotlin.math.sin(2 * Math.PI * f * t) + 0.25 * kotlin.math.sin(4 * Math.PI * f * t))
    }
}
