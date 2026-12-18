package org.musictouch.core

/**
 * How loud each staff is at each moment, as a MIDI velocity: the written dynamics, and the gradual
 * changes between them (hairpins, "cresc.", "dim."). As in [Score.dynamicAt], what is written on
 * one staff of a part counts for all of them, unless they are marked at the same moment.
 */
class Dynamics(private val score: Score) {

    /** From [level] at [start] evenly to [endLevel] at [end], then steady until the next one. */
    private class Segment(val start: Frac, val end: Frac, val level: Double, val endLevel: Double)

    private class Mark(val start: Frac, val level: Double)

    /** [end] is null for a word, which says where a change starts but not where it stops. */
    private class Change(val start: Frac, val end: Frac?, val sign: Int)

    private val curves: List<List<Segment>> by lazy { score.staves.map { curve(it) } }

    fun velocityAt(staff: Int, t: Frac): Double {
        val s = curves[staff].lastOrNull { it.start <= t } ?: return DEFAULT
        if (t >= s.end) return s.endLevel
        return s.level + (s.endLevel - s.level) * ((t - s.start).toDouble() / (s.end - s.start).toDouble())
    }

    /** The moments after [from] and before [to] when the level of [staff] changes, or changes pace. */
    fun turnsBetween(staff: Int, from: Frac, to: Frac): List<Frac> =
        curves[staff].flatMap { listOf(it.start, it.end) }.filter { it > from && it < to }.distinct().sorted()

    /** The loudest [staff] gets from [from] until [to], a dynamic written at [to] left out. */
    fun peakBetween(staff: Int, from: Frac, to: Frac): Double =
        (turnsBetween(staff, from, to).map { velocityAt(staff, it) } + velocityAt(staff, from) + levelJustBefore(staff, to)).max()

    /** As [velocityAt], but where a level gives way to another at [t], the earlier one. */
    fun levelJustBefore(staff: Int, t: Frac): Double {
        val s = curves[staff].lastOrNull { it.start < t } ?: return DEFAULT
        if (t >= s.end) return s.endLevel
        return s.level + (s.endLevel - s.level) * ((t - s.start).toDouble() / (s.end - s.start).toDouble())
    }

    private fun curve(staff: Staff): List<Segment> {
        val here = score.directions.filter { score.staves[it.staff].part == staff.part }
        val marks = here.filter { it.kind == DirectionKind.DYNAMIC }
            .mapNotNull { d -> levelOf(d.text)?.let { d to it } }
            .groupBy { it.first.start }
            .map { (t, same) -> Mark(t, (same.lastOrNull { it.first.staff == staff.index } ?: same.last()).second) }
            .sortedBy { it.start }
        val changes = resolve(changes(here, staff), marks)

        val out = ArrayList<Segment>()
        var level = DEFAULT
        var written = DEFAULT // the last dynamic reached: hairpins alone do not stray far from it
        var m = 0
        fun marksUpTo(t: Frac) {
            while (m < marks.size && marks[m].start <= t) {
                val k = marks[m++]
                level = k.level
                written = level
                out += Segment(k.start, k.start, level, level)
            }
        }
        for (c in changes) {
            marksUpTo(c.start)
            val end = c.end!!
            // The dynamic the change leads to, if one is written soon after it and fits its direction.
            val goal = marks.getOrNull(m)
                ?.takeIf { it.start <= end + score.measureAt(end).let { b -> b.end - b.start } && (it.level - level) * c.sign > 0 }?.level
            val target = goal
                ?: (level + c.sign * STEP).coerceIn(written - 2 * STEP, written + 2 * STEP).coerceIn(SOFTEST, LOUDEST)
            out += Segment(c.start, end, level, target)
            level = target
            if (goal != null) written = goal
        }
        marksUpTo(score.end)
        return out
    }

    /** Hairpins and words, in order; at the same moment, this staff's own come first, then hairpins. */
    private fun changes(here: List<Direction>, staff: Staff): List<Change> =
        here.mapNotNull { d ->
            when (d.kind) {
                DirectionKind.HAIRPIN -> d.end?.let { d to Change(d.start, it, if (d.text == "crescendo") 1 else -1) }
                DirectionKind.WORDS -> signOf(d.text)?.let { d to Change(d.start, null, it) }
                else -> null
            }
        }.sortedWith(compareBy({ it.second.start }, { it.first.staff != staff.index }, { it.second.end == null }))
            .map { it.second }

    /**
     * Gives every change its end, so that none overlap: a change stops at the next dynamic or at a
     * change the other way. Changes the same way that meet ("cresc. ... cresc. molto", or a word
     * then a hairpin) make a single one.
     */
    private fun resolve(changes: List<Change>, marks: List<Mark>): List<Change> {
        val out = ArrayList<Change>()
        for (c in changes) {
            val mark = marks.firstOrNull { it.start > c.start }?.start
            val bar = score.measureAt(c.start).index
            val end = c.end
                ?: mark?.takeIf { it <= barsAfter(bar, LONGEST_WORD) }
                ?: barsAfter(bar, USUAL_WORD)
            val stop = if (mark != null) min(end, mark) else end
            val last = out.lastOrNull()
            if (last != null && c.start < last.end!!) {
                if (c.sign == last.sign) {
                    out[out.size - 1] = Change(last.start, max(last.end, stop), c.sign)
                    continue
                }
                if (c.start == last.start) continue
                out[out.size - 1] = Change(last.start, c.start, last.sign)
            }
            if (stop > c.start) out += Change(c.start, stop, c.sign)
        }
        return out
    }

    /** The start of the bar [n] bars after bar [index], or the end of the score. */
    private fun barsAfter(index: Int, n: Int): Frac = score.measures.getOrNull(index + n)?.start ?: score.end

    companion object {
        /** Before any dynamic: mezzo forte. */
        const val DEFAULT = 78.0
        /** A change that leads to no written dynamic moves by about one dynamic. */
        private const val STEP = 14.0
        private const val SOFTEST = 25.0
        private const val LOUDEST = 124.0
        /** In bars: how far a word may reach for the next dynamic, and how long it lasts without one. */
        private const val LONGEST_WORD = 8
        private const val USUAL_WORD = 4

        /** Accents such as sf are not levels: they leave the dynamic as it was. */
        private fun levelOf(text: String): Double? = when (text.substringBefore(' ')) {
            "pppp" -> 25.0; "ppp" -> 32.0; "pp" -> 42.0; "p", "fp", "sfp" -> 54.0; "mp" -> 66.0; "mf" -> 78.0
            "f" -> 92.0; "ff" -> 106.0; "fff" -> 116.0; "ffff" -> 124.0
            "sfpp" -> 42.0
            else -> null
        }

        private val NOT = Regex("^\\W*(senza|sans|non|without|no)\\b")
        private val SOFTER = Regex("\\b(decresc|dim\\b|dimin)")

        /** +1 for words that mean getting louder, -1 softer, null for others. */
        internal fun signOf(words: String): Int? {
            val w = words.lowercase()
            // Words are often spread out under the music: "cres - cen - do".
            val joined = w.filter { it.isLetter() }
            return when {
                NOT.containsMatchIn(w) -> null
                SOFTER.containsMatchIn(w) || joined.startsWith("decresc") || joined.startsWith("dimin") -> -1
                "cresc" in joined -> 1
                else -> null
            }
        }
    }
}
