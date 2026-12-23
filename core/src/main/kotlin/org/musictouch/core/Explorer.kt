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
    /** Called when the person asks for a new version of the app. */
    private val onUpdateRequest: () -> Unit = {},
    /** What each dot of the line means: `braille-line.properties`. */
    val lineDots: LineConventions = LineConventions.DEFAULT,
) {
    var score: Score? = null; private set
    private var nav: Navigation? = null
    private var timeline: Timeline? = null
    private var describer: Describer? = null
    private var playback: Playback? = null

    var cursor: Frac = Frac.ZERO; private set
    var step: Step = Step.BAR; private set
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
    /** The bar number being typed after Go to bar, or null. */
    var numberEntry: String? = null; private set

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

    /** [name]: what to call the score when it has no title, such as its file name. */
    fun load(newScore: Score, name: String? = null) {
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
        say(words.opened(newScore.title ?: name, newScore.measures.size))
        changed()
    }

    /** For what the host has to say, such as that there is no sound. */
    fun announce(text: String) = say(text)

    fun loadFailed(reason: String) = say(words.cannotOpen(reason))

    private fun buildTimeline() {
        val s = score ?: return
        timeline = Timeline(nav!!, line.width, scale, lineDots)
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
        if (numberEntry != null && typeNumber(key)) { changed(); return }
        if (key is DeviceKey.Route) route(key.cell) else keyMap.commandFor(key)?.let { execute(it) }
    }

    /**
     * While a bar number is typed: digits (Braille a to j, the number sign optional) are added
     * and echoed, Backspace takes the last one away, Enter jumps. Any other key leaves the entry and then acts as usual.
     * Returns true when the key was used here.
     */
    private fun typeNumber(key: DeviceKey): Boolean {
        when {
            key is DeviceKey.Chord && !key.space -> {
                if (key.dots != lineDots.numberSign) {
                    val d = lineDots.digitOf[key.dots]
                    if (d == null) synth.cue(Cue.EDGE) else { numberEntry += d; say(words.digit(d)) }
                }
                refreshLine()
                return true
            }
            key is DeviceKey.Enter -> { goToTypedBar(); return true }
            key is DeviceKey.Backspace -> {
                if (numberEntry.isNullOrEmpty()) synth.cue(Cue.EDGE) else numberEntry = numberEntry!!.dropLast(1)
                refreshLine()
                return true
            }
        }
        numberEntry = null
        refreshLine()
        return false
    }

    private fun goToTypedBar() {
        val typed = numberEntry.orEmpty()
        numberEntry = null
        val m = score?.measures?.firstOrNull { it.number == typed }
        when {
            typed.isEmpty() -> { refreshLine(); say(words.noNumber()) }
            m == null -> { refreshLine(); say(words.noBar(typed)) }
            else -> { setCursor(m.start, cue = false); audition() }
        }
    }

    fun execute(command: Command) {
        if (command != Command.DESCRIBE) describeLevel = 0
        if (score == null) {
            when (command) {
                Command.OPEN -> onOpenRequest()
                Command.UPDATE -> onUpdateRequest()
                Command.HELP -> say(words.help())
                else -> say(words.noScore())
            }
            return
        }
        val keepsPlaying = command in setOf(
            Command.PLAY_PAUSE, Command.STOP_OR_ARPEGGIATE, Command.SLOWER, Command.FASTER,
            Command.LAYER_UP, Command.LAYER_DOWN,
            // Experiment: the music moves with the step and plays on from there.
            Command.PREVIOUS, Command.NEXT, Command.PAGE_BACK, Command.PAGE_FORWARD,
            // Playback follows the cells, not the step: a new step only changes where moving goes.
            Command.STEP_LARGER, Command.STEP_SMALLER,
        )
        if (playing && !keepsPlaying) pause()

        when (command) {
            Command.PREVIOUS -> move(forward = false)
            Command.NEXT -> move(forward = true)
            Command.PAGE_BACK -> movePage(-1)
            Command.PAGE_FORWARD -> movePage(+1)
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
            Command.GO_TO_BAR -> { numberEntry = ""; refreshLine(); say(words.goToBar()) }
            Command.TO_START -> jump(stopsFor(step).first())
            Command.TO_END -> jump(stopsFor(step).last())
            Command.CANCEL -> speech.stop()
            Command.HELP -> say(words.help())
            Command.OPEN -> onOpenRequest()
            Command.UPDATE -> onUpdateRequest()
        }
        changed()
    }

    /**
     * A routing key: jump to that cell and hear it, or describe if it is the cursor's cell.
     * While playing, the music goes to that cell and plays on (experiment, as for [move]).
     */
    fun route(cell: Int) {
        val tl = timeline
        if (tl == null) { say(words.noScore()); return }
        if (tl.cursorCellOnPage(page, cursor) == cell) { execute(Command.DESCRIBE); return }
        describeLevel = 0
        if (tl.pageCells(page).getOrNull(cell) is Timeline.Cell.End) {
            if (playing) pause()
            say(words.endOfScore())
            return
        }
        val target = tl.routeTarget(page, cell, layer)
        if (target == null) { synth.cue(Cue.EDGE); return }
        setCursor(target)
        if (playing) playOnFrom(target) else audition()
        changed()
    }

    // ---- commands ----

    /** To the next or previous stop. While playing, the music goes there too and plays on. */
    private fun move(forward: Boolean) {
        val stops = stopsFor(step)
        // While playing, the cursor is at the start of its cell and the music may be further on:
        // forward counts from the music, so that it never replays what was just heard.
        val from = if (playing && forward) max(cursor, playedTime()) else cursor
        val target = if (forward) stops.firstOrNull { it > from } else stops.lastOrNull { it < from }
        if (target == null) { synth.cue(Cue.EDGE); return }
        setCursor(target)
        if (playing) playOnFrom(target) else audition()
    }

    /** To the start of the page before or after the one shown. */
    private fun movePage(delta: Int) {
        val tl = timeline!!
        val target = tl.pageStartTimes.let { if (delta > 0) it.firstOrNull { t -> t > cursor } else it.lastOrNull { t -> tl.pageOf(t) < page } }
        if (target == null) { synth.cue(Cue.EDGE); return }
        setCursor(target, cue = false)
        if (playing) playOnFrom(target) else audition()
    }

    /** Where the cursor stops for [s]: Braille pages come from the timeline, the rest from [Navigation]. */
    private fun stopsFor(s: Step): List<Frac> =
        if (s == Step.PAGE) timeline!!.pageStartTimes else nav!!.stops(s, layer)

    private fun jump(target: Frac) {
        if (target == cursor) { synth.cue(Cue.EDGE); return }
        setCursor(target, cue = false)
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
                    synth.play(pb.perform(held, cursor, speed, maxMs = 1500.0))
                    return
                }
                heard = starting
                synth.play(pb.perform(starting, cursor, speed, maxMs = 2000.0))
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
            Step.SECTION, Step.PAGE -> {
                // A section or a page is heard by its first bar.
                to = s.measureAt(cursor).end
                notes = n.soundingBetween(layer, cursor, to)
            }
        }
        heard = notes.filter { it.start >= cursor }
        if (notes.isEmpty()) { synth.stop(); synth.cue(Cue.REST); return }
        synth.play(pb.perform(notes, cursor, speed, to = to))
    }

    /** Where the current play began in the score, and the speed it plays at. */
    private var playFrom: Frac = Frac.ZERO
    private var playSpeed = 1.0

    /** The score time the music has reached, or the cursor when nothing plays. */
    private fun playedTime(): Frac {
        val s = score!!
        val ms = synth.positionMs() ?: return cursor
        return max(playFrom, s.timeAt(s.millisAt(playFrom, playSpeed) + ms, playSpeed))
    }

    /**
     * Plays again from the moment the music has reached, after a change of voice or speed: the
     * music carries on, nothing is replayed. Stop still returns to where playing first started.
     */
    private fun continuePlaying() = playOnFrom(playedTime())

    /** Goes on playing, from [from]. Stop still returns to where playing first started. */
    private fun playOnFrom(from: Frac) {
        val start = playStart
        synth.stop()
        play(from)
        playStart = start
    }

    private fun play(from: Frac = cursor) {
        val s = score!!
        val n = nav!!
        if (from >= s.end) { synth.cue(Cue.EDGE); return }
        val notes = n.soundingBetween(layer, from, s.end)
        val origin = s.millisAt(from, speed)
        // The cursor follows the music cell by cell, whatever the step, so that a pause leaves it
        // where the music was and moving on starts from there.
        val stops = timeline!!.cells.filterIsInstance<Timeline.Cell.Slot>().map { it.start }.filter { it >= from }.distinct()
        playStart = from
        playFrom = from
        playSpeed = speed
        playing = true
        heard = n.soundingAt(layer, from)
        val p = playback!!.perform(notes, from, speed)
        synth.play(
            p.sounds,
            p.swells,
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
                continuePlaying()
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
        say(words.speed((speed * 100).toInt()))
        if (playing) continuePlaying()
    }

    private fun changeScale(delta: Int) {
        val next = scale + delta
        if (next !in 0 until Timeline.SCALES) { synth.cue(Cue.EDGE); return }
        scale = next
        buildTimeline()
        val m = score!!.measureAt(cursor.coerceAtMost(score!!.end))
        say(words.cells(Timeline.beatsPerCell(m, scale)?.let(words::beatsPerCell) ?: words.oneBar()))
    }

    private fun describe() {
        val d = describer!!
        describeLevel = if (describeLevel == 1) 2 else 1
        say(if (describeLevel == 1) d.brief(cursor, layer, focusedNote) else d.details(cursor, layer, focusedNote))
    }

    // ---- display ----

    /** [cue]: signal a page turn. Not for jumps, where the music heard says enough. */
    private fun setCursor(t: Frac, cue: Boolean = true) {
        cursor = t
        focusedNote = null // the note's own voice or staff stays selected
        val tl = timeline ?: return
        val p = tl.pageOf(t)
        if (p != page) {
            page = p
            if (cue) synth.cue(Cue.PAGE)
        }
        refreshLine()
    }

    private fun refreshLine() {
        numberEntry?.let { typed ->
            // While typing a bar number, the line shows it: number sign, then the digits.
            val cells = ByteArray(line.width)
            (listOf(lineDots.numberSign) + typed.map { lineDots.digits.getValue(it) }).take(line.width)
                .forEachIndexed { i, d -> cells[i] = d.toByte() }
            line.show(cells)
            return
        }
        val tl = timeline ?: return
        line.show(tl.render(page, layer, cursor))
    }

    private fun say(text: String) {
        lastSpoken = text
        speech.say(text)
        changed()
    }

    private fun changed() = listeners.forEach { it() }

    private fun Synth.play(p: Performance) = play(p.sounds, p.swells)

    companion object {
        val SPEEDS = listOf(0.25, 0.33, 0.5, 0.67, 0.75, 1.0, 1.25, 1.5, 2.0)

    }
}
