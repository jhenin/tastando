package org.musictouch.core

import java.io.File

object Fixtures {
    private val samples = File(System.getProperty("samples") ?: "../samples")
    /** Short scores written for the tests, which depend on their exact content. */
    private val testScores = File(System.getProperty("testScores") ?: "src/test/scores")
    fun bytes(name: String) = listOf(testScores, samples).map { File(it, name) }.first { it.exists() }.readBytes()
    val waltz: Score by lazy { MusicXmlReader.read(bytes("little-waltz.musicxml")) }
    val duet: Score by lazy { MusicXmlReader.read(bytes("duet-six-eight.musicxml")) }
    /** Victoria, O magnum mysterium: four voices, 74 bars (CPDL edition by Miguel Astor, freely distributable). */
    val victoria: Score by lazy { MusicXmlReader.read(bytes("Victoria.mxl")) }
}

fun f(n: Int, d: Int = 1) = Frac.of(n, d)

class FakeLine(override val width: Int = 32) : BrailleLine {
    var cells = ByteArray(width)
    override fun show(cells: ByteArray) { this.cells = cells.copyOf() }
}

class FakeSynth : Synth {
    val plays = ArrayList<List<Sound>>()
    val cues = ArrayList<Cue>()
    var marks: List<Double> = emptyList()
    var onMark: (Int) -> Unit = {}
    var onDone: () -> Unit = {}
    var stops = 0
    /** How far the current play has got: set by a test to stand for the clock. */
    var position: Double? = null
    override fun play(sounds: List<Sound>, swells: List<Swell>, marksMs: List<Double>, onMark: (Int) -> Unit, onDone: () -> Unit) {
        plays += sounds; marks = marksMs; this.onMark = onMark; this.onDone = onDone; position = 0.0
    }
    override fun stop() { stops++; onMark = {}; onDone = {}; position = null }
    override fun positionMs() = position
    override fun cue(cue: Cue) { cues += cue }
}

class FakeSpeech : Speech {
    val said = ArrayList<String>()
    override fun say(text: String) { said += text }
    override fun stop() {}
}
