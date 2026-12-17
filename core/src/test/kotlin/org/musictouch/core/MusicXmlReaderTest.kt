package org.musictouch.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicXmlReaderTest {
    private val w = Fixtures.waltz
    private fun at(t: Frac, staff: Int) = w.notes.filter { it.start == t && it.staff == staff }

    @Test fun barsAndPickup() {
        assertEquals("Little Waltz", w.title)
        assertEquals(7, w.measures.size)
        val pickup = w.measures[0]
        assertEquals(f(1), pickup.length)
        assertEquals(f(2), pickup.offset)
        assertEquals(listOf(0, 1, 4, 7, 10, 13, 16).map { f(it) }, w.measures.map { it.start })
        assertEquals(f(19), w.end)
        assertEquals(2, w.staves.size)
        assertEquals(120.0, w.tempoAt(f(5)))
    }

    @Test fun tupletsTiesChordsVoicesGraces() {
        val triplet = w.notes.filter { it.measure == 3 && it.staff == 0 && it.tuplet != null }
        assertEquals(listOf(f(7), f(22, 3), f(23, 3)), triplet.map { it.start })
        assertEquals(3 to 2, triplet[0].tuplet)

        val tied = at(f(8), 0).single()
        assertEquals(f(10), tied.soundEnd)
        assertTrue(at(f(9), 0).single().continuation)

        assertEquals(listOf(60, 57, 54, 50), at(f(4), 1).filter { !it.isRest }.map { it.soundingMidi })
        assertEquals(setOf("0:1", "0:2"), at(f(10), 0).map { it.voice }.toSet())

        val grace = at(f(13), 0).first()
        assertTrue(grace.grace)
        assertEquals(Pitch('C', 1, 5), grace.pitch)
        val main = at(f(13), 0).first { !it.grace }
        assertEquals("3", main.fingering)
        assertTrue("accent" in main.articulations)
        assertTrue("staccato" in at(f(4), 0).single().articulations)
        assertTrue(at(f(1), 0).single().slurStart)
    }

    @Test fun structureAndLayout() {
        assertTrue(w.measures[3].repeatEnd)
        assertEquals("A", w.measures[4].rehearsal)
        assertEquals(Barline.FINAL, w.measures[6].barlineEnd)
        assertEquals(listOf(0, 4), w.sectionStarts)
        assertEquals(1 to 1, w.measures[0].page to w.measures[0].line)
        assertEquals(1 to 2, w.measures[4].page to w.measures[4].line)
        assertEquals(listOf("p", "f"), w.directions.filter { it.kind == DirectionKind.DYNAMIC }.map { it.text })
    }

    @Test fun compoundMeterTranspositionEndings() {
        val d = Fixtures.duet
        assertEquals(2, d.parts.size)
        assertTrue(d.measures[0].compound)
        assertEquals(f(3, 2), d.measures[0].beatLength)
        assertEquals(90.0, d.tempoAt(Frac.ZERO))
        val clarinet = d.notes.first { it.part == 1 }
        assertEquals(74, clarinet.pitch!!.midi)
        assertEquals(72, clarinet.soundingMidi)
        assertEquals("1", d.measures[2].endingStart)
        assertEquals("2", d.measures[3].endingStart)
        assertTrue(d.measures[4].keyChanged)
        assertEquals(listOf(0, 3, 4), d.sectionStarts)
        assertNull(d.measures[0].page)
    }

    @Test fun compressedMxl() {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            z.putNextEntry(ZipEntry("META-INF/container.xml"))
            z.write("""<container><rootfiles><rootfile full-path="score/waltz.xml"/></rootfiles></container>""".toByteArray())
            z.putNextEntry(ZipEntry("score/waltz.xml"))
            z.write(Fixtures.bytes("little-waltz.musicxml"))
        }
        val s = MusicXmlReader.read(zip.toByteArray())
        assertEquals(w.notes.size, s.notes.size)
    }

    @Test fun refusesWhatItCannotRead() {
        assertFailsWith<MusicXmlException> { MusicXmlReader.read("<score-timewise/>".toByteArray()) }
        assertFailsWith<MusicXmlException> { MusicXmlReader.read("<html/>".toByteArray()) }
        assertFailsWith<MusicXmlException> { MusicXmlReader.read("not xml".toByteArray()) }
    }

    @Test fun neverReadsExternalEntities() {
        val secret = File.createTempFile("secret", ".txt").apply { writeText("SECRET-CONTENT"); deleteOnExit() }
        val xml = """<?xml version="1.0"?>
            <!DOCTYPE score-partwise [ <!ENTITY x SYSTEM "${secret.toURI()}"> ]>
            <score-partwise><movement-title>&x;</movement-title><part-list/><part id="P1"><measure number="1">
            <attributes><divisions>1</divisions></attributes><note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration></note>
            </measure></part></score-partwise>"""
        val title = try { MusicXmlReader.read(xml.toByteArray()).title } catch (e: MusicXmlException) { null }
        assertFalse(title.orEmpty().contains("SECRET"))
    }
}
