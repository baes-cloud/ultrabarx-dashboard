package cloud.baes.ultrabar.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log

/**
 * The bar's microphone, behind an interface so the voice logic runs in JVM tests.
 * Whether the CoreBar even has a usable mic is unproven (Friday test), so every step can say no.
 */
interface Mic {
    val hasPermission: Boolean
    /** 16-bit mono PCM at [sampleRate], or null with [lastError] set. */
    fun open(sampleRate: Int): MicStream?
    val lastError: String?
}

interface MicStream {
    /** Waits until [len] bytes (or fewer) are read; < 0 on error. AudioRecord blocks ~80 ms. */
    suspend fun read(buf: ByteArray, off: Int, len: Int): Int
    fun close()
}

/** AudioRecord, trying VOICE_RECOGNITION first (no AGC games) and then plain MIC. */
class AndroidMic(private val context: Context) : Mic {
    override val hasPermission: Boolean
        get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @Volatile override var lastError: String? = null
        private set

    override fun open(sampleRate: Int): MicStream? {
        if (!hasPermission) { lastError = "no microphone permission"; return null }
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) { lastError = "no microphone (AudioRecord buffer $minBuf)"; return null }
        val size = maxOf(minBuf * 4, 1280 * 2 * 8)
        for (src in listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val rec = try {
                @Suppress("MissingPermission")
                AudioRecord(src, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            } catch (e: Exception) {
                lastError = "microphone refused: ${e.javaClass.simpleName}"; null
            } ?: continue
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); lastError = "microphone failed to start"; continue }
            try {
                rec.startRecording()
            } catch (e: Exception) {
                rec.release(); lastError = "microphone busy: ${e.javaClass.simpleName}"; continue
            }
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { rec.release(); lastError = "microphone busy"; continue }
            lastError = null
            Log.i("UltraBarVoice", "mic open, source $src")
            return object : MicStream {
                override suspend fun read(buf: ByteArray, off: Int, len: Int): Int = rec.read(buf, off, len)
                override fun close() {
                    runCatching { rec.stop() }
                    runCatching { rec.release() }
                }
            }
        }
        return null
    }
}
