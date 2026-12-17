package org.musictouch.core

/** What is heard and described: the whole score, one staff, or one voice. */
sealed interface Layer {
    fun includes(note: Note): Boolean

    data object All : Layer {
        override fun includes(note: Note) = true
    }

    data class OneStaff(val staff: Int) : Layer {
        override fun includes(note: Note) = note.staff == staff
    }

    data class OneVoice(val voice: String, val staff: Int, val number: Int) : Layer {
        override fun includes(note: Note) = note.voice == voice
    }
}

/**
 * How far one move goes. Ordered from the largest to the smallest. PAGE is one page of the
 * Braille line: its stops come from the [Timeline], so [Navigation] alone treats it as BAR.
 */
enum class Step { SECTION, PAGE, BAR, BEAT, NOTE }

/** Where the cursor can stop, for every step and layer of one score. */
class Navigation(val score: Score) {

    /**
     * Everything first, then each staff followed by its voices, top to bottom. A staff appears
     * only when there are several; a voice only when its staff has several.
     */
    val layers: List<Layer> = buildList {
        add(Layer.All)
        val sounding = score.notes.filter { !it.isRest }
        for (staff in score.staves) {
            if (score.staves.size > 1) add(Layer.OneStaff(staff.index))
            // A voice belongs to the staff where most of its notes are.
            val voices = sounding.groupBy { it.voice }
                .filter { (_, ns) -> ns.groupingBy { it.staff }.eachCount().maxBy { it.value }.key == staff.index }
                .keys.sortedBy { it.substringAfter(':').toIntOrNull() ?: Int.MAX_VALUE }
            if (voices.size > 1) voices.forEachIndexed { i, v -> add(Layer.OneVoice(v, staff.index, i + 1)) }
        }
    }

    private val cache = HashMap<Pair<Step, Layer>, List<Frac>>()

    /** The sorted times where the cursor stops for [step] in [layer]. */
    fun stops(step: Step, layer: Layer): List<Frac> = cache.getOrPut(step to layer) {
        when (step) {
            Step.SECTION -> score.sectionStarts.map { score.measures[it].start }
            Step.BAR, Step.PAGE -> score.measures.map { it.start }
            Step.BEAT -> score.measures.flatMap { beatsOf(it) }
            Step.NOTE -> noteStops(layer)
        }
    }

    private fun beatsOf(m: Measure): List<Frac> {
        val out = ArrayList<Frac>()
        out += m.start
        // The first beat at or after the bar start, counting from the full bar's start.
        var p = m.beatLength - m.offset.mod(m.beatLength)
        if (p == m.beatLength) p = Frac.ZERO
        while (p < m.length) {
            if (p > Frac.ZERO) out += m.start + p
            p += m.beatLength
        }
        return out
    }

    /** Where a sound starts in the layer, and where a rest starts while the layer is silent. */
    private fun noteStops(layer: Layer): List<Frac> {
        val inLayer = score.notes.filter { layer.includes(it) && !it.grace }
        val sounds = inLayer.filter { !it.isRest }
        val starts = sounds.filter { !it.continuation }.map { it.start }.toSortedSet()
        for (r in inLayer.filter { it.isRest }) {
            if (sounds.none { it.start <= r.start && it.soundEnd > r.start }) starts += r.start
        }
        if (starts.isEmpty()) starts += Frac.ZERO
        return starts.toList()
    }

    fun next(step: Step, layer: Layer, from: Frac): Frac? = stops(step, layer).firstOrNull { it > from }
    fun previous(step: Step, layer: Layer, from: Frac): Frac? = stops(step, layer).lastOrNull { it < from }

    /** The stop at or before [t]: where the cursor is "in" for that step. */
    fun stopAtOrBefore(step: Step, layer: Layer, t: Frac): Frac =
        stops(step, layer).lastOrNull { it <= t } ?: stops(step, layer).first()

    /** Notes of the layer that start exactly at [t], graces first, low to high. */
    fun startingAt(layer: Layer, t: Frac): List<Note> =
        score.notes.filter { it.start == t && layer.includes(it) && !it.continuation }

    /** Notes of the layer sounding at [t], including held ones, low to high. */
    fun soundingAt(layer: Layer, t: Frac): List<Note> =
        score.notes.filter { !it.isRest && !it.grace && !it.continuation && layer.includes(it) && it.start <= t && it.soundEnd > t }
            .sortedBy { it.soundingMidi }

    /** Notes of the layer that sound somewhere in [from, to). */
    fun soundingBetween(layer: Layer, from: Frac, to: Frac): List<Note> =
        score.notes.filter {
            !it.isRest && !it.continuation && layer.includes(it) && it.start < to &&
                (it.soundEnd > from || (it.grace && it.start >= from))
        }
}
