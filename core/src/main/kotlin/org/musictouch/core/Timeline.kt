package org.musictouch.core

/**
 * The Braille line as a map of time.
 *
 * Each bar is a mark cell (its bar line) followed by slot cells. Within a slot cell the left dot
 * column is the first half of the slot and the right column the second half. Row 1 shows where
 * notes start on the first staff, row 2 on any other staff. Row 3 marks silence in what is heard:
 * dot 3 for a silent first half, dot 6 for a silent second half, so a silent cell shows the hyphen
 * (dots 3-6) and a blank slot only means a note is still held. Row 4 (dots 7-8) is the cursor.
 * A thin mark (dots 1-2-3) is an ordinary bar line; a thick one (dots 1-6) starts a
 * section (start, repeat, double bar, rehearsal mark, new key or meter). One last thick mark ends
 * the score. Pages always start at a bar, so the cells never move under a finger as the cursor
 * moves within a page.
 *
 * At the overview scale ([BAR_SCALE]) each cell is a whole bar, its halves the halves of the bar,
 * and mark cells appear only where a section starts (thick) or a new printed line starts (thin),
 * so that a long score fits on a few pages.
 */
class Timeline(private val nav: Navigation, val width: Int, val scale: Int) {

    sealed interface Cell {
        /** The bar line before bar [measure]; [measure] = size for the final one. */
        data class Mark(val measure: Int, val thick: Boolean) : Cell

        data class Slot(val measure: Int, val start: Frac, val end: Frac) : Cell {
            val half: Frac get() = start + (end - start) / 2
        }
    }

    private val score = nav.score
    private val sectionStarts = score.sectionStarts.toHashSet()

    /** Every cell of the score, then cut into pages of at most [width] cells. */
    val cells: List<Cell> = buildList {
        if (scale == BAR_SCALE) {
            for (m in score.measures) {
                val prev = score.measures.getOrNull(m.index - 1)
                val section = m.index in sectionStarts
                val newLine = prev != null && m.line != null && (m.line != prev.line || m.page != prev.page)
                if (section || newLine) add(Cell.Mark(m.index, section))
                add(Cell.Slot(m.index, m.start, m.end))
            }
            add(Cell.Mark(score.measures.size, true))
            return@buildList
        }
        for (m in score.measures) {
            add(Cell.Mark(m.index, m.index in sectionStarts))
            val slot = slotLength(m)
            // Slots are aligned to the full bar, so a pickup bar shows only its last slots.
            val first = (m.offset / slot).floor()
            val last = -((-(m.offset + m.length) / slot).floor()) - 1 // ceiling, minus one
            for (k in first..last) {
                val s = max(m.start, m.start - m.offset + slot * k.toInt())
                val e = min(m.end, m.start - m.offset + slot * (k.toInt() + 1))
                if (e > s) add(Cell.Slot(m.index, s, e))
            }
        }
        add(Cell.Mark(score.measures.size, true))
    }

    /** Index in [cells] where each page starts. */
    val pageStarts: List<Int> = run {
        require(width >= 4) { "The line is too short." }
        val starts = ArrayList<Int>()
        var i = 0
        while (i < cells.size) {
            starts += i
            var j = i
            // Take whole bars while they fit.
            while (j < cells.size) {
                val barEnd = nextMark(j + 1)
                val includeFinal = barEnd == cells.size - 1 && barEnd + 1 - i <= width
                val end = if (includeFinal) barEnd + 1 else barEnd
                if (end - i <= width) j = end else break
                if (j >= cells.size) break
            }
            // A bar longer than the line is split.
            if (j == i) j = minOf(i + width, cells.size)
            i = j
        }
        starts
    }

    private fun nextMark(from: Int): Int {
        var k = from
        while (k < cells.size && cells[k] !is Cell.Mark) k++
        return k
    }

    val pageCount: Int get() = pageStarts.size

    fun pageCells(page: Int): List<Cell> {
        val from = pageStarts[page]
        val to = pageStarts.getOrNull(page + 1) ?: cells.size
        return cells.subList(from, to)
    }

