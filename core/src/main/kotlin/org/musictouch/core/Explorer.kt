package org.musictouch.core

/**
 * The score explorer: one cursor in time, a step size, a choice of what is heard, and the Braille
 * line as a map. Every control of the device ends up in [press].
 *
 * Not thread-safe: see [Ports.kt][BrailleLine] for the threading contract.
 */
class Explorer(
    private val line: BrailleLine,
    private val synth: Synth,
    private val speech: Speech,
    private val words: Words = Words(),
    private val keyMap: KeyMap = KeyMap.DEFAULT,
    /** Called when the person asks to open a score; the host shows its file picker. */
    private val onOpenRequest: () -> Unit = {},
) {
    var score: Score? = null; private set
    private var nav: Navigation? = null
    private var timeline: Timeline? = null
    private var describer: Describer? = null
    private var playback: Playback? = null

    var cursor: Frac = Frac.ZERO; private set
    var step: Step = Step.NOTE; private set
    var layerIndex: Int = 0; private set
    var speedIndex: Int = SPEEDS.indexOf(1.0); private set
    var scale: Int = Timeline.DEFAULT_SCALE; private set
    var page: Int = 0; private set
    var playing: Boolean = false; private set
    private var playStart: Frac = Frac.ZERO
    /**
     * A single note sounding at the cursor, when the vertical axis has gone down to the notes.
     * [layerIndex] then holds the note's own voice or staff, which stays selected once the
     * cursor moves on.
     */
    var focusedNote: Note? = null; private set
    private var describeLevel = 0

    /** For the developer view: the last words said, and the notes last sent to the synthesiser. */
    var lastSpoken: String = ""; private set
    var heard: List<Note> = emptyList(); private set

    private val listeners = ArrayList<() -> Unit>()

    /** Called after every change of state, for the developer view. */
    fun addListener(l: () -> Unit) { listeners += l }

    val layers: List<Layer> get() = nav?.layers ?: listOf(Layer.All)
    val layer: Layer get() = layers[layerIndex.coerceIn(layers.indices)]
    val speed: Double get() = SPEEDS[speedIndex]
    val currentTimeline: Timeline? get() = timeline
    val navigation: Navigation? get() = nav

    fun layerName(l: Layer = layer): String = score?.let { words.layer(it, l) } ?: ""

    // ---- loading ----

    fun load(newScore: Score) {
        stopPlaying()
        score = newScore
        val n = Navigation(newScore)
        nav = n
        describer = Describer(n, words)
        playback = Playback(newScore)
        layerIndex = 0
        focusedNote = null
        describeLevel = 0
        cursor = Frac.ZERO
        buildTimeline()
        say(words.opened(newScore.title, newScore.measures.size))
        changed()
    }

    fun loadFailed(reason: String) = say(words.cannotOpen(reason))

    private fun buildTimeline() {
        val s = score ?: return
        timeline = Timeline(nav!!, line.width, scale)
        page = timeline!!.pageOf(cursor.coerceAtMost(s.end))
        refreshLine()
    }

    /** Call after the Braille line changed width: the pages are cut again. */
    fun lineChanged() {
        buildTimeline()
        changed()
    }

    // ---- input ----

    fun press(key: DeviceKey) {
        if (key is DeviceKey.Route) route(key.cell) else keyMap.commandFor(key)?.let { execute(it) }
    }

    fun execute(command: Command) {
        if (command != Command.DESCRIBE) describeLevel = 0
        if (score == null) {
            when (command) {
                Command.OPEN -> onOpenRequest()
                Command.HELP -> say(words.help())
                else -> say(words.noScore())
            }
            return
        }
        val keepsPlaying = command in setOf(
            Command.PLAY_PAUSE, Command.STOP_OR_ARPEGGIATE, Command.SLOWER, Command.FASTER,
            Command.LAYER_UP, Command.LAYER_DOWN,
        )
        if (playing && !keepsPlaying) pause()

        when (command) {
            Command.PREVIOUS -> move(forward = false)
            Command.NEXT -> move(forward = true)
            Command.PLAY_PAUSE -> if (playing) pause() else play()
            Command.STOP_OR_ARPEGGIATE -> if (playing) { stopPlaying(); setCursor(playStart) } else arpeggiate()
            Command.STEP_LARGER -> changeStep(-1)
            Command.STEP_SMALLER -> changeStep(+1)
            Command.LAYER_UP -> moveVertical(-1)
            Command.LAYER_DOWN -> moveVertical(+1)
            Command.SLOWER -> changeSpeed(-1)
            Command.FASTER -> changeSpeed(+1)
            Command.CELLS_WIDER -> changeScale(-1)
            Command.CELLS_NARROWER -> changeScale(+1)
            Command.DESCRIBE -> describe()
            Command.HELP -> say(words.help())
            Command.OPEN -> onOpenRequest()
        }
        changed()
    }

    /** A routing key: jump to that cell and hear it, or describe if it is the cursor's cell. */
    fun route(cell: Int) {
        val tl = timeline
        if (tl == null) { say(words.noScore()); return }
        if (tl.cursorCellOnPage(page, cursor) == cell) { execute(Command.DESCRIBE); return }
        describeLevel = 0
        val target = tl.routeTarget(page, cell, layer)
        if (target == null) { synth.cue(Cue.EDGE); return }
        if (playing) pause()
        setCursor(target)
        audition()
        changed()
    }

    // ---- commands ----

    private fun move(forward: Boolean) {
        val n = nav!!
        val target = if (forward) n.next(step, layer, cursor) else n.previous(step, layer, cursor)
        if (target == null) { synth.cue(Cue.EDGE); return }
        setCursor(target)
        audition()
    }

    /** Plays what the cursor is on, at the size of the current step. */
    private fun audition() {
        val n = nav!!
        val pb = playback!!
        val s = score!!
        val notes: List<Note>
        val to: Frac
        when (step) {
            Step.NOTE -> {
                val starting = n.startingAt(layer, cursor).filter { !it.isRest }
                if (starting.isEmpty()) {
                    val held = n.soundingAt(layer, cursor)
                    if (held.isEmpty()) { heard = emptyList(); synth.stop(); synth.cue(Cue.REST); return }
                    heard = held
                    synth.play(pb.sounds(held, cursor, speed, maxMs = 1500.0))
                    return
                }
                heard = starting
                synth.play(pb.sounds(starting, cursor, speed, maxMs = 2000.0))
                return
            }
            Step.BEAT -> {
                to = n.next(Step.BEAT, layer, cursor) ?: s.end
                notes = n.soundingBetween(layer, cursor, to)
            }
            Step.BAR -> {
                to = n.next(Step.BAR, layer, cursor) ?: s.end
                notes = n.soundingBetween(layer, cursor, to)
            }
            Step.SECTION -> {
                to = s.measureAt(cursor).end
                notes = n.soundingBetween(layer, cursor, to)
            }
        }
        heard = notes.filter { it.start >= cursor }
        if (notes.isEmpty()) { synth.stop(); synth.cue(Cue.REST); return }
        synth.play(pb.sounds(notes, cursor, speed, to = to))
    }

    private fun play() {
        val s = score!!
        val n = nav!!
        val from = cursor
        if (from >= s.end) { synth.cue(Cue.EDGE); return }
        val notes = n.soundingBetween(layer, from, s.end)
        val origin = s.millisAt(from, speed)
        val stops = n.stops(step, layer).filter { it >= from }
        playStart = from
        playing = true
        heard = n.soundingAt(layer, from)
        synth.play(
            playback!!.sounds(notes, from, speed),
            marksMs = stops.map { s.millisAt(it, speed) - origin },
            onMark = { i ->
                if (playing) {
                    setCursor(stops[i])
                    heard = n.soundingAt(layer, stops[i])
                    changed()
                }
            },
            onDone = {
                playing = false
                changed()
            },
        )
    }

    private fun pause() {
        synth.stop()
        playing = false
    }

    private fun stopPlaying() {
        if (playing) synth.stop()
        playing = false
    }

    private fun arpeggiate() {
        val notes = focusedNote?.let { listOf(it) } ?: nav!!.soundingAt(layer, cursor)
        if (notes.isEmpty()) { synth.cue(Cue.REST); return }
        heard = notes
        synth.play(playback!!.arpeggio(notes))
    }

    private fun changeStep(delta: Int) {
        val next = step.ordinal + delta
        if (next !in Step.entries.indices) { synth.cue(Cue.EDGE); return }
        step = Step.entries[next]
        say(words.step(step))
    }

    /** The notes sounding at the cursor, top to bottom: the lower end of the vertical axis. */
    private fun chordNotes(): List<Note> = nav!!.soundingAt(Layer.All, cursor).sortedByDescending { it.soundingMidi }

    /** Where the selection is on the vertical axis: [layers], then [chordNotes]. */
    val vertical: Int
        get() = focusedNote?.let { n -> layers.size + chordNotes().indexOf(n).coerceAtLeast(0) } ?: layerIndex

    /** The voice of [n] if it has its own entry, else its staff, else everything. */
    private fun layerOf(n: Note): Int =
        layers.indexOfFirst { it is Layer.OneVoice && it.voice == n.voice }.takeIf { it >= 0 }
            ?: layers.indexOfFirst { it is Layer.OneStaff && it.staff == n.staff }.takeIf { it >= 0 }
            ?: 0

    /**
     * Moves along the vertical axis and plays the new choice, saying nothing. On a layer while
     * playing, the music goes on from where it is, in the new layer; otherwise the cursor's
     * content is heard as when moving. On a single note, that note alone is heard.
     */
    private fun moveVertical(delta: Int) {
        val notes = chordNotes()
        val next = vertical + delta
        if (next !in 0 until layers.size + notes.size) { synth.cue(Cue.EDGE); return }
        if (next < layers.size) {
            focusedNote = null
            layerIndex = next
            refreshLine()
            if (playing) {
                val start = playStart
                synth.stop()
                play()
                playStart = start // Stop still returns to where playing first started
            } else {
                audition()
            }
            return
        }
        if (playing) pause()
        val n = notes[next - layers.size]
        focusedNote = n
        layerIndex = layerOf(n)
        refreshLine()
        heard = listOf(n)
        synth.play(playback!!.arpeggio(listOf(n)))
    }

    private fun changeSpeed(delta: Int) {
        val next = speedIndex + delta
        if (next !in SPEEDS.indices) { synth.cue(Cue.EDGE); return }
        speedIndex = next
        val wasPlaying = playing
        if (wasPlaying) pause()
        say(words.speed((speed * 100).toInt()))
        if (wasPlaying) play()
    }

    private fun changeScale(delta: Int) {
        val next = scale + delta
        if (next !in Timeline.SIMPLE.indices) { synth.cue(Cue.EDGE); return }
        scale = next
        buildTimeline()
        val m = score!!.measureAt(cursor.coerceAtMost(score!!.end))
        val factors = if (m.compound) Timeline.COMPOUND else Timeline.SIMPLE
        say(words.cells(words.beatsPerCell(factors[scale])))
    }

    private fun describe() {
        val d = describer!!
        describeLevel = if (describeLevel == 1) 2 else 1
        say(if (describeLevel == 1) d.brief(cursor, layer, focusedNote) else d.details(cursor, layer, focusedNote))
    }

    // ---- display ----

    private fun setCursor(t: Frac) {
        cursor = t
        focusedNote = null // the note's own voice or staff stays selected
        val tl = timeline ?: return
        val p = tl.pageOf(t)
        if (p != page) {
            page = p
            synth.cue(Cue.PAGE)
        }
        refreshLine()
    }

    private fun refreshLine() {
        val tl = timeline ?: return
        line.show(tl.render(page, layer, cursor))
    }

    private fun say(text: String) {
        lastSpoken = text
        speech.say(text)
        changed()
    }

    private fun changed() = listeners.forEach { it() }

    companion object {
        val SPEEDS = listOf(0.25, 0.33, 0.5, 0.67, 0.75, 1.0, 1.25, 1.5, 2.0)
    }
}
