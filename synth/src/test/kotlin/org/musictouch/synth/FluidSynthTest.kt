package org.musictouch.synth

import org.musictouch.core.*
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Without a sound card: the sound is rendered to memory. Skipped without the library or the bank. */
class FluidSynthTest {
    private val bank = File(System.getProperty("sounds"), "GeneralUser-GS.sf2")
    private val calls = LinkedBlockingQueue<Runnable>()

    private fun withSynth(test: (FluidSynth) -> Unit) {
        org.junit.jupiter.api.Assumptions.assumeTrue(FluidLib.instance != null && bank.canRead())
        FluidSynth(bank, emptyList()) { calls += it }.use(test)
    }

    /** Runs the callbacks that arrive within a short while. */
    private fun runCallbacks() { while (true) (calls.poll(100, TimeUnit.MILLISECONDS) ?: return).run() }

    /** Loudness of each tenth of a second of the next [tenths]. */
    private fun FluidSynth.loudness(tenths: Int): List<Double> = List(tenths) {
        val s = render(FluidSynth.SAMPLE_RATE / 10)
        sqrt(s.sumOf { (it * it).toDouble() } / s.size)
    }

    private fun flute(at: Double, ms: Double, key: Int = 72, velocity: Int = 100) = Sound(at, ms, key, velocity, 0, 73)

    @Test fun notesSoundAtTheirTime() = withSynth { s ->
        s.play(listOf(flute(500.0, 400.0)))
        val l = s.loudness(20)
        assertTrue(l.take(5).all { it < 1e-4 }, "silence first: $l")
        assertTrue(l[7] > 0.005, "then the note: $l")
        assertTrue(l.last() < l[7] / 10, "then it ends: $l")
    }

    @Test fun marksAndTheEndFollowTheSound() = withSynth { s ->
        val marks = ArrayList<Int>()
        var done = false
        s.play(listOf(flute(0.0, 900.0)), marksMs = listOf(0.0, 300.0, 600.0), onMark = { marks += it }, onDone = { done = true })
        s.loudness(5)
        runCallbacks()
        assertEquals(listOf(0, 1), marks)
        assertTrue(abs(s.positionMs()!! - 490) < 30, "position ${s.positionMs()}")
        s.loudness(6)
        runCallbacks()
        assertEquals(listOf(0, 1, 2), marks)
        assertTrue(done)
        assertEquals(null, s.positionMs())
    }

    @Test fun stopSilencesAndDropsTheMarks() = withSynth { s ->
        var marks = 0
        s.play(listOf(flute(0.0, 5000.0), flute(1000.0, 4000.0, key = 76)), marksMs = listOf(100.0, 800.0), onMark = { marks++ })
        val playing = s.loudness(5).last()
        Thread.sleep(50) // the first mark is now waiting for its thread
        s.stop()
        runCallbacks()
        val after = s.loudness(30)
        runCallbacks()
        assertTrue(after.last() < playing / 100, "$playing then $after")
        assertEquals(0, marks, "even a mark already on its way")
    }

    @Test fun aSwellIsHeardWithinANote() = withSynth { s ->
        s.play(listOf(flute(0.0, 3000.0)), (0..20).map { Swell(it * 100.0, 0, 50 + it * 77 / 20) })
        val l = s.loudness(30)
        assertTrue(l[25] > 2 * l[4], "$l")
    }

    @Test fun theSameKeyTwice() {
        val long = flute(0.0, 1000.0)
        assertEquals(listOf(long.copy(durationMs = 500.0), flute(500.0, 1000.0)), FluidSynth.separate(listOf(long, flute(500.0, 1000.0))))
        assertEquals(listOf(long), FluidSynth.separate(listOf(flute(0.0, 300.0), long.copy(velocity = 60))))
        assertEquals(2, FluidSynth.separate(listOf(long, flute(0.0, 300.0, key = 60))).size)
    }

    @Test fun fullScoresDoNotSaturate() = withSynth { s ->
        for (name in listOf("berceaux.mxl", "Victoria.mxl")) {
            val score = MusicXmlReader.read(File(System.getProperty("samples"), name).readBytes())
            val p = Playback(score).perform(score.notes, Frac.ZERO, 1.0)
            s.play(p.sounds, p.swells)
            var peak = 0f
            repeat(((p.sounds.maxOf { it.atMs + it.durationMs }) / 1000).toInt()) { s.render(FluidSynth.SAMPLE_RATE).forEach { peak = maxOf(peak, abs(it)) } }
            println("$name: peak $peak, ${p.sounds.size} notes, ${p.swells.size} swells")
            assertTrue(peak in 0.1f..1.0f, "$name: peak $peak")
        }
    }
}
