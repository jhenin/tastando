package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExplorerTest {
    private val line = FakeLine()
    private val synth = FakeSynth()
    private val speech = FakeSpeech()
    /** Most tests move note by note, two steps below the one at startup. */
    private val ex = Explorer(line, synth, speech).also {
        it.load(Fixtures.waltz)
        repeat(2) { _ -> it.execute(Command.STEP_SMALLER) }
    }

    private fun press(k: DeviceKey) = ex.press(k)
    private val back = DeviceKey.Media(MediaButton.BACK)
    private val forward = DeviceKey.Media(MediaButton.FORWARD)
    private val play = DeviceKey.Media(MediaButton.PLAY)
    private val stop = DeviceKey.Media(MediaButton.STOP)

    @Test fun startsByBar() {
        val e = Explorer(FakeLine(), FakeSynth(), FakeSpeech()).also { it.load(Fixtures.waltz) }
        assertEquals(Step.BAR, e.step)
        e.press(forward)
        assertEquals(f(1), e.cursor, "the first full bar, after the pickup")
    }

    @Test fun opensAndMoves() {
        assertEquals("Little Waltz, 7 bars.", speech.said.first())
        press(forward)
        assertEquals(f(1), ex.cursor)
        assertEquals(setOf(71, 43), synth.plays.last().map { it.midi }.toSet())
        press(back); press(back)
        assertEquals(f(0), ex.cursor)
        assertEquals(Cue.EDGE, synth.cues.last())
    }

    @Test fun stepAndLayerKeys() {
        press(DeviceKey.Scroll(Side.LEFT, up = true))
        assertEquals(Step.BEAT, ex.step)
        assertEquals("by beat", speech.said.last())
        repeat(4) { press(DeviceKey.Scroll(Side.LEFT, up = true)) } // bar, Braille page, section, then the edge
        assertEquals(Step.SECTION, ex.step)
        assertEquals(Cue.EDGE, synth.cues.last())
        press(forward)
        assertEquals(f(10), ex.cursor)

        press(DeviceKey.Scroll(Side.RIGHT, up = false))
        assertEquals(Layer.OneStaff(0), ex.layer)
        press(DeviceKey.Scroll(Side.RIGHT, up = true))
        assertEquals(Layer.All, ex.layer)
    }

    private val down = DeviceKey.Scroll(Side.RIGHT, up = false)
    private val up = DeviceKey.Scroll(Side.RIGHT, up = true)

    @Test fun oneVerticalAxisDownToSingleNotes() {
        press(DeviceKey.Route(ex.currentTimeline!!.cellIndexOf(f(4))))
        val said = speech.said.size
        val heard = ArrayList<Set<Int>>()
        repeat(9) { press(down); heard += synth.plays.last().map { it.midi }.toSet() }
        assertEquals(said, speech.said.size, "moving along the axis says nothing")
        // Right hand, voice 1, voice 2 (silent here: a rest cue, nothing new played), left hand,
        // then the chord's notes from the top: A5, C4, A3, F sharp 3, D3.
        assertEquals(setOf(81), heard[0])
        assertEquals(Layer.OneStaff(1), ex.layers[4])
        assertEquals(setOf(50, 54, 57, 60), heard[3])
        assertEquals(listOf(81, 60, 57, 54, 50).map { setOf(it) }, heard.subList(4, 9))
        assertTrue(Cue.REST in synth.cues)
        press(down)
        assertEquals(Cue.EDGE, synth.cues.last(), "nothing below the lowest note")

        // On a note, the line shows that note's staff; moving on keeps following it.
        assertEquals(50, ex.focusedNote!!.soundingMidi)
        assertEquals(Layer.OneStaff(1), ex.layer)
        press(forward)
        assertEquals(null, ex.focusedNote)
        assertEquals(Layer.OneStaff(1), ex.layer)
        assertEquals(f(6), ex.cursor, "the left hand's next note")

        // Going up from the first note goes back to the last layer.
        press(DeviceKey.Route(ex.currentTimeline!!.cellIndexOf(f(4))))
        press(down) // still on the left hand: one step down is the top note, A5
        assertEquals(81, ex.focusedNote!!.soundingMidi)
        assertEquals(Layer.OneVoice("0:1", 0, 1), ex.layer, "A5's own voice")
        press(up)
        assertEquals(null, ex.focusedNote)
        assertEquals(Layer.OneStaff(1), ex.layer)
    }

    @Test fun describingNamesTheChoice() {
        press(DeviceKey.Route(ex.currentTimeline!!.cellIndexOf(f(10))))
        repeat(3) { press(down) } // right hand, voice 1, voice 2
        ex.press(DeviceKey.Enter())
        assertEquals("bar 4. right hand, voice 2: C 5, dotted half.", speech.said.last())
        press(down); press(down) // left hand, then the top note E5
        ex.press(DeviceKey.Enter())
        assertEquals("bar 4. right hand: E 5, half.", speech.said.last())
    }

    @Test fun playingMovesTheCursorCellByCell() {
        repeat(2) { press(DeviceKey.Scroll(Side.LEFT, up = true)) } // by bar
        assertEquals(Step.BAR, ex.step)
        press(play)
        val origin = Fixtures.waltz.millisAt(f(0))
        assertEquals(Fixtures.waltz.millisAt(f(1)) - origin, synth.marks[1], "one mark per cell, not per bar")
        synth.onMark(synth.marks.indexOf(Fixtures.waltz.millisAt(f(5)) - origin)) // bar 2, beat 2
        assertEquals(f(5), ex.cursor)
        press(play) // pause
        assertFalse(ex.playing)
        assertEquals(f(5), ex.cursor, "the cursor stays where the music was")
        press(forward)
        assertEquals(f(7), ex.cursor, "moving on by bar starts from there")
    }

    @Test fun changingTheStepKeepsPlaying() {
        press(play)
        val plays = synth.plays.size
        val stops = synth.stops
        press(DeviceKey.Scroll(Side.LEFT, up = true))
        assertEquals(Step.BEAT, ex.step)
        assertTrue(ex.playing)
        assertEquals(plays, synth.plays.size, "the music is not restarted")
        assertEquals(stops, synth.stops, "nor stopped")
        assertEquals("by beat", speech.said.last())
    }

    @Test fun switchingCarriesOnFromWhereTheMusicIs() {
        repeat(4) { press(DeviceKey.Scroll(Side.LEFT, up = true)) } // by section: the cursor stays at the start
        press(play)
        synth.position = Fixtures.waltz.millisAt(f(5)) // the music has reached bar 2, beat 2
        press(down) // right hand only
        val sounds = synth.plays.last()
        assertEquals(f(0), ex.cursor, "the cursor stays where the step put it")
        val first = sounds.minBy { it.atMs }
        assertEquals(0.0, first.atMs)
        assertEquals(78, sounds.filter { it.atMs == 0.0 }.single().midi, "F sharp 5, the note at bar 2 beat 2, not the start again")
        assertTrue(sounds.none { it.midi == 74 && it.atMs == 0.0 })

        // Faster: again from where the music is, at the new speed.
        synth.position = 250.0 // a quarter of a beat later at 120 per minute: bar 2, beat 2 and a half
        press(DeviceKey.Chord(dots(6), space = true))
        assertTrue(ex.playing)
        assertEquals(listOf(78), synth.plays.last().filter { it.atMs == 0.0 }.map { it.midi }, "carries on inside F sharp 5, not from the bar")

        press(stop)
        assertEquals(f(0), ex.cursor, "Stop still returns to where playing began")
    }

    @Test fun switchingWhilePlayingKeepsPlaying() {
        press(forward)
        press(play)
        synth.onMark(2)
        press(down)
        assertTrue(ex.playing, "the music goes on, in the new choice")
        assertTrue(synth.plays.last().all { it.channel == 0 } && synth.plays.last().none { it.midi < 60 }, "right hand only")
        press(stop)
        assertEquals(f(1), ex.cursor, "stop still returns to where playing first started")

        press(play); synth.onMark(1)
        repeat(4) { press(down) } // voice 1, voice 2, left hand, then a single note
        assertFalse(ex.playing, "a single note pauses the music")
        assertEquals(1, synth.plays.last().size)
    }

    @Test fun playPauseStop() {
        press(forward)
        press(play)
        assertTrue(ex.playing)
        synth.onMark(2) // marks start at the cursor: 1, 2, 3...
        assertEquals(f(3), ex.cursor)
        press(play)
        assertFalse(ex.playing)
        assertEquals(f(3), ex.cursor, "pausing keeps the cursor where the music was")

        press(play); synth.onMark(5); press(stop)
        assertFalse(ex.playing)
        assertEquals(f(3), ex.cursor, "stop returns to where playing started")

        press(stop) // idle: arpeggiate, low to high
        val midis = synth.plays.last().sortedBy { it.atMs }.map { it.midi }
        assertEquals(midis.sorted(), midis)
    }

    @Test fun steppingWhilePlayingPlaysOnFromThere() {
        press(forward)
        press(play); synth.onMark(3)
        assertEquals(f(4), ex.cursor)
        press(forward)
        assertTrue(ex.playing)
        assertEquals(f(9, 2), ex.cursor)
        assertEquals(0.0, synth.plays.last().minOf { it.atMs }, "the music starts again at the new place")
        assertTrue(synth.plays.last().maxOf { it.atMs } > 3000.0, "and goes on, not just one step")
        press(back)
        assertTrue(ex.playing)
        assertEquals(f(4), ex.cursor)
        synth.onMark(1)
        assertEquals(f(5), ex.cursor, "the cursor follows the music again")
        press(stop)
        assertEquals(f(1), ex.cursor, "Stop still returns to where playing first started")
    }

    @Test fun steppingForwardWhilePlayingCountsFromTheMusic() {
        press(play); synth.onMark(4)
        synth.position = Fixtures.waltz.millisAt(f(19, 4)) - Fixtures.waltz.millisAt(f(0)) // past the note at 4 and a half
        press(forward)
        assertEquals(f(5), ex.cursor, "not back to the note just heard")
        assertTrue(ex.playing)
    }

    @Test fun steppingPastTheEdgeWhilePlayingKeepsPlaying() {
        press(play)
        val plays = synth.plays.size
        press(back)
        assertEquals(Cue.EDGE, synth.cues.last())
        assertTrue(ex.playing)
        assertEquals(plays, synth.plays.size, "the music is not restarted")
    }

    @Test fun routingWhilePlayingPlaysOnFromThere() {
        press(forward)
        press(play)
        press(DeviceKey.Route(ex.currentTimeline!!.cellIndexOf(f(4))))
        assertTrue(ex.playing)
        assertEquals(f(4), ex.cursor)
        assertTrue(synth.plays.last().maxOf { it.atMs } > 3000.0, "the music goes on, not just one step")
        synth.onMark(1)
        assertEquals(f(5), ex.cursor, "the cursor follows the music from there")
        press(DeviceKey.Route(ex.currentTimeline!!.cellIndexOf(f(5))))
        assertFalse(ex.playing, "the cursor's own cell describes, which pauses")
        press(play); press(stop)
        assertEquals(f(5), ex.cursor)
    }

    @Test fun stopAfterRoutingReturnsToWherePlayingStarted() {
        press(forward)
        press(play)
        press(DeviceKey.Route(ex.currentTimeline!!.cellIndexOf(f(4))))
        press(stop)
        assertEquals(f(1), ex.cursor)
    }

    @Test fun jumpingToTheEndWhilePlayingPausesFirst() {
        press(play)
        ex.execute(Command.TO_END)
        assertFalse(ex.playing)
    }

    @Test fun theEndCellSaysTheEnd() {
        val end = ex.currentTimeline!!.cells.size - 1
        press(DeviceKey.Route(end))
        assertEquals("end of the score", speech.said.last())
        assertEquals(f(0), ex.cursor, "the cursor stays")
    }

    @Test fun describeAndRoute() {
        ex.press(DeviceKey.Enter())
        assertEquals("pickup bar, beat 3. right hand: D 5, quarter. left hand: rest, quarter.", speech.said.last())
        val cursorCell = ex.currentTimeline!!.cursorCellOnPage(ex.page, ex.cursor)!!
        press(DeviceKey.Route(cursorCell))
        assertTrue("key G major" in speech.said.last(), "a second press gives the details")

        val target = ex.currentTimeline!!.cellIndexOf(f(4))
        press(DeviceKey.Route(target))
        assertEquals(f(4), ex.cursor)
        assertEquals(dots(1, 2, 5, 7, 8), line.cells[target].toInt() and 0xFF)
    }

    @Test fun theDevicesStandardKeys() {
        for (space in listOf(true, false)) {
            press(DeviceKey.Chord(dots(4), space))
            assertEquals(f(1), ex.cursor, "next, as Forward")
            press(DeviceKey.Chord(dots(1), space))
            assertEquals(f(0), ex.cursor, "previous, as Back")
        }
        val space = DeviceKey.Chord(0, space = true)
        press(space)
        assertTrue(ex.playing)
        press(space)
        assertFalse(ex.playing)
        press(space); synth.onMark(3); press(DeviceKey.Backspace)
        assertFalse(ex.playing)
        assertEquals(f(0), ex.cursor, "Backspace is Stop")
    }

    @Test fun backspaceWhileTypingABarNumber() {
        press(DeviceKey.Chord(dots(1, 2, 4, 5), space = true))
        press(DeviceKey.Backspace)
        assertEquals(Cue.EDGE, synth.cues.last(), "nothing to take away")
        press(DeviceKey.Chord(dots(1, 2), space = false)) // 2
        press(DeviceKey.Chord(dots(1, 4), space = false)) // 3
        press(DeviceKey.Backspace)
        press(DeviceKey.Enter())
        assertEquals("2", ex.score!!.measureAt(ex.cursor)!!.number)
    }

    @Test fun enterAndOOpens() {
        var asked = 0
        val e = Explorer(FakeLine(32), FakeSynth(), FakeSpeech(), onOpenRequest = { asked++ }).also { it.load(Fixtures.waltz) }
        e.press(DeviceKey.Enter(dots(1, 3, 5)))
        assertEquals(1, asked)
    }

    @Test fun enterAndUUpdates() {
        var asked = 0
        val s = FakeSynth()
        val e = Explorer(FakeLine(32), s, FakeSpeech(), onUpdateRequest = { asked++ })
        e.press(DeviceKey.Enter(dots(1, 3, 6)))
        assertEquals(1, asked, "even without a score")
        e.load(Fixtures.waltz)
        e.execute(Command.PLAY_PAUSE)
        e.press(DeviceKey.Enter(dots(1, 3, 6)))
        assertEquals(2, asked)
        assertFalse(e.playing, "paused, to hear the answer")
    }

    @Test fun pageKeysWhateverTheStep() {
        val s = FakeSynth()
        val e = Explorer(FakeLine(8), s, FakeSpeech()).also { it.load(Fixtures.waltz) }
        val pages = e.currentTimeline!!.pageStartTimes
        val next = DeviceKey.Chord(dots(3, 4, 5), space = true)
        val previous = DeviceKey.Chord(dots(1, 2, 6), space = true)
        e.press(previous)
        assertEquals(Cue.EDGE, s.cues.last())
        e.press(next); e.press(next)
        assertEquals(pages[2], e.cursor)
        e.press(DeviceKey.Chord(dots(4), space = true)) // a bar further on
        e.press(previous)
        assertEquals(pages[e.page], e.cursor, "to the start of a page")
        assertEquals(Step.BAR, e.step)
        e.press(play); e.press(next)
        assertTrue(e.playing, "the music goes there and plays on")
        repeat(pages.size) { e.press(next) }
        assertEquals(pages.last(), e.cursor)
        assertEquals(Cue.EDGE, s.cues.last())
        assertTrue(e.playing)
    }

    @Test fun pageStaysStillDuringPlayback() {
        val narrowLine = FakeLine(8)
        val s = FakeSynth()
        val e = Explorer(narrowLine, s, FakeSpeech()).also { it.load(Fixtures.waltz) }
        e.press(play)
        var turns = 0
        var lastPage = e.page
        for (i in s.marks.indices) {
            s.onMark(i)
            if (e.page != lastPage) { turns++; lastPage = e.page }
            assertEquals(e.currentTimeline!!.pageOf(e.cursor), e.page)
            assertTrue(e.currentTimeline!!.cursorCellOnPage(e.page, e.cursor) != null)
        }
        assertEquals(e.currentTimeline!!.pageCount - 1, turns)
        assertEquals(turns, s.cues.count { it == Cue.PAGE })
    }

    @Test fun everyControlWorksOnBothSamples() {
        for (score in listOf(Fixtures.waltz, Fixtures.duet)) {
            val s = FakeSynth()
            val e = Explorer(FakeLine(), s, FakeSpeech()).also { it.load(score) }
            val keys = MediaButton.entries.map { DeviceKey.Media(it) } +
                Side.entries.flatMap { listOf(DeviceKey.Scroll(it, true), DeviceKey.Scroll(it, false)) } +
                (0 until 32).map { DeviceKey.Route(it) } + DeviceKey.Enter() +
                (1..6).map { DeviceKey.Chord(dots(it), space = true) }
            repeat(3) { for (k in keys) { e.press(k); if (e.playing) s.onMark(0) } }
            for (c in Command.entries) e.execute(c)
        }
    }

    @Test fun withoutAScore() {
        val sp = FakeSpeech()
        var opened = false
        val e = Explorer(FakeLine(), FakeSynth(), sp, onOpenRequest = { opened = true })
        e.press(forward)
        assertTrue(sp.said.last().startsWith("No score"))
        e.press(DeviceKey.Chord(dots(1, 3, 5), space = true))
        assertTrue(opened)
    }
}