    /** The page whose cells cover time [t]. */
    fun pageOf(t: Frac): Int {
        val idx = cellIndexOf(t)
        return pageStarts.indexOfLast { it <= idx }
    }

    /** The slot cell that contains [t]. */
    fun cellIndexOf(t: Frac): Int {
        val i = cells.indexOfLast { it is Cell.Slot && it.start <= t }
        return if (i < 0) 0 else i
    }

    fun slotLength(m: Measure): Frac = m.beatLength * beatsPerCell(m, scale)!!

    /** The start time of each page, for stepping page by page. */
    val pageStartTimes: List<Frac> by lazy {
        pageStarts.mapNotNull { i ->
            when (val c = cells[i]) {
                is Cell.Mark -> score.measures.getOrNull(c.measure)?.start
                is Cell.Slot -> c.start
            }
        }.distinct()
    }

    /** The dots of one page, with the cursor at [cursor]. */
    fun render(page: Int, layer: Layer, cursor: Frac): ByteArray {
        val out = ByteArray(width)
        val cursorCell = cellIndexOf(cursor)
        val notes = nav.score.notes.filter { !it.isRest && !it.grace && !it.continuation && layer.includes(it) }
        for ((i, cell) in pageCells(page).withIndex()) {
            var d = when (cell) {
                is Cell.Mark -> if (cell.thick) THICK else THIN
                is Cell.Slot -> slotDots(cell, notes)
            }
            if (pageStarts[page] + i == cursorCell) d = d or CURSOR
            out[i] = d.toByte()
        }
        return out
    }

    private fun slotDots(slot: Cell.Slot, notes: List<Note>): Int {
        var d = 0
        val half = slot.half
        for (n in notes) {
            if (n.start < slot.start || n.start >= slot.end) continue
            val row = minOf(n.staff, 1)
            val left = n.start < half
            d = d or (1 shl (row + if (left) 0 else 3))
        }
        // Row 3: a half where nothing sounds. A half that starts a note is never silent, so a
        // slot can never look like a bar mark (dots 1-2-3 or 1-6).
        if (notes.none { it.start < half && it.soundEnd > slot.start }) d = d or SILENT_FIRST
        if (notes.none { it.start < slot.end && it.soundEnd > half }) d = d or SILENT_SECOND
        return d
    }

    /** Where the routing key above [cellOnPage] takes the cursor, or null for no cell. */
    fun routeTarget(page: Int, cellOnPage: Int, layer: Layer): Frac? {
        val cell = pageCells(page).getOrNull(cellOnPage) ?: return null
        return when (cell) {
            is Cell.Mark -> score.measures.getOrNull(cell.measure)?.start ?: score.measures.last().start
            is Cell.Slot -> nav.stops(Step.NOTE, layer).firstOrNull { it >= cell.start && it < cell.end } ?: cell.start
        }
    }

    /** Index on the page of the cell holding the cursor, if it is on [page]. */
    fun cursorCellOnPage(page: Int, cursor: Frac): Int? {
        val i = cellIndexOf(cursor) - pageStarts[page]
        return if (i in 0 until pageCells(page).size) i else null
    }

    companion object {
        /** Slot length as a fraction of a beat, from wide to narrow, after the bar-per-cell overview. */
        private val SIMPLE = listOf(Frac.of(2), Frac.ONE, Frac.of(1, 2), Frac.of(1, 4))
        private val COMPOUND = listOf(Frac.of(2), Frac.ONE, Frac.of(1, 3), Frac.of(1, 6))
        const val BAR_SCALE = 0
        const val SCALES = 5
        const val DEFAULT_SCALE = 2

        /** How many beats of [m] one cell covers at [scale], or null for a whole bar. */
        fun beatsPerCell(m: Measure, scale: Int): Frac? {
            if (scale == BAR_SCALE) return null
            val factors = if (m.compound) COMPOUND else SIMPLE
            return factors[(scale - 1).coerceIn(factors.indices)]
        }

        val THIN = dots(1, 2, 3)
        val THICK = dots(1, 2, 3, 4, 5, 6)
        val CURSOR = dots(7, 8)
        val SILENT_FIRST = dots(3)
        val SILENT_SECOND = dots(6)
    }
}
