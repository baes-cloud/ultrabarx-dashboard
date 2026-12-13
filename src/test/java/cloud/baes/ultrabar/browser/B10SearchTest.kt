package cloud.baes.ultrabar.browser

import cloud.baes.ultrabar.core.Settings
import cloud.baes.ultrabar.voice.Mic
import cloud.baes.ultrabar.voice.MicStream
import cloud.baes.ultrabar.voice.VoicePhase
import cloud.baes.ultrabar.voice.VoiceSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B10 step 5: voice search = speech to text only, then Bæo Sets + MA library at once. */
class B10SearchTest {
    private object HumMic : Mic {
        override val hasPermission = true
        override var lastError: String? = null
        override fun open(sampleRate: Int): MicStream = object : MicStream {
            override suspend fun read(buf: ByteArray, off: Int, len: Int): Int {
                kotlinx.coroutines.delay(80)
                for (i in off until off + len step 2) { buf[i] = 40; buf[i + 1] = 0 }
                return len
            }
            override fun close() {}
        }
    }

    private class Rig(t: TestScope, heard: String? = "Purple Disco") {
        val ha = FixtureHa().also { it.demoTranscript = heard }
        val voice = VoiceSession(t.backgroundScope, ha, HumMic, { Settings(demo = true) }, null, StandardTestDispatcher(t.testScheduler), clock = { t.testScheduler.currentTime })
        val toasts = ArrayList<String>()
        val b = MediaBrowser(t.backgroundScope, ha, FakeSets()).also {
            it.updateRooms(ha.entities.value)
            it.voiceSearch = { onText -> voice.sttStart(onText) }
            it.voiceStop = { voice.pttStop() }
            it.toast = { m -> toasts += m }
        }
        val s get() = b.state.value
    }

    @Test fun sttOnlyRunEndsAtSttAndRunsNoIntent() = runTest {
        val r = Rig(this)
        r.b.open(Level.Sets()); runCurrent()
        r.b.startVoiceSearch(); runCurrent()
        val req = r.ha.assistRequests.single()
        assertEquals("stt", (req["start_stage"] as JsonPrimitive).content)
        assertEquals("stt", (req["end_stage"] as JsonPrimitive).content)
        assertTrue(r.voice.state.value.sttOnly) // the Assist overlay stays away
        assertEquals(Level.Listening, r.s.level)
        assertTrue(r.s.listening)
        advanceTimeBy(400); runCurrent()
        r.b.voiceStop(); runCurrent()
        assertEquals(VoicePhase.DONE, r.voice.state.value.phase)
        assertEquals(Level.Search("Purple Disco"), r.s.level)
        assertEquals(listOf("Library", "Sets", "“Purple Disco”"), r.s.stack.map { it.crumb })
        assertFalse(r.s.listening)
        // Nothing played, nothing switched.
        assertTrue(r.ha.calls.isEmpty())
    }

    @Test fun nothingHeardGoesBack() = runTest {
        val r = Rig(this, heard = null)
        r.b.open(Level.Sets()); runCurrent()
        r.b.startVoiceSearch(); runCurrent()
        advanceTimeBy(400); runCurrent()
        r.b.voiceStop(); runCurrent()
        assertTrue(r.s.level is Level.Sets)
        assertEquals("Didn't catch that", r.toasts.last())
    }

    @Test fun resultsGroupWithHeadsAndChips() = runTest {
        val r = Rig(this)
        r.b.open(); runCurrent()
        r.b.heard("Purple Disco"); runCurrent()
        val row = Rows.row(r.s)
        assertEquals(TileKind.HEAD, row.first().kind)
        assertEquals("Sets", row.first().title)
        val chips = Rows.chips(r.s).associate { it.label to it.count }
        val pdm = Fixtures.library.sets.count { "purple disco" in it.rawTitle.lowercase() || "purple disco" in it.djRaw.lowercase() }
        assertEquals(pdm.toString(), chips["Sets"])
        // Every set hit is the same DJ: the event is the title.
        val setTiles = row.filter { it.kind == TileKind.ITEM }.take(pdm)
        assertTrue(setTiles.none { it.title == "Purple Disco Machine" })
        r.b.searchChip(SearchChip.Sets)
        assertTrue(Rows.row(r.s).none { it.kind == TileKind.HEAD })
        r.b.searchChip(SearchChip.Sets) // again = back to All
        assertEquals(SearchChip.All, (r.s.level as Level.Search).chip)
    }

    @Test fun maLibraryHitsShowAndStreamingWaitsForItsChip() = runTest {
        val r = Rig(this)
        r.b.open(); runCurrent()
        r.b.heard("Idith Piaf"); runCurrent()
        val q = r.s.search["Idith Piaf"]!!
        assertTrue(q.done)
        val all = Rows.row(r.s)
        assertTrue(all.any { it.title == "Idith Piaf" && it.kind == TileKind.ITEM })
        val streamingTitles = q.streaming.orEmpty().map { it.title }.toSet()
        assertTrue(all.none { it.title in streamingTitles && it.title !in q.ma.orEmpty().map { m -> m.title } })
        r.b.searchChip(SearchChip.Streaming)
        assertEquals(q.streaming.orEmpty().size, Rows.row(r.s).size)
    }

    @Test fun noVoiceNoMic() = runTest {
        val ha = FixtureHa()
        val toasts = ArrayList<String>()
        val b = MediaBrowser(backgroundScope, ha, FakeSets()).also { it.toast = { m -> toasts += m } }
        b.open(); runCurrent()
        b.startVoiceSearch()
        assertEquals(Level.Root, b.state.value.level)
        assertNull(b.voiceSearch)
        assertEquals("Voice isn't available", toasts.single())
    }
}
