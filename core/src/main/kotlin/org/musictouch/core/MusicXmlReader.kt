package org.musictouch.core

import org.w3c.dom.Element
import org.w3c.dom.Node as DomNode
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

class MusicXmlException(message: String) : Exception(message)

/**
 * Reads MusicXML (score-partwise), plain or compressed (.mxl), into a [Score].
 * Uses only the DOM API, which Android has too. External entities and DTDs are never fetched.
 */
object MusicXmlReader {

    private const val MAX_ENTRY_BYTES = 64L * 1024 * 1024

    fun read(bytes: ByteArray): Score {
        val xml = if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) unzip(bytes) else bytes
        return parse(xml)
    }

    private fun unzip(bytes: ByteArray): ByteArray {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(65536)
                var total = 0L
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_ENTRY_BYTES) throw MusicXmlException("A file in the archive is too large.")
                    out.write(buf, 0, n)
                }
                entries[e.name] = out.toByteArray()
            }
        }
        val container = entries["META-INF/container.xml"]
        val root = container?.let { c ->
            val doc = document(c)
            (doc.getElementsByTagName("rootfile").item(0) as? Element)?.getAttribute("full-path")
        }
        val name = root?.takeIf { it in entries }
            ?: entries.keys.firstOrNull { !it.startsWith("META-INF") && (it.endsWith(".xml") || it.endsWith(".musicxml")) }
            ?: throw MusicXmlException("No MusicXML file in the archive.")
        return entries.getValue(name)
    }

    private fun document(bytes: ByteArray): org.w3c.dom.Document {
        val f = DocumentBuilderFactory.newInstance()
        // Each feature is tried on its own: Android's parser does not know all of them.
        fun feature(name: String, value: Boolean) = try { f.setFeature(name, value) } catch (_: Exception) { }
        feature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        feature("http://xml.org/sax/features/external-general-entities", false)
        feature("http://xml.org/sax/features/external-parameter-entities", false)
        feature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        f.isExpandEntityReferences = false
        f.isNamespaceAware = false
        f.isValidating = false
        val b = f.newDocumentBuilder()
        b.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        b.setErrorHandler(null)
        return try {
            b.parse(ByteArrayInputStream(bytes))
        } catch (e: org.xml.sax.SAXException) {
            throw MusicXmlException("This file is not valid XML: ${e.message}")
        }
    }

    // ---- reading one part ----

    private class RawNote(
        val rel: Frac, val dur: Frac, val staff: Int, val voice: String, val pitch: Pitch?, val unpitched: Boolean,
        val grace: Boolean, val tieStart: Boolean, val tieStop: Boolean, val type: String?, val dots: Int,
        val tuplet: Pair<Int, Int>?, val articulations: List<String>, val fingering: String?,
        val slurStart: Boolean, val slurStop: Boolean, val lyric: String?, val measureRest: Boolean,
    )

    private class RawDirection(val rel: Frac, val staff: Int, val kind: DirectionKind, val text: String)
    /** One end of a hairpin. [type]: crescendo, diminuendo or stop. */
    private class RawWedge(val rel: Frac, val staff: Int, val number: String, val type: String)
    private class RawTempo(val rel: Frac, val qpm: Double)

    private class RawMeasure(
        val number: String, val implicit: Boolean, val beats: Int, val beatType: Int, val fifths: Int, val mode: String?,
    ) {
        val notes = ArrayList<RawNote>()
        val directions = ArrayList<RawDirection>()
        val wedges = ArrayList<RawWedge>()
        val tempos = ArrayList<RawTempo>()
        var reach: Frac = Frac.ZERO
        var repeatStart = false
        var repeatEnd = false
        var repeatTimes: Int? = null
        var barlineEnd = Barline.NONE
        var endingStart: String? = null
        var rehearsal: String? = null
        var newSystem = false
        var newPage = false
    }

    private class RawPart(val measures: List<RawMeasure>, val staves: Int, val transpose: Int)

    private class PartInfo(val name: String, val program: Int, val percussion: Boolean)

    private fun parse(bytes: ByteArray): Score {
        val doc = document(bytes)
        val root = doc.documentElement
        when (root.tagName) {
            "score-partwise" -> Unit
            "score-timewise" -> throw MusicXmlException("This score is in the rare time-wise MusicXML form, which is not supported yet.")
            else -> throw MusicXmlException("This is not a MusicXML score.")
        }
        val warnings = ArrayList<String>()
        val credits = readCredits(root)
        val title = root.child("work")?.child("work-title")?.text()?.takeIf { it.isNotBlank() }
            ?: root.child("movement-title")?.text()?.takeIf { it.isNotBlank() }
            ?: credits.title
        val composer = root.child("identification")?.children("creator")?.firstOrNull { it.getAttribute("type") == "composer" }?.text()
            ?: credits.composer

        val infos = HashMap<String, PartInfo>()
        root.child("part-list")?.children("score-part")?.forEach { sp ->
            val name = sp.child("part-name")?.text()?.takeIf { it.isNotBlank() && it != "MusicXML Part" }
                ?: sp.child("part-abbreviation")?.text() ?: ""
            val midi = sp.child("midi-instrument")
            val program = midi?.child("midi-program")?.text()?.toIntOrNull()?.minus(1) ?: 0
            val percussion = midi?.child("midi-channel")?.text()?.toIntOrNull() == 10 || midi?.child("midi-unpitched") != null
            infos[sp.getAttribute("id")] = PartInfo(name, program.coerceIn(0, 127), percussion)
        }

        val partEls = root.children("part")
        if (partEls.isEmpty()) throw MusicXmlException("The score has no parts.")
        val raws = partEls.map { readPart(it, warnings) }
        val count = raws.maxOf { it.measures.size }
        if (count == 0) throw MusicXmlException("The score has no bars.")

        // Parts, staves.
        val parts = ArrayList<Part>()
        val staves = ArrayList<Staff>()
        val firstStaff = IntArray(raws.size)
        for ((i, el) in partEls.withIndex()) {
            val info = infos[el.getAttribute("id")] ?: PartInfo("", 0, false)
            parts += Part(i, info.name, info.program, raws[i].transpose, info.percussion)
            firstStaff[i] = staves.size
            for (s in 1..raws[i].staves) staves += Staff(staves.size, i, info.name, s, raws[i].staves)
        }

        // Bars: the first part gives meter, key and barlines; every part gives the length.
        val lead = raws[0].measures
        val measures = ArrayList<Measure>()
        var start = Frac.ZERO
        var page = 1
        var line = 1
        val hasLayout = lead.any { it.newSystem || it.newPage }
        for (i in 0 until count) {
            val m = lead.getOrNull(i) ?: raws.first { it.measures.size > i }.measures[i]
            val nominal = Frac.of(4 * m.beats, m.beatType)
            val filled = raws.mapNotNull { it.measures.getOrNull(i)?.reach }.maxOrNull() ?: Frac.ZERO
            val short = filled > Frac.ZERO && filled < nominal
            val pickup = short && (i == 0 || m.implicit)
            val length = when {
                filled.isZero -> nominal
                pickup || (short && i == count - 1) -> filled
                filled > nominal -> filled
                else -> nominal
            }
            if (i > 0) {
                if (m.newPage) { page++; line = 1 } else if (m.newSystem) line++
            }
            val prev = measures.lastOrNull()
            measures += Measure(
                index = i, number = m.number.ifBlank { "${i + 1}" }, start = start, length = length, nominal = nominal,
                beats = m.beats, beatType = m.beatType, keyFifths = m.fifths, keyMode = m.mode,
                offset = if (pickup) nominal - length else Frac.ZERO,
                repeatStart = m.repeatStart, repeatEnd = m.repeatEnd, repeatTimes = m.repeatTimes,
                barlineEnd = m.barlineEnd, endingStart = m.endingStart, rehearsal = m.rehearsal,
                page = if (hasLayout) page else null, line = if (hasLayout) line else null,
                timeChanged = prev != null && (prev.beats != m.beats || prev.beatType != m.beatType),
                keyChanged = prev != null && (prev.keyFifths != m.fifths || prev.keyMode != m.mode),
            )
            start += length
        }

        val notes = ArrayList<Note>()
        val directions = ArrayList<Direction>()
        val tempos = ArrayList<Tempo>()
        for ((p, raw) in raws.withIndex()) {
            val open = HashMap<String, Direction>() // hairpins begun in this part, by number
            for ((i, m) in raw.measures.withIndex()) {
                val base = measures[i].start
                for (n in m.notes) {
                    val staff = firstStaff[p] + (n.staff - 1).coerceIn(0, raw.staves - 1)
                    val sounding = n.pitch?.let { it.midi + raw.transpose }?.coerceIn(0, 127)
                    notes += Note(
                        id = notes.size, part = p, staff = staff, voice = "$p:${n.voice}", measure = i,
                        start = base + n.rel, duration = n.dur, pitch = n.pitch, unpitched = n.unpitched,
                        grace = n.grace, tieStart = n.tieStart, tieStop = n.tieStop, type = n.type, dots = n.dots,
                        tuplet = n.tuplet, articulations = n.articulations, fingering = n.fingering,
                        slurStart = n.slurStart, slurStop = n.slurStop, lyric = n.lyric,
                        wholeMeasureRest = n.measureRest, soundingMidi = sounding,
                    )
                }
                for (d in m.directions) {
                    directions += Direction(base + d.rel, firstStaff[p] + (d.staff - 1).coerceIn(0, raw.staves - 1), d.kind, d.text)
                }
                for (w in m.wedges) {
                    val at = base + w.rel
                    if (w.type == "crescendo" || w.type == "diminuendo") {
                        val staff = firstStaff[p] + (w.staff - 1).coerceIn(0, raw.staves - 1)
                        open[w.number] = Direction(at, staff, DirectionKind.HAIRPIN, w.type)
                    } else if (w.type == "stop") {
                        open.remove(w.number)?.takeIf { it.start < at }?.let { directions += it.copy(end = at) }
                    }
                }
                if (p == 0) for (t in m.tempos) tempos += Tempo(base + t.rel, t.qpm)
            }
        }
        if (parts.any { it.percussion }) warnings += "Percussion parts are played approximately."
        val cleanTempos = tempos.filter { it.quarterPerMinute in 10.0..1000.0 }
            .groupBy { it.start }.map { it.value.last() }.sortedBy { it.start }
        return Score(title, composer, parts, staves, measures, notes, directions.sortedBy { it.start }, cleanTempos, warnings)
    }

    private class Credits(val title: String?, val composer: String?)

    /**
     * The printed title page, where some files put the title only. Only credits typed "title" or
     * "composer" are trusted: untyped ones mix titles, composers and numbering in no fixed way.
     */
    private fun readCredits(root: Element): Credits {
        class Text(val type: String?, val text: String)
        val texts = root.children("credit").flatMap { c ->
            val type = c.child("credit-type")?.text()
            c.children("credit-words").mapNotNull { w ->
                val t = w.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (t.isEmpty()) null else Text(type, t)
            }
        }
        val title = texts.firstOrNull { it.type == "title" }?.text
        val composer = texts.firstOrNull { it.type == "composer" }?.text
        return Credits(title, composer)
    }

    private fun readPart(part: Element, warnings: MutableList<String>): RawPart {
        var divisions = 1
        var staves = 1
        var transpose = 0
        var beats = 4
        var beatType = 4
        var fifths = 0
        var mode: String? = null
        val measures = ArrayList<RawMeasure>()

        for (mEl in part.children("measure")) {
            // Attributes at the very start of the bar apply to the whole bar.
            mEl.children("attributes").firstOrNull()?.let { a ->
                a.child("divisions")?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { divisions = it }
                a.child("staves")?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { staves = it }
                a.child("key")?.let { k ->
                    k.child("fifths")?.text()?.toIntOrNull()?.let { fifths = it }
                    mode = k.child("mode")?.text()
                }
                a.child("time")?.let { t ->
                    val b = t.child("beats")?.text()?.split('+')?.mapNotNull { it.trim().toIntOrNull() }?.sum()
                    val bt = t.child("beat-type")?.text()?.toIntOrNull()
                    if (b != null && b > 0 && bt != null && bt > 0) { beats = b; beatType = bt }
                }
                a.child("transpose")?.let { tr ->
                    transpose = (tr.child("chromatic")?.text()?.toIntOrNull() ?: 0) +
                        12 * (tr.child("octave-change")?.text()?.toIntOrNull() ?: 0)
                }
            }
            val m = RawMeasure(mEl.getAttribute("number"), mEl.getAttribute("implicit") == "yes", beats, beatType, fifths, mode)
            var pos = Frac.ZERO
            var lastStart = Frac.ZERO
            fun quarters(el: Element?): Frac {
                val d = el?.text()?.trim()?.toDoubleOrNull() ?: return Frac.ZERO
                // Durations are integers in practice; a fractional one is rounded to 1/1000 of a division.
                return Frac.of((d * 1000).roundToInt().toLong(), 1000L * divisions)
            }

            for (el in mEl.childElements()) {
                when (el.tagName) {
                    "attributes" -> el.child("divisions")?.text()?.toIntOrNull()?.takeIf { it > 0 }?.let { divisions = it }
                    "note" -> {
                        if (el.child("cue") != null) continue
                        val grace = el.child("grace") != null
                        val chord = el.child("chord") != null
                        val dur = if (grace) Frac.ZERO else quarters(el.child("duration"))
                        val start = if (chord) lastStart else pos
                        if (!chord && !grace) { lastStart = pos; pos += dur } else if (!chord) lastStart = pos
                        if (pos > m.reach) m.reach = pos
                        m.notes += readNote(el, start, dur, grace)
                    }
                    "backup" -> pos = max(Frac.ZERO, pos - quarters(el.child("duration")))
                    "forward" -> { pos += quarters(el.child("duration")); if (pos > m.reach) m.reach = pos }
                    "direction" -> readDirection(el, pos, max(Frac.ZERO, pos + quarters(el.child("offset"))), m)
                    "sound" -> el.getAttribute("tempo").toDoubleOrNull()?.let { m.tempos += RawTempo(pos, it) }
                    "barline" -> readBarline(el, m)
                    "print" -> {
                        if (el.getAttribute("new-page") == "yes") m.newPage = true
                        if (el.getAttribute("new-system") == "yes") m.newSystem = true
                    }
                }
            }
            measures += m
        }
        if (staves > 4) warnings += "A part has $staves staves."
        return RawPart(measures, staves, transpose)
    }

    private fun readNote(el: Element, start: Frac, dur: Frac, grace: Boolean): RawNote {
        val rest = el.child("rest")
        val pitchEl = el.child("pitch")
        val unpitchedEl = el.child("unpitched")
        val pitch = when {
            pitchEl != null -> Pitch(
                pitchEl.child("step")?.text()?.firstOrNull()?.uppercaseChar() ?: 'C',
                pitchEl.child("alter")?.text()?.toDoubleOrNull()?.roundToInt() ?: 0,
                pitchEl.child("octave")?.text()?.toIntOrNull() ?: 4,
            )
            unpitchedEl != null -> Pitch(
                unpitchedEl.child("display-step")?.text()?.firstOrNull() ?: 'C', 0,
                unpitchedEl.child("display-octave")?.text()?.toIntOrNull() ?: 4,
            )
            else -> null
        }
        val ties = el.children("tie").map { it.getAttribute("type") }
        val notations = el.children("notations")
        val tied = notations.flatMap { it.children("tied") }.map { it.getAttribute("type") }
        val slurs = notations.flatMap { it.children("slur") }.map { it.getAttribute("type") }
        val articulations = notations.flatMap { n ->
            n.children("articulations").flatMap { it.childElements() }.map { it.tagName } +
                n.children("ornaments").flatMap { it.childElements() }.map { it.tagName }.filter { it != "accidental-mark" } +
                n.children("fermata").map { "fermata" } +
                n.children("arpeggiate").map { "arpeggiate" }
        }
        val fingering = notations.flatMap { it.children("technical") }.flatMap { it.children("fingering") }
            .mapNotNull { it.text() }.joinToString(" ").ifBlank { null }
        val tm = el.child("time-modification")
        val tuplet = tm?.let {
            val a = it.child("actual-notes")?.text()?.toIntOrNull()
            val n = it.child("normal-notes")?.text()?.toIntOrNull()
            if (a != null && n != null) a to n else null
        }
        return RawNote(
            rel = start, dur = dur,
            staff = el.child("staff")?.text()?.toIntOrNull() ?: 1,
            voice = el.child("voice")?.text()?.trim().orEmpty().ifEmpty { "1" },
            pitch = if (rest != null) null else pitch,
            unpitched = rest == null && unpitchedEl != null,
            grace = grace,
            tieStart = "start" in ties || "start" in tied,
            tieStop = "stop" in ties || "stop" in tied,
            type = el.child("type")?.text(),
            dots = el.children("dot").size,
            tuplet = tuplet,
            articulations = articulations,
            fingering = fingering,
            slurStart = "start" in slurs,
            slurStop = "stop" in slurs,
            lyric = el.children("lyric").firstOrNull()?.child("text")?.text(),
            measureRest = rest?.getAttribute("measure") == "yes",
        )
    }

    /**
     * [drawn]: [pos] moved by the direction's offset. Hairpins use it, because it is where they
     * really start and stop; files attach them to a nearby note.
     */
    private fun readDirection(el: Element, pos: Frac, drawn: Frac, m: RawMeasure) {
        val staff = el.child("staff")?.text()?.toIntOrNull() ?: 1
        for (dt in el.children("direction-type")) {
            dt.child("rehearsal")?.text()?.takeIf { it.isNotBlank() }?.let { if (m.rehearsal == null) m.rehearsal = it.trim() }
            dt.child("dynamics")?.let { d ->
                val text = d.childElements().joinToString(" ") { if (it.tagName == "other-dynamics") it.text().orEmpty() else it.tagName }
                if (text.isNotBlank()) m.directions += RawDirection(pos, staff, DirectionKind.DYNAMIC, text)
            }
            dt.children("wedge").forEach {
                m.wedges += RawWedge(drawn, staff, it.getAttribute("number").ifEmpty { "1" }, it.getAttribute("type"))
            }
            dt.children("words").mapNotNull { it.text()?.trim() }.filter { it.isNotEmpty() }.forEach {
                m.directions += RawDirection(pos, staff, DirectionKind.WORDS, it)
            }
            dt.child("metronome")?.let { met ->
                val unit = met.child("beat-unit")?.text()
                val perMinute = met.child("per-minute")?.text()?.trim()?.toDoubleOrNull()
                val quarters = when (unit) {
                    "whole" -> 4.0; "half" -> 2.0; "quarter" -> 1.0; "eighth" -> 0.5; "16th" -> 0.25; else -> null
                }
                if (quarters != null && perMinute != null) {
                    val dotted = if (met.child("beat-unit-dot") != null) 1.5 else 1.0
                    val qpm = perMinute * quarters * dotted
                    m.directions += RawDirection(pos, staff, DirectionKind.TEMPO, "$unit${if (dotted > 1) " dotted" else ""} = ${perMinute.toInt()}")
                    if (el.child("sound")?.hasAttribute("tempo") != true) m.tempos += RawTempo(pos, qpm)
                }
            }
        }
        el.child("sound")?.getAttribute("tempo")?.toDoubleOrNull()?.let { m.tempos += RawTempo(pos, it) }
    }

    private fun readBarline(el: Element, m: RawMeasure) {
        val location = el.getAttribute("location").ifEmpty { "right" }
        el.child("repeat")?.let { r ->
            if (r.getAttribute("direction") == "forward") m.repeatStart = true
            if (r.getAttribute("direction") == "backward") {
                m.repeatEnd = true
                m.repeatTimes = r.getAttribute("times").toIntOrNull()
            }
        }
        el.child("ending")?.let { e ->
            if (e.getAttribute("type") == "start") m.endingStart = e.getAttribute("number").replace(",", ", ").replace(Regex("\\s+"), " ")
        }
        if (location == "right") {
            when (el.child("bar-style")?.text()) {
                "light-light" -> m.barlineEnd = Barline.DOUBLE
                "light-heavy", "heavy-heavy" -> m.barlineEnd = Barline.FINAL
            }
        }
    }

    // ---- DOM helpers ----

    private fun Element.childElements(): List<Element> {
        val out = ArrayList<Element>()
        var n = firstChild
        while (n != null) {
            if (n.nodeType == DomNode.ELEMENT_NODE) out += n as Element
            n = n.nextSibling
        }
        return out
    }

    private fun Element.children(name: String) = childElements().filter { it.tagName == name }
    private fun Element.child(name: String) = childElements().firstOrNull { it.tagName == name }
    private fun Element.text(): String? = textContent?.trim()
}
