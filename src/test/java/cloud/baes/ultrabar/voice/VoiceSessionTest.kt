package cloud.baes.ultrabar.voice

import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.ha.DemoHa
import cloud.baes.ultrabar.ha.PipelineInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionTest {
    /** A mic that hands out a quiet hum (or pure zeros, or nothing at all). */
    private class FakeMic(var permission: Boolean = true, var present: Boolean = true, val zeros: Boolean = false) : Mic {
        override val hasPermission get() = permission
        override var lastError: String? = null
        var opened = 0
        override fun open(sampleRate: Int): MicStream? {
            if (!present) { lastError = "no microphone (test)"; return null }
            opened++
            return object : MicStream {
                override suspend fun read(buf: ByteArray, off: Int, len: Int): Int {
                    kotlinx.coroutines.delay(80) // like AudioRecord's 80 ms block
                    for (i in off until off + len step 2) { buf[i] = if (zeros) 0 else 40; buf[i + 1] = 0 }
                    return len
                }
                override fun close() {}
            }
        }
    }

    private fun TestScope.session(ha: DemoHa = DemoHa(), mic: Mic = FakeMic(), s: Settings = Settings(demo = true)) =
        VoiceSession(backgroundScope, ha, mic, { s }, null, StandardTestDispatcher(testScheduler), clock = { testScheduler.currentTime })

    @Test fun pushToTalkStreamsToPiksLocalAndShowsTheReply() = runTest {
        val ha = DemoHa()
        val v = session(ha)
        v.pttStart(); runCurrent()
        assertEquals(VoicePhase.LISTENING, v.state.value.phase)
        val req = ha.assistRequests.single()
        assertEquals("demo-piks-local", (req["pipeline"] as JsonPrimitive).content) // by name, never the cloud "Piks"
        assertEquals("stt", (req["start_stage"] as JsonPrimitive).content)
        assertEquals("true", ((req["input"] as JsonObject)["no_vad"] as JsonPrimitive).content)
        advanceTimeBy(300); runCurrent()
        v.pttStop(); runCurrent()
        assertEquals(VoicePhase.DONE, v.state.value.phase)
        assertEquals("Turn on the neon", v.state.value.transcript)
        assertTrue(v.state.value.reply.contains("nothing real moved"))
        assertEquals("ok", v.micStatus.value)
    }

    @Test fun noPermissionAsksAndExplains() = runTest {
        val ha = DemoHa()
        val v = session(ha, FakeMic(permission = false))
        var asked = 0
        backgroundScope.launchCollect(v) { asked++ }
        runCurrent()
        v.pttStart(); runCurrent()
        assertEquals(VoicePhase.ERROR, v.state.value.phase)
        assertTrue(v.state.value.error!!.contains("permission"))
        assertEquals(1, asked)
        assertTrue(ha.assistRequests.isEmpty())
    }

    @Test fun noMicrophoneDegradesGracefully() = runTest {
        val v = session(mic = FakeMic(present = false))
        v.pttStart(); runCurrent()
        assertEquals(VoicePhase.ERROR, v.state.value.phase)
        assertTrue(v.state.value.error!!.startsWith("No microphone"))
        assertTrue(v.micStatus.value.startsWith("unavailable"))
        advanceTimeBy(5_000); runCurrent()
        assertEquals(VoicePhase.IDLE, v.state.value.phase) // clears itself
    }

    @Test fun aMicThatOnlyGivesZerosIsCalledOut() = runTest {
        val v = session(mic = FakeMic(zeros = true))
        v.pttStart(); runCurrent()
        advanceTimeBy(VoiceSession.SILENT_MIC_MS + 500); runCurrent()
        assertEquals(VoicePhase.ERROR, v.state.value.phase)
        assertTrue(v.micStatus.value.startsWith("silent"))
    }

    @Test fun unknownPipelineFailsInsteadOfUsingTheCloudOne() = runTest {
        val ha = DemoHa()
        val v = session(ha, s = Settings(demo = true, assistPipeline = "Piks (offline)"))
        v.pttStart(); runCurrent()
        assertEquals(VoicePhase.ERROR, v.state.value.phase)
        assertTrue(ha.assistRequests.isEmpty())
    }

    @Test fun knownIdIsUsedOnlyWhenHaCannotList() = runTest {
        val noList = object : DemoHaNoList() {}
        assertEquals(Settings.PIKS_LOCAL_ID.ifEmpty { null }, session(noList).resolvePipeline())
        val other = session(noList, s = Settings(demo = true, assistPipeline = "Something else"))
        assertEquals(null, other.resolvePipeline())
    }

    @Test fun wakeWordStaysOffByDefaultAndInDemo() = runTest {
        val ha = DemoHa()
        val v = session(ha)
        v.maintainWakeWord(); runCurrent()
        assertTrue(ha.assistRequests.isEmpty())
        val v2 = session(ha, s = Settings(demo = true, wakeWord = true))
        v2.maintainWakeWord(); runCurrent()
        assertTrue(ha.assistRequests.isEmpty()) // demo never opens the mic on its own
    }

    open class DemoHaNoList : DemoHa() {
        override suspend fun listPipelines(): List<PipelineInfo>? = null
    }

    private fun kotlinx.coroutines.CoroutineScope.launchCollect(v: VoiceSession, onAsk: () -> Unit) =
        launch { v.permissionRequests.collect { onAsk() } }
}
