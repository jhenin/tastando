package org.musictouch.core

/** A written pitch. [alter] is in semitones (1 = sharp, -1 = flat). */
data class Pitch(val step: Char, val alter: Int, val octave: Int) {
    /** The MIDI number of the written pitch (middle C, C4, is 60). */
    val midi: Int get() = 12 * (octave + 1) + STEP_SEMITONES.getValue(step) + alter

    companion object {
        val STEP_SEMITONES = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)
    }
}

/** One staff of one part. [index] counts all staves of the score, top to bottom. */
data class Staff(
    val index: Int,
    val part: Int,
    val partName: String,
    /** 1-based number within its part. */
    val numberInPart: Int,
    val stavesInPart: Int,
)

data class Part(
    val index: Int,
    val name: String,
    /** General MIDI program, 0-based (0 is the acoustic piano). */
    val program: Int,
    /** Semitones to add to a written pitch to get the sounding one. */
    val transpose: Int,
    val percussion: Boolean,
)

enum class Barline { NONE, DOUBLE, FINAL }

data class Measure(
    val index: Int,
    /** The number printed in the score ("12", or "12a" for a split bar). */
    val number: String,
    val start: Frac,
    /** The length actually filled, which is shorter than [nominal] in a pickup bar. */
    val length: Frac,
    /** The length the time signature gives. */
    val nominal: Frac,
    val beats: Int,
    val beatType: Int,
    val keyFifths: Int,
    val keyMode: String?,
    /** For a pickup bar, how far into a full bar it starts, so its beats count from the end. */
    val offset: Frac,
    val repeatStart: Boolean,
    val repeatEnd: Boolean,
    /** How many times the repeat is played in all, when the score says so. */
    val repeatTimes: Int?,
    val barlineEnd: Barline,
    /** The numbers of the first/second ending that starts at this bar, such as "1" or "1, 2". */
    val endingStart: String?,
    val rehearsal: String?,
    /** Layout from the MusicXML, when the score has it. */
    val page: Int?,
    val line: Int?,
    val timeChanged: Boolean,
    val keyChanged: Boolean,
) {
    val end: Frac get() = start + length

    /** A compound meter (6/8, 9/8, 12/8...) is felt in dotted beats. */
    val compound: Boolean get() = beatType >= 8 && beats % 3 == 0 && beats > 3

    /** The length of one felt beat. */
    val beatLength: Frac get() = if (compound) Frac.of(12, beatType) else Frac.of(4, beatType)
}

data class Note(
    val id: Int,
    val part: Int,
    val staff: Int,
    val voice: String,
    val measure: Int,
    val start: Frac,
    /** The written length; zero for a grace note. */
    val duration: Frac,
    /** Null for a rest. */
    val pitch: Pitch?,
    val unpitched: Boolean = false,
    val grace: Boolean = false,
    val tieStart: Boolean = false,
    val tieStop: Boolean = false,
    /** MusicXML's note type: "quarter", "eighth"... null when the file does not say. */
    val type: String? = null,
    val dots: Int = 0,
    /** The tuplet ratio, such as 3 in the time of 2, or null. */
    val tuplet: Pair<Int, Int>? = null,
    val articulations: List<String> = emptyList(),
    val fingering: String? = null,
    val slurStart: Boolean = false,
    val slurStop: Boolean = false,
    val lyric: String? = null,
    val wholeMeasureRest: Boolean = false,
    /** The MIDI number heard, after the part's transposition; null for a rest. */
    val soundingMidi: Int? = null,
    /** The end of the sound, after following ties. Set by [Score] after reading. */
    val soundEnd: Frac = start + duration,
    /** True when this note only continues a tied note: it adds no new sound. Set by [Score]. */
    val continuation: Boolean = false,
) {
    val isRest get() = pitch == null && !unpitched
    val end get() = start + duration
}

/** A HAIRPIN's text is "crescendo" or "diminuendo". */
enum class DirectionKind { DYNAMIC, HAIRPIN, WORDS, TEMPO }

data class Direction(
    val start: Frac, val staff: Int, val kind: DirectionKind, val text: String,
    /** Where a hairpin ends; null for the other kinds. */
    val end: Frac? = null,
)

data class Tempo(val start: Frac, val quarterPerMinute: Double)

