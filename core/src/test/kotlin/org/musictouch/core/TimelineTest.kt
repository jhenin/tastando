package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimelineTest {
    private val nav = Navigation(Fixtures.waltz)
    private val tl = Timeline(nav, 32, Timeline.DEFAULT_SCALE)

    @Test fun cellsAndMarks() {
        assertEquals(20, tl.cells.size, "19 beats, then the end cell: no cell for bar lines")
        assertEquals(1, tl.pageCount)
        assertEquals(Timeline.Cell.End, tl.cells.last())
        val slots = tl.cells.filterIsInstance<Timeline.Cell.Slot>()
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), slots.filter { it.barStart }.map { it.measure })
        assertEquals(listOf(0, 4), slots.filter { it.sectionStart }.map { it.measure })
        // The pickup bar shows only its last beat.
        assertEquals(Timeline.Cell.Slot(0, f(0), f(1), barStart = true, sectionStart = true), tl.cells[0])
    }

    @Test fun dots() {
        val cells = tl.render(0, Layer.All, f(0))
        fun at(i: Int) = cells[i].toInt() and 0xFF
        // The pickup: a section starts (the score), D5 starts then is held, the cursor is here.
        assertEquals(dots(1, 4, 2, 6, 7, 8), at(0))
        // Bar 1: a bar starts, B4 and G2 start, then are held.
        assertEquals(dots(1, 2, 6), at(1))
        // Bar 2, beat 1: a bar, and eighths at 4 and 4.5. One row for all staves.
        val i = tl.cellIndexOf(f(4))
        assertEquals(dots(1, 2, 5), at(i))
        assertEquals(dots(1, 2, 5), tl.render(0, Layer.OneStaff(0), f(0))[i].toInt() and 0xFF)
        // Bar 4, rehearsal A: a section.
        assertEquals(tl.dots.section, at(tl.cellIndexOf(f(10))) and tl.dots.section)
        // A rest is blank: bar 5, beat 2, in everything and in voice 2.
        val rest = tl.cellIndexOf(f(14))
        assertEquals(0, at(rest))
        assertEquals(0, tl.render(0, Layer.OneVoice("0:2", 0, 2), f(0))[rest].toInt() and 0xFF)
        // The pickup's left hand rests: only the section mark and the cursor.
        assertEquals(dots(1, 4, 7, 8), tl.render(0, Layer.OneStaff(1), f(0))[0].toInt() and 0xFF)
        // A note held through a whole cell is the hyphen: bar 3, beat 3, the tied G5.
        assertEquals(dots(3, 6), tl.render(0, Layer.OneStaff(0), f(0))[tl.cellIndexOf(f(9))].toInt() and 0xFF)
        // The end: one full cell, which no time cell ever is.
        assertEquals(tl.dots.end, at(tl.cells.size - 1))
        assertTrue((0 until tl.cells.size - 1).none { at(it) and 0x3F == tl.dots.end })
        assertEquals(0, at(tl.cells.size), "after the end, nothing")
    }

    @Test fun routingRoundTrip() {
        for (scale in 0 until Timeline.SCALES) for (width in listOf(8, 20, 32, 40)) {
            val t = Timeline(nav, width, scale)
            for (page in 0 until t.pageCount) {
                val cells = t.pageCells(page)
                assertTrue(cells.size <= width)
                if (page > 0 && (cells.first() as? Timeline.Cell.Slot)?.barStart != true && cells.first() != Timeline.Cell.End) {
                    assertTrue(t.pageCells(page - 1).size == width, "only a bar too long for the line is split")
                }
                for ((i, c) in cells.withIndex()) {
                    val target = t.routeTarget(page, i, Layer.All)
                    if (c is Timeline.Cell.End) assertEquals(null, target)
                    if (c is Timeline.Cell.Slot) {
                        target!!
                        assertEquals(t.pageStarts[page] + i, t.cellIndexOf(target), "scale $scale width $width cell $i")
                        assertEquals(page, t.pageOf(target))
                    }
                }
            }
            assertEquals(t.cells.size, (0 until t.pageCount).sumOf { t.pageCells(it).size })
        }
    }

    @Test fun compoundSlots() {
        val t = Timeline(Navigation(Fixtures.duet), 32, Timeline.DEFAULT_SCALE)
        val slots = t.cells.filterIsInstance<Timeline.Cell.Slot>().filter { it.measure == 0 }
        assertEquals(listOf(f(0) to f(3, 2), f(3, 2) to f(3)), slots.map { it.start to it.end })
    }
}
