package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackTest {
    /** Two bars of piano: one whole note in each hand per bar, with the given directions in each bar. */
    private fun piano(bar1: String, bar2: String = ""): Score {
        fun dir(marks: String) = marks.split(" ").filter { it.isNotEmpty() }.joinToString("") {
            val (staff, dyn) = it.split(":")
            "<direction><direction-type><dynamics><$dyn/></dynamics></direction-type><staff>$staff</staff></direction>"
        }
        fun bar(n: Int, marks: String) = """<measure number="$n">
            ${if (n == 1) "<attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time><staves>2</staves></attributes>" else ""}
            ${dir(marks)}
            <note><pitch><step>C</step><octave>5</octave></pitch><duration>4</duration><voice>1</voice><type>whole</type><staff>1</staff></note>
            <backup><duration>4</duration></backup>
            <note><pitch><step>C</step><octave>3</octave></pitch><duration>4</duration><voice>5</voice><type>whole</type><staff>2</staff></note>
            </measure>"""
        val xml = """<score-partwise version="4.0"><part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
            <part id="P1">${bar(1, bar1)}${bar(2, bar2)}</part></score-partwise>"""
        return MusicXmlReader.read(xml.toByteArray())
    }

    /** Right and left hand velocities in each bar. */
    private fun velocities(s: Score): List<Pair<Int, Int>> =
        Playback(s).sounds(s.notes, Frac.ZERO, 1.0).groupBy { it.atMs }.toSortedMap().values.map { bar ->
            bar.single { it.midi == 72 }.velocity to bar.single { it.midi == 48 }.velocity
        }

    @Test fun aDynamicCountsForBothHands() {
        val (first, second) = velocities(piano("2:pp", "1:f"))
        assertEquals(first.first, first.second, "pp by the left hand")
        assertEquals(second.first, second.second, "f by the right hand")
        assertEquals(50, second.first - first.first)
    }

    @Test fun theDescriptionSaysTheDynamicHeard() {
        val s = piano("2:pp", "1:f")
        assertEquals("pp", s.dynamicAt(0, f(0)))
        assertEquals("f", s.dynamicAt(1, f(4)), "the pp no longer counts")
        assertEquals(null, piano("").dynamicAt(0, f(0)))
    }

    @Test fun handsMarkedTogetherEachFollowTheirOwn() {
        val (first, second) = velocities(piano("1:f 2:p"))
        assertEquals(38, first.first - first.second)
        assertEquals(first, second, "and it lasts")
    }

    /** One staff of quarter notes, 4/4. Each bar: directions by beat, such as "0:p 2:<" or "0:cresc.". */
    private fun line(vararg bars: String): Score {
        val xml = StringBuilder("""<score-partwise version="4.0"><part-list><score-part id="P1"><part-name>Flute</part-name></score-part></part-list><part id="P1">""")
        for ((i, b) in bars.withIndex()) {
            xml.append("""<measure number="${i + 1}">""")
            if (i == 0) xml.append("<attributes><divisions>2</divisions><time><beats>4</beats><beat-type>4</beat-type></time></attributes>")
            for (beat in 0..3) {
                for (d in b.split(" ").filter { it.startsWith("$beat:") }.map { it.drop(2) }) {
                    val type = when (d) {
                        "<" -> """<wedge type="crescendo"/>"""
                        ">" -> """<wedge type="diminuendo"/>"""
                        "|" -> """<wedge type="stop"/>"""
                        in listOf("p", "pp", "mf", "f", "sf") -> "<dynamics><$d/></dynamics>"
                        else -> "<words>$d</words>"
                    }
                    xml.append("<direction><direction-type>$type</direction-type></direction>")
                }
                xml.append("<note><pitch><step>C</step><octave>5</octave></pitch><duration>2</duration><voice>1</voice><type>quarter</type></note>")
            }
            xml.append("</measure>")
        }
        return MusicXmlReader.read(xml.append("</part></score-partwise>").toString().toByteArray())
    }

    /** The level on each beat, without the accents of the meter. */
    private fun levels(s: Score): List<Int> {
        val d = Dynamics(s)
        return s.notes.map { d.velocityAt(0, it.start).toInt() }
    }

    @Test fun aHairpinLeadsToTheNextDynamic() {
        assertEquals(listOf(54, 63, 73, 82, 92, 92, 92, 92), levels(line("0:p 0:<", "0:| 0:f")))
        assertEquals(listOf(92, 92, 92, 73, 54, 54, 54, 54), levels(line("0:f 2:>", "0:| 0:p")))
    }

    @Test fun hairpinsWithoutADynamicRiseAndFallBack() {
        assertEquals(listOf(54, 61, 68, 61, 54, 54, 54, 54), levels(line("0:p 0:< 2:| 2:>", "0:|")))
    }

    @Test fun wordsLastUntilTheNextDynamic() {
        assertEquals(listOf(54, 58, 63, 68, 73, 77, 82, 87, 92, 92, 92, 92), levels(line("0:p 0:cresc.", "0:cresc.", "0:f")))
        assertEquals(92, levels(line("0:f 0:dim.", "", "", "", "", "")).first())
        assertEquals(listOf(78, 78), levels(line("0:f 0:dim.", "", "", "", "", "")).takeLast(2), "or a few bars, by one step")
    }

    @Test fun accentsDoNotChangeTheLevel() {
        assertEquals(listOf(42, 42, 42, 42), levels(line("0:pp 2:sf")))
    }

    @Test fun wordsForLouderAndSofter() {
        for (w in listOf("cresc.", "cres    -    cen    -    do   poco a poco", "Crescendo", "poco cresc.")) assertEquals(1, Dynamics.signOf(w), w)
        for (w in listOf("(dim.)", "dim. molto", "di - mi - nu - en - do", "decresc.", "diminuendo")) assertEquals(-1, Dynamics.signOf(w), w)
        for (w in listOf("sempre", "senza cresc.", "dolce", "rit.")) assertEquals(null, Dynamics.signOf(w), w)
    }
}
