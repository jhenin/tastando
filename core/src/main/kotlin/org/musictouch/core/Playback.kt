package org.musictouch.core

import kotlin.math.ceil
import kotlin.math.roundToInt

/** What to send to the synthesiser: see [Synth.play]. */
class Performance(val sounds: List<Sound>, val swells: List<Swell>)

/**
 * Turns notes into [Sound]s: tempo, ties, dynamics, accents, staccato and grace notes, with a
 * little phrasing: strong beats slightly louder, sung or slurred notes held to the next one,
 * and parts spread from left to right so that each voice is easier to follow.
 */
class Playback(private val score: Score) {

    private val dynamics = Dynamics(score)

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
     *
     * Instruments that sustain follow the dynamics while a note is held ([swells]).
     */
    fun perform(notes: List<Note>, from: Frac, speed: Double, to: Frac? = null, maxMs: Double? = null): Performance {
        val origin = score.millisAt(from, speed)
        val endMs = to?.let { score.millisAt(it, speed) - origin }
        val out = ArrayList<Sound>()
        val graces = notes.filter { it.grace && !it.isRest }.groupBy { it.voice to it.start }
        // Grace notes right at the start need room before their main note.
        val lead = (graces.filterKeys { it.second == from }.values.maxOfOrNull { it.size } ?: 0) * graceMs
        val levels = HashMap<Int, Double>() // of the notes that swell, by id
        val swells = swells(notes, from, to, levels) { score.millisAt(it, speed) - origin + lead }
        for (n in notes) {
            if (n.isRest || n.continuation || n.soundingMidi == null || n.grace) continue
            val startMs = score.millisAt(max(n.start, from), speed) - origin + lead
            var len = score.millisAt(n.soundEnd, speed) - score.millisAt(max(n.start, from), speed)
            len *= when {
                "staccato" in n.articulations || "staccatissimo" in n.articulations -> 0.5
                legato(n) -> 1.0
                else -> 0.95
            }
            if (maxMs != null) len = minOf(len, maxMs)
            if (endMs != null) len = minOf(len, endMs + lead - startMs)
            if (len <= 0) continue
            out += sound(n, startMs, len, levels[n.id])
        }
        for ((_, g) in graces) {
            val main = score.millisAt(g.first().start, speed) - origin + lead
            g.forEachIndexed { i, n ->
                val at = main - (g.size - i) * graceMs
                if (at >= 0) out += sound(n, at, graceMs)
            }
        }
        return Performance(out.sortedBy { it.atMs }, swells)
    }

    /**
     * How the sustaining parts change while their notes sound. The expression of a channel only
     * lowers its notes, and all of them together: so notes that overlap form a group, which starts
     * at the loudest level it will reach ([levels] gets it for each note), and the expression
     * brings it down to the level of each moment. Nothing is sent while the dynamics are steady.
     */
    private fun swells(notes: List<Note>, from: Frac, to: Frac?, levels: MutableMap<Int, Double>, msAt: (Frac) -> Double): List<Swell> {
        val out = ArrayList<Swell>()
        val held = notes.filter { !it.isRest && !it.continuation && !it.grace && it.soundingMidi != null && sustains(it.part) }
        for ((part, list) in held.groupBy { it.part }) {
            var sent = 127
            for (group in overlapping(list)) {
                val start = max(group.first().start, from)
                val end = group.maxOf { it.soundEnd }.let { if (to != null) min(it, to) else it }
                if (end <= start) continue
                val staff = group.first().staff
                val peak = dynamics.peakBetween(staff, start, end)
                for (n in group) {
                    // A staff with its own dynamic keeps its distance from the one that is followed.
                    val t = max(n.start, from)
                    levels[n.id] = peak * dynamics.velocityAt(n.staff, t) / dynamics.velocityAt(staff, t)
                }
                fun send(t: Frac, level: Double) {
                    val value = (127 * level / peak).roundToInt().coerceIn(0, 127)
                    if (value != sent) { out += Swell(msAt(t), channels[part], value); sent = value }
                }
                val turns = listOf(start) + dynamics.turnsBetween(staff, start, end) + end
                for ((a, b) in turns.zipWithNext()) {
                    val first = dynamics.velocityAt(staff, a)
                    val last = dynamics.levelJustBefore(staff, b)
                    val steps = if (first == last) 1 else ceil((msAt(b) - msAt(a)) / SWELL_MS).toInt().coerceAtLeast(1)
                    for (i in 0 until steps) send(a + (b - a) * Frac.of(i.toLong(), steps.toLong()), first + (last - first) * i / steps)
                }
            }
        }
        return out.sortedBy { it.atMs }
    }

    /** Groups of notes that sound together, directly or through others; in order. */
    private fun overlapping(notes: List<Note>): List<List<Note>> {
        val out = ArrayList<MutableList<Note>>()
        var end = Frac.ZERO
        for (n in notes.sortedBy { it.start }) {
            if (out.isEmpty() || n.start >= end) { out += mutableListOf(n); end = n.soundEnd }
            else { out.last() += n; end = max(end, n.soundEnd) }
        }
        return out
    }

    /** Organs, bowed strings, voices, brass, reeds and pipes: they can change while a note is held. */
    private fun sustains(part: Int): Boolean =
        !score.parts[part].percussion && score.parts[part].program.let { it in 16..23 || it in 40..44 || it in 48..54 || it in 56..79 }

    /** One after the other, low to high, each held to the end. */
    fun arpeggio(notes: List<Note>, gapMs: Double = 220.0, holdMs: Double = 900.0): Performance {
        val sorted = notes.filter { it.soundingMidi != null }.sortedBy { it.soundingMidi }
        val total = gapMs * sorted.size + holdMs
        return Performance(sorted.mapIndexed { i, n -> sound(n, i * gapMs, total - i * gapMs) }, emptyList())
    }

    /** [level]: when not the dynamic where the note starts. */
    private fun sound(n: Note, atMs: Double, durationMs: Double, level: Double? = null): Sound {
        val part = score.parts[n.part]
        var velocity = (level ?: dynamics.velocityAt(n.staff, n.start)).roundToInt() + metricAccent(n)
        if (n.articulations.any { it == "accent" || it == "strong-accent" }) velocity += 18
        if (n.grace) velocity -= 10
        return Sound(atMs, durationMs, n.soundingMidi!!, velocity.coerceIn(20, 127), channels[n.part], part.program, pans[n.part])
    }

    /** Parts from left to right in score order; a single part stays in the centre. */
    private val pans: List<Int> = score.parts.indices.map { i ->
        if (score.parts.size == 1) 64 else 24 + i * 80 / (score.parts.size - 1)
    }

    /** Louder on the first beat of a bar, a little on other beats, softer between beats. */
    private fun metricAccent(n: Note): Int {
        val m = score.measures[n.measure]
        val pos = n.start - m.start + m.offset
        return when {
            pos.isZero -> 8
            pos.mod(m.beatLength).isZero -> 2
            else -> -4
        }
    }

    /** Sung syllables, slurs and voice sounds are joined to the next note. */
    private fun legato(n: Note): Boolean =
        n.lyric != null || n.slurStart || score.parts[n.part].program in 52..54

    private companion object {
        /** Between two changes of expression in a swell: short enough to sound continuous. */
        const val SWELL_MS = 40.0
    }
}