class Score(
    val title: String?,
    val composer: String?,
    val parts: List<Part>,
    val staves: List<Staff>,
    val measures: List<Measure>,
    notes: List<Note>,
    val directions: List<Direction>,
    tempos: List<Tempo>,
    /** What was in the file but could not be understood, for the developer. */
    val warnings: List<String>,
) {
    /** All notes, rests and grace notes, by time then staff then pitch. */
    val notes: List<Note> = linkTies(notes).sortedWith(
        compareBy<Note>({ it.start }, { it.grace.not() }, { it.staff }, { -(it.soundingMidi ?: -1) })
    )

    val tempos: List<Tempo> =
        if (tempos.isEmpty() || tempos.first().start > Frac.ZERO) listOf(Tempo(Frac.ZERO, DEFAULT_TEMPO)) + tempos
        else tempos

    val end: Frac get() = measures.lastOrNull()?.end ?: Frac.ZERO

    /** Bars that begin a section: the start, rehearsal marks, repeats, double bars, new keys or meters. */
    val sectionStarts: List<Int> by lazy {
        measures.filter { m ->
            val prev = measures.getOrNull(m.index - 1)
            m.index == 0 || m.rehearsal != null || m.repeatStart || m.keyChanged || m.timeChanged ||
                (prev != null && (prev.repeatEnd || prev.barlineEnd != Barline.NONE))
        }.map { it.index }
    }

    /**
     * The dynamic in force on [staff] at [t], such as "pp", or null before the first one. It counts
     * for every staff of its part: a piano's marks are written once, by either hand. Only when the
     * staves are marked at the same moment does each follow its own.
     */
    fun dynamicAt(staff: Int, t: Frac): String? {
        val part = staves[staff].part
        val marks = directions.filter { it.kind == DirectionKind.DYNAMIC && it.start <= t && staves[it.staff].part == part }
        val latest = marks.maxOfOrNull { it.start }
        val inForce = marks.filter { it.start == latest }
        return (inForce.lastOrNull { it.staff == staff } ?: inForce.lastOrNull())?.text
    }

    fun measureAt(t: Frac): Measure {
        var lo = 0
        var hi = measures.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (measures[mid].start <= t) lo = mid else hi = mid - 1
        }
        return measures[lo]
    }

    fun sectionOf(measure: Int): Int = sectionStarts.last { it <= measure }

    /** Real tempo, in quarter notes per minute, at [t]. */
    fun tempoAt(t: Frac): Double = tempos.last { it.start <= t }.quarterPerMinute

    /** Milliseconds from the start of the score to [t], at speed factor [speed] (1 = as written). */
    fun millisAt(t: Frac, speed: Double = 1.0): Double {
        var ms = 0.0
        for ((i, tempo) in tempos.withIndex()) {
            if (tempo.start >= t) break
            val segEnd = min(t, tempos.getOrNull(i + 1)?.start ?: t)
            ms += (segEnd - tempo.start).toDouble() * 60000.0 / (tempo.quarterPerMinute * speed)
        }
        return ms
    }

    /**
     * The score time reached after [ms] milliseconds of playing from the start: the inverse of
     * [millisAt], rounded to a [TICKS]th of a quarter note.
     */
    fun timeAt(ms: Double, speed: Double = 1.0): Frac {
        var left = ms
        for ((i, tempo) in tempos.withIndex()) {
            val next = tempos.getOrNull(i + 1)?.start
            val perQuarter = 60000.0 / (tempo.quarterPerMinute * speed)
            val segMs = next?.let { (it - tempo.start).toDouble() * perQuarter }
            if (segMs == null || left < segMs) {
                val q = tempo.start.toDouble() + left / perQuarter
                return min(Frac.of(Math.round(q * TICKS), TICKS), end)
            }
            left -= segMs
        }
        return min(Frac.of(Math.round(ms / (60000.0 / (DEFAULT_TEMPO * speed)) * TICKS), TICKS), end)
    }

    companion object {
        const val DEFAULT_TEMPO = 100.0
        /** Divisions of a quarter note for times read back from a clock. */
        const val TICKS = 960L

        /** Gives each note the end of its sound: a tied chain sounds until its last note ends. */
        private fun linkTies(notes: List<Note>): List<Note> {
            val byKey = notes.filter { !it.isRest && !it.grace }
                .groupBy { Triple(it.part, it.voice, it.soundingMidi) }
            val ends = HashMap<Int, Frac>()
            val continued = HashSet<Int>()
            for ((_, list) in byKey) {
                val sorted = list.sortedBy { it.start }
                // Walk backwards so that each note knows where the rest of its chain ends.
                val byStart = sorted.associateBy { it.start }
                for (n in sorted.asReversed()) {
                    val next = if (n.tieStart) byStart[n.end]?.takeIf { it.tieStop } else null
                    if (next != null) continued += next.id
                    ends[n.id] = if (next != null) ends[next.id] ?: next.end else n.end
                }
            }
            return notes.map { n ->
                val end = ends[n.id]
                if (end == null && n.id !in continued) n
                else n.copy(soundEnd = end ?: n.soundEnd, continuation = n.id in continued)
            }
        }
    }
}
