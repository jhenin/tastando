package org.musictouch.core

/** Puts what is at the cursor into words: first the essentials, then the details. */
class Describer(private val nav: Navigation, private val words: Words) {
    private val score = nav.score

    fun position(t: Frac): String {
        if (t >= score.end) return words.endOfScore()
        val m = score.measureAt(t)
        val parts = ArrayList<String>()
        parts += if (m.offset > Frac.ZERO && m.index == 0) words.pickup() else words.bar(m.number)
        val pos = t - m.start + m.offset
        val beats = pos / m.beatLength
        if (!pos.isZero || m.offset > Frac.ZERO) parts += words.beat(beats.floor() + 1, beats - Frac.of(beats.floor()))
        return parts.joinToString(", ")
    }

    /** The bar a bar line begins, by its number alone ("bar 12"), or the end of the score. */
    fun barNumber(measure: Int): String {
        val m = score.measures.getOrNull(measure) ?: return words.endOfScore()
        return if (m.offset > Frac.ZERO && m.index == 0) words.pickup() else words.bar(m.number)
    }

    /** First level: where, and what starts or sounds there. [focus] is a single note, if chosen. */
    fun brief(t: Frac, layer: Layer, focus: Note?): String {
        val out = ArrayList<String>()
        out += position(t)
        if (focus != null) {
            out += (if (score.staves.size > 1) words.staffName(score, focus.staff) + ": " else "") + noteText(focus)
            return words.join(out)
        }
        val starting = nav.startingAt(layer, t)
        val sounding = nav.soundingAt(layer, t)
        val staves = (starting.map { it.staff } + sounding.map { it.staff }).distinct().sorted()
        if (staves.isEmpty()) out += words.silence()
        for (s in staves) {
            val here = starting.filter { it.staff == s }
            val text = staffContent(here, sounding.filter { it.staff == s && it.start < t })
            if (text.isNotEmpty()) out += staffPrefix(layer, s) + text
        }
        return words.join(out)
    }

    /** Names where the content is: the selection itself, or each staff when everything is heard. */
    private fun staffPrefix(layer: Layer, staff: Int): String = when {
        layer is Layer.OneStaff || layer is Layer.OneVoice -> words.layer(score, layer) + ": "
        score.staves.size > 1 -> words.staffName(score, staff) + ": "
        else -> ""
    }

    private fun staffContent(starting: List<Note>, held: List<Note>): String {
        val parts = ArrayList<String>()
        val graces = starting.filter { it.grace && !it.isRest }
        if (graces.isNotEmpty()) parts += words.grace(graces.map { pitchText(it) })
        val notes = starting.filter { !it.grace && !it.isRest }.sortedByDescending { it.soundingMidi }
        val rests = starting.filter { it.isRest }
        // Notes of the same voice and length form a chord; different lengths are said one by one.
        val groups = notes.groupBy { it.voice to it.duration }
        for ((_, g) in groups) {
            parts += if (g.size == 1) noteText(g[0]) else words.chord(g.map { pitchText(it) }, words.length(g[0]))
        }
        if (notes.isEmpty() && held.isEmpty()) rests.firstOrNull()?.let { parts += words.rest(it) }
        if (held.isNotEmpty()) parts += words.holding(held.sortedByDescending { it.soundingMidi }.map { pitchText(it) })
        return parts.joinToString(", ")
    }

    private fun pitchText(n: Note) = if (n.unpitched) words.percussion() else words.pitch(n.pitch!!)
    private fun noteText(n: Note) = if (n.unpitched) words.percussion() + ", " + words.length(n) else words.note(n)

    /** Second level: everything else known at this point. */
    fun details(t: Frac, layer: Layer, focus: Note?): String {
        val out = ArrayList<String>()
        val m = score.measureAt(t)
        val atBarStart = t == m.start
        val starting = (focus?.let { listOf(it) } ?: nav.startingAt(layer, t)).filter { !it.isRest }

        // Marks on the notes.
        for (n in starting) {
            n.articulations.forEach { out += words.articulation(it) }
            if (n.slurStart) out += words.slurStart()
            if (n.slurStop) out += words.slurEnd()
            n.fingering?.let { out += words.fingering(it) }
        }
        // All the syllables sung here, top voice first, in one phrase.
        starting.sortedBy { it.staff }.mapNotNull { it.lyric }.takeIf { it.isNotEmpty() }?.let { out += words.lyrics(it) }

        // Harmony.
        chordName(nav.soundingAt(layer, t))?.let { out += it }

        // Directions in force.
        val staves = when (layer) {
            Layer.All -> score.staves.map { it.index }
            is Layer.OneStaff -> listOf(layer.staff)
            is Layer.OneVoice -> listOf(layer.staff)
        }
        score.directions.filter { it.start == t && it.kind == DirectionKind.WORDS && it.staff in staves }
            .forEach { out += it.text }
        val dynamics = staves.mapNotNull { s ->
            score.directions.lastOrNull { it.kind == DirectionKind.DYNAMIC && it.staff == s && it.start <= t }?.text
        }.distinct()
        if (dynamics.isNotEmpty()) out += words.dynamic(dynamics.joinToString(", "))

        // The bar.
        if (atBarStart) {
            m.rehearsal?.let { out += words.rehearsal(it) }
            m.endingStart?.let { out += words.ending(it) }
            if (m.repeatStart) out += words.repeatStart()
        }
        if (m.repeatEnd) out += words.repeatEnd(m.repeatTimes)
        out += words.key(m.keyFifths, m.keyMode)
        out += words.time(m.beats, m.beatType)
        score.directions.lastOrNull { it.kind == DirectionKind.TEMPO && it.start <= t }?.let { out += words.tempo(it.text) }
        return words.join(out)
    }

    /** Names a triad or seventh chord from the sounding notes, or null if it is none of those. */
    fun chordName(notes: List<Note>): String? {
        val pitched = notes.filter { it.pitch != null && !it.unpitched && it.soundingMidi != null }
        if (pitched.isEmpty()) return null
        val classes = pitched.map { it.soundingMidi!! % 12 }.toSet()
        if (classes.size < 3) return null
        val bass = pitched.minBy { it.soundingMidi!! }.soundingMidi!! % 12
        val candidates = classes.sortedBy { if (it == bass) 0 else 1 }
        for (root in candidates) {
            val set = classes.map { (it - root + 12) % 12 }.toSet()
            val quality = QUALITIES.entries.firstOrNull { it.value == set }?.key ?: continue
            val rootNote = pitched.first { it.soundingMidi!! % 12 == root }.pitch!!
            val interval = (bass - root + 12) % 12
            val inversion = when (interval) {
                0 -> 0
                3, 4 -> 1
                6, 7, 8 -> 2
                else -> 3
            }
            return words.chordName(words.noteName(rootNote.step, rootNote.alter), words.quality(quality), inversion)
        }
        return null
    }

    companion object {
        private val QUALITIES = linkedMapOf(
            "major" to setOf(0, 4, 7),
            "minor" to setOf(0, 3, 7),
            "diminished" to setOf(0, 3, 6),
            "augmented" to setOf(0, 4, 8),
            "dominant seventh" to setOf(0, 4, 7, 10),
            "major seventh" to setOf(0, 4, 7, 11),
            "minor seventh" to setOf(0, 3, 7, 10),
            "half diminished seventh" to setOf(0, 3, 6, 10),
            "diminished seventh" to setOf(0, 3, 6, 9),
            "suspended fourth" to setOf(0, 5, 7),
        )
    }
}
