package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimelineTest {
    private val nav = Navigation(Fixtures.waltz)
    private val tl = Timeline(nav, 32, Timeline.DEFAULT_SCALE)

    @Test fun cellsAndMarks() {
        assertEquals(27, tl.cells.size)
        assertEquals(1, tl.pageCount)
        val marks = tl.cells.filterIsInstance<Timeline.Cell.Mark>()
        assertEquals(listOf(true, false, false, false, true, false, false, true), marks.map { it.thick })
        // The pickup bar shows only its last beat.
        assertEquals(Timeline.Cell.Slot(0, f(0), f(1)), tl.cells[1])
    }

    @Test fun dots() {
        val cells = tl.render(0, Layer.All, f(0))
        assertEquals(Timeline.THICK, cells[0].toInt() and 0xFF)
        assertEquals(dots(1, 7, 8), cells[1].toInt() and 0xFF)
        assertEquals(Timeline.THIN, cells[2].toInt() and 0xFF)
        // Bar 2, beat 1: eighths at 4 and 4.5 in the right hand, a chord at 4 in the left.
        val i = tl.cellIndexOf(f(4))
        assertEquals(dots(1, 4, 2), cells[i].toInt() and 0xFF)
        // The right hand alone loses the left hand's dot.
        assertEquals(dots(1, 4), tl.render(0, Layer.OneStaff(0), f(0))[i].toInt() and 0xFF)
        // Silence: bar 5, beat 2 is a hyphen in everything and in voice 2.
        val silent = tl.cellIndexOf(f(14))
        assertEquals(dots(3, 6), cells[silent].toInt() and 0xFF)
        assertEquals(dots(3, 6), tl.render(0, Layer.OneVoice("0:2", 0, 2), f(0))[silent].toInt() and 0xFF)
        // The pickup's left hand rests: a hyphen there too, under the cursor.
        assertEquals(dots(3, 6, 7, 8), tl.render(0, Layer.OneStaff(1), f(0))[1].toInt() and 0xFF)
        // A held note leaves its cell blank: bar 3, beat 3, the tied G5.
        assertEquals(0, tl.render(0, Layer.OneStaff(0), f(0))[tl.cellIndexOf(f(9))].toInt() and 0xFF)
        // Bar 2, beat 3 sounds throughout: no silence mark.
        assertEquals(0, (cells[tl.cellIndexOf(f(6))].toInt() and Timeline.SILENT_FIRST))
        // No cell is blank except where nothing starts inside a bar.
        assertTrue(cells.withIndex().filter { it.index < tl.cells.size && tl.cells[it.index] is Timeline.Cell.Mark }.all { it.value.toInt() != 0 })
    }

    @Test fun routingRoundTrip() {
        for (scale in 0 until Timeline.SCALES) for (width in listOf(8, 20, 32, 40)) {
            val t = Timeline(nav, width, scale)
            for (page in 0 until t.pageCount) {
                val cells = t.pageCells(page)
                assertTrue(cells.size <= width)
                if (page > 0 && cells.first() !is Timeline.Cell.Mark) {
                    assertTrue(t.pageCells(page - 1).size == width, "only a bar too long for the line is split")
                }
                for ((i, c) in cells.withIndex()) {
                    val target = t.routeTarget(page, i, Layer.All)!!
                    if (c is Timeline.Cell.Slot) {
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
