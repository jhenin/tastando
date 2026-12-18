package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Getting around a real, long score: Victoria's O magnum mysterium, 74 bars, four voices. */
class LongScoreTest {
    private val score = Fixtures.victoria
    private val line = FakeLine()
    private val synth = FakeSynth()
    private val speech = FakeSpeech()
    private val ex = Explorer(line, synth, speech).also { it.load(score, name = "Victoria") }

    private fun press(k: DeviceKey) = ex.press(k)
    private fun chord(vararg d: Int, space: Boolean = false) = press(DeviceKey.Chord(dots(*d), space))
    private val forward = DeviceKey.Media(MediaButton.FORWARD)
    private val back = DeviceKey.Media(MediaButton.BACK)
    private fun bar(number: Int) = score.measures.first { it.number == number.toString() }.start

    @Test fun readsTheScore() {
        assertNull(score.title, "only an untyped credit, not trusted")
        assertEquals(74, score.measures.size)
        assertEquals(listOf("Soprano", "Alto", "Tenor", "Bajo"), score.staves.map { it.partName })
        assertEquals(listOf(0, 52, 66), score.sectionStarts, "bar 1, the triple-time section at bar 53, the return at bar 67")
        assertEquals("Victoria, 74 bars.", speech.said.last(), "the file's name stands in for the title")
    }

    @Test fun goToBar() {
        chord(1, 2, 4, 5, space = true) // Space+G
        assertEquals("Go to bar: type the number, then Enter.", speech.said.last())
        assertEquals(ex.lineDots.numberSign, line.cells[0].toInt() and 0xFF, "the line shows the number being typed")
        chord(1, 4, 5) // 4
        chord(1)       // 1
        assertEquals("1", speech.said.last(), "each digit is echoed")
        assertEquals(listOf(ex.lineDots.numberSign, dots(1, 4, 5), dots(1)), (0..2).map { line.cells[it].toInt() and 0xFF })
        press(DeviceKey.Enter())
        assertEquals(bar(41), ex.cursor)
        assertNull(ex.numberEntry)
        assertTrue(synth.plays.last().isNotEmpty(), "the bar's first note is heard")
        assertNotEquals(ex.lineDots.numberSign, line.cells[0].toInt() and 0xFF, "the time line is back")

        chord(1, 2, 4, 5, space = true)
        chord(2, 4); chord(2, 4) // 99
        press(DeviceKey.Enter())
        assertEquals("There is no bar 99.", speech.said.last())
        assertEquals(bar(41), ex.cursor)

        // Any other key leaves the entry and acts as usual.
        chord(1, 2, 4, 5, space = true)
        chord(1)
        press(forward)
        assertNull(ex.numberEntry)
        assertTrue(ex.cursor > bar(41))
    }

    @Test fun startAndEnd() {
        press(DeviceKey.Route(5)); press(forward)
        chord(4, 5, 6, space = true)
        val lastNote = Navigation(score).stops(Step.NOTE, Layer.All).last()
        assertEquals(lastNote, ex.cursor)
        assertEquals(ex.currentTimeline!!.pageCount - 1, ex.page)
        assertTrue(Cue.PAGE !in synth.cues, "a jump says nothing; the music heard says where")
        chord(1, 2, 3, space = true)
        assertEquals(Frac.ZERO, ex.cursor)
        chord(1, 2, 3, space = true)
        assertEquals(Cue.EDGE, synth.cues.last(), "already at the start")
    }

    @Test fun stepByBraillePage() {
        press(DeviceKey.Scroll(Side.LEFT, up = true)) // from bar, at startup, to Braille page
        assertEquals(Step.PAGE, ex.step)
        assertEquals("by Braille page", speech.said.last())
        val tl = ex.currentTimeline!!
        for (p in 1 until tl.pageCount) {
            press(forward)
            assertEquals(p, ex.page)
            assertEquals(tl.pageStartTimes[p], ex.cursor)
            assertTrue(score.measures.any { it.start == ex.cursor }, "every page starts on a bar")
        }
        press(forward)
        assertEquals(Cue.EDGE, synth.cues.last())
        press(back)
        assertEquals(tl.pageCount - 2, ex.page)
    }

    @Test fun barPerCellOverview() {
        val tl = Timeline(Navigation(score), 32, Timeline.BAR_SCALE)
        assertEquals(74, tl.cells.count { it is Timeline.Cell.Slot })
        assertTrue(tl.pageCount <= 4, "the whole piece on a few pages, not ${tl.pageCount}")
        // Only the three sections are marked (dots 1-4): every cell starts a bar here.
        val all = (0 until tl.pageCount).flatMap { p -> tl.render(p, Layer.All, Frac.ZERO).take(tl.pageCells(p).size) }
        val marked = all.withIndex().filter { it.index < 74 && it.value.toInt() and 0x09 != 0 }.map { it.index }
        assertEquals(listOf(0, 52, 66), marked)
        assertTrue(all.take(74).all { it.toInt() and 0x09 in listOf(0, tl.dots.section) })
        // The widest setting is reached with Space+2 and spoken as one bar.
        repeat(2) { chord(2, space = true) }
        assertEquals("each cell, one bar", speech.said.last())
        chord(2, space = true)
        assertEquals(Cue.EDGE, synth.cues.last())
    }

    @Test fun voicesAreSpreadAndSung() {
        val pb = Playback(score)
        val sounds = pb.perform(Navigation(score).soundingBetween(Layer.All, bar(11), bar(13)), bar(11), 1.0, to = bar(13)).sounds
        val pans = sounds.groupBy { it.channel }.mapValues { (_, s) -> s.map { it.pan }.distinct().single() }
        assertEquals(4, pans.size)
        assertEquals(pans.values.sorted(), pans.toSortedMap().values.toList(), "soprano on the left, bass on the right")
        // Sung notes are joined: each note lasts until the next one in its voice.
        val soprano = sounds.filter { it.channel == sounds.first().channel }.sortedBy { it.atMs }
        soprano.zipWithNext().forEach { (a, b) -> assertTrue(a.atMs + a.durationMs >= b.atMs - 1, "legato") }
    }
}
