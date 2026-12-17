package org.musictouch.core

/** Turns notes into [Sound]s: tempo, ties, dynamics, accents, staccato and grace notes. */
class Playback(private val score: Score) {

    /** Grace notes are played this long each, just before their main note. */
    private val graceMs = 70.0

    /** Channel 9 is percussion in General MIDI: other parts skip it. */
    private val channels: List<Int> = score.parts.map { p ->
        if (p.percussion) 9 else (p.index % 15).let { if (it >= 9) it + 1 else it }
    }

    /**
     * Sounds for [notes] heard from [from] on, timed from [from] at [speed]. Notes that began
     * earlier are cut to start at [from]. Sounds stop at [to] if given; their length can also
     * be capped to [maxMs].
     */
    fun sounds(notes: List<Note>, from: Frac, speed: Double, to: Frac? = null, maxMs: Double? = null): List<Sound> {
        val origin = score.millisAt(from, speed)
        val endMs = to?.let { score.millisAt(it, speed) - origin }
        val out = ArrayList<Sound>()
        val graces = notes.filter { it.grace && !it.isRest }.groupBy { it.voice to it.start }
        // Grace notes right at the start need room before their main note.
        val lead = (graces.filterKeys { it.second == from }.values.maxOfOrNull { it.size } ?: 0) * graceMs
        for (n in notes) {
            if (n.isRest || n.continuation || n.soundingMidi == null || n.grace) continue
            val startMs = score.millisAt(max(n.start, from), speed) - origin + lead
            var len = score.millisAt(n.soundEnd, speed) - score.millisAt(max(n.start, from), speed)
            if ("staccato" in n.articulations || "staccatissimo" in n.articulations) len *= 0.5
            else len *= 0.95
            if (maxMs != null) len = minOf(len, maxMs)
            if (endMs != null) len = minOf(len, endMs + lead - startMs)
            if (len <= 0) continue
            out += sound(n, startMs, len)
        }
        for ((_, g) in graces) {
            val main = score.millisAt(g.first().start, speed) - origin + lead
            g.forEachIndexed { i, n ->
                val at = main - (g.size - i) * graceMs
                if (at >= 0) out += sound(n, at, graceMs)
            }
        }
        return out.sortedBy { it.atMs }
    }

    /** One after the other, low to high, each held to the end. */
    fun arpeggio(notes: List<Note>, gapMs: Double = 220.0, holdMs: Double = 900.0): List<Sound> {
        val sorted = notes.filter { it.soundingMidi != null }.sortedBy { it.soundingMidi }
        val total = gapMs * sorted.size + holdMs
        return sorted.mapIndexed { i, n -> sound(n, i * gapMs, total - i * gapMs) }
    }

    private fun sound(n: Note, atMs: Double, durationMs: Double): Sound {
        val part = score.parts[n.part]
        var velocity = velocityAt(n.staff, n.start)
        if (n.articulations.any { it == "accent" || it == "strong-accent" }) velocity += 18
        if (n.grace) velocity -= 10
        return Sound(atMs, durationMs, n.soundingMidi!!, velocity.coerceIn(20, 127), channels[n.part], part.program)
    }

    private fun velocityAt(staff: Int, t: Frac): Int {
        val text = score.directions.lastOrNull { it.kind == DirectionKind.DYNAMIC && it.staff == staff && it.start <= t }?.text
        return when (text?.substringBefore(' ')) {
            "pppp" -> 25; "ppp" -> 32; "pp" -> 42; "p" -> 54; "mp" -> 66; "mf" -> 78
            "f" -> 92; "ff" -> 106; "fff" -> 116; "ffff" -> 124
            else -> 78
        }
    }
}
