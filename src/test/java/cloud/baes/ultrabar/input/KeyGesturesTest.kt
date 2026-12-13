package cloud.baes.ultrabar.input

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeyGesturesTest {
    private val knob = KeyId(Module.KNOB_KEY, 0)
    private val dot0 = KeyId(Module.DOT_KEY, 0)

    private fun down(id: KeyId) = ModuleEvent.Key(id.module, id.key, true)
    private fun up(id: KeyId) = ModuleEvent.Key(id.module, id.key, false)

    @Test fun singleTapKeyFiresOnReleaseWithoutWaiting() = runTest {
        val got = mutableListOf<Pair<KeyId, Gesture>>()
        val g = KeyGestures(backgroundScope, { if (it.module == Module.KNOB_KEY) 3 else 1 }, { id, ge, _ -> got += id to ge })
        g.onKey(down(dot0)); advanceTimeBy(100); g.onKey(up(dot0))
        assertEquals(listOf(dot0 to Gesture.Tap(1)), got)
    }

    @Test fun knobCountsDoubleAndTriple() = runTest {
        val got = mutableListOf<Gesture>()
        val g = KeyGestures(backgroundScope, { 3 }, { _, ge, _ -> got += ge })
        g.onKey(down(knob)); advanceTimeBy(80); g.onKey(up(knob))
        advanceTimeBy(150)
        g.onKey(down(knob)); advanceTimeBy(80); g.onKey(up(knob))
        advanceTimeBy(400); runCurrent()
        assertEquals(listOf<Gesture>(Gesture.Tap(2)), got)
        got.clear()
        repeat(3) { g.onKey(down(knob)); advanceTimeBy(60); g.onKey(up(knob)); advanceTimeBy(100) }
        runCurrent()
        assertEquals(listOf<Gesture>(Gesture.Tap(3)), got) // 3 = max: fires at once
    }

    @Test fun holdFiresOnceWhileHeldAndReleaseEndsIt() = runTest {
        val got = mutableListOf<Gesture>()
        val g = KeyGestures(backgroundScope, { 3 }, { _, ge, _ -> got += ge })
        g.onKey(down(knob))
        // The bar sends repeats while held; they must not restart anything.
        repeat(10) { advanceTimeBy(100); g.onKey(ModuleEvent.Key(Module.KNOB_KEY, 0, true, repeat = it + 1)) }
        g.onKey(up(knob))
        advanceTimeBy(1000); runCurrent()
        // One Hold while held, then one HoldEnd on release (push-to-talk stops on it), no tap.
        assertEquals(listOf(Gesture.Hold, Gesture.HoldEnd), got)
    }

    @Test fun aDownLongAfterALostUpIsAFreshPress() = runTest {
        val got = mutableListOf<Gesture>()
        val g = KeyGestures(backgroundScope, { 1 }, { _, ge, _ -> got += ge }, clock = { testScheduler.currentTime })
        g.onKey(down(dot0)) // its up never arrives
        advanceTimeBy(4_000); runCurrent()
        got.clear()
        g.onKey(down(dot0)); advanceTimeBy(100); g.onKey(up(dot0))
        assertEquals(listOf(Gesture.HoldEnd, Gesture.Tap(1)), got)
    }

    @Test fun resetForgetsAStuckKey() = runTest {
        val got = mutableListOf<Gesture>()
        val g = KeyGestures(backgroundScope, { 1 }, { _, ge, _ -> got += ge }, clock = { testScheduler.currentTime })
        g.onKey(down(dot0)); advanceTimeBy(100)
        g.reset()
        g.onKey(down(dot0)); advanceTimeBy(100); g.onKey(up(dot0))
        assertEquals(listOf<Gesture>(Gesture.Tap(1)), got)
    }
}
