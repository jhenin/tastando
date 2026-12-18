package org.musictouch.core

/**
 * The Braille line as a map of time.
 *
 * Every cell is time, and each row has one meaning; the left column is the first half of the
 * cell's time, the right column the second half. Which dots mean what comes from
 * [LineConventions] (`braille-line.properties`); the defaults:
 * - Row 1: dot 1 where a bar starts; dots 1-4 where a section starts (start, repeat, double bar,
 *   rehearsal mark, new key or meter). Read along the top, it shows the bars at a glance.
 * - Row 2: a note starts, on any staff (the line maps time; the music itself is heard).
 * - Row 3: a note started earlier is still held, so a cell held throughout is the hyphen (dots
 *   3-6). A blank half is a rest: nothing sounds in what is heard.
 * - Row 4 (dots 7-8): the cursor.
 *
 * One full cell (dots 1 to 6) ends the score: no time cell can look like it, since a half shows
 * either a note starting or a note held, never both. Pages always start at a bar, so the cells never move under a
 * finger as the cursor moves within a page.
 *
 * At the overview scale ([BAR_SCALE]) each cell is a whole bar, its halves the halves of the bar;
 * only sections are marked on row 1, so that a long score fits on a few pages.
 */
class Timeline(
    private val nav: Navigation,
    val width: Int,
    val scale: Int,
    val dots: LineConventions = LineConventions.DEFAULT,
) {

    sealed interface Cell {
        /** Time from [start] to [end] in bar [measure]; [barStart] for a bar's first cell. */
        data class Slot(
            val measure: Int,
            val start: Frac,
            val end: Frac,
            val barStart: Boolean = false,
            val sectionStart: Boolean = false,
        ) : Cell {
            val half: Frac get() = start + (end - start) / 2
        }

        /** After the last bar. */
        data object End : Cell
    }

    private val score = nav.score
    private val sectionStarts = score.sectionStarts.toHashSet()

    /** Every cell of the score, then cut into pages of at most [width] cells. */
    val cells: List<Cell> = buildList {
        for (m in score.measures) {
            val section = m.index in sectionStarts
            if (scale == BAR_SCALE) {
                add(Cell.Slot(m.index, m.start, m.end, barStart = true, sectionStart = section))
                continue
            }
            val slot = slotLength(m)
            // Slots are aligned to the full bar, so a pickup bar shows only its last slots.
            val first = (m.offset / slot).floor()
            val last = -((-(m.offset + m.length) / slot).floor()) - 1 // ceiling, minus one
            var firstOfBar = true
            for (k in first..last) {
                val s = max(m.start, m.start - m.offset + slot * k.toInt())
                val e = min(m.end, m.start - m.offset + slot * (k.toInt() + 1))
                if (e > s) {
                    add(Cell.Slot(m.index, s, e, barStart = firstOfBar, sectionStart = firstOfBar && section))
                    firstOfBar = false
                }
            }
        }
        add(Cell.End)
    }

    /** Index in [cells] where each page starts: whole bars while they fit; a longer bar is split. */
    val pageStarts: List<Int> = run {
        require(width >= 4) { "The line is too short." }
        val starts = arrayListOf(0)
        var page = 0
        var a = 0
        while (a < cells.size) {
            // The bar starting at a: its cells, or the end cell alone.
            var b = a + 1
            while (b < cells.size && sameBar(cells[a], cells[b])) b++
            when {
                b - page <= width -> a = b
                a > page -> { page = a; starts += page }
                else -> { page += width; starts += page; a = page }
            }
        }
        starts
    }

    private fun sameBar(x: Cell, y: Cell) = x is Cell.Slot && y is Cell.Slot && x.measure == y.measure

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
        pageStarts.mapNotNull { i -> (cells[i] as? Cell.Slot)?.start }.distinct()
    }

    /** The dots of one page, with the cursor at [cursor]. */
    fun render(page: Int, layer: Layer, cursor: Frac): ByteArray {
        val out = ByteArray(width)
        val cursorCell = cellIndexOf(cursor)
        val notes = nav.score.notes.filter { !it.isRest && !it.grace && !it.continuation && layer.includes(it) }
        for ((i, cell) in pageCells(page).withIndex()) {
            var d = when (cell) {
                is Cell.End -> dots.end
                is Cell.Slot -> slotDots(cell, notes) or when {
                    cell.sectionStart -> dots.section
                    // In the overview every cell starts a bar: only sections are marked.
                    cell.barStart && scale != BAR_SCALE -> dots.bar
                    else -> 0
                }
            }
            if (pageStarts[page] + i == cursorCell) d = d or dots.cursor
            out[i] = d.toByte()
        }
        return out
    }

    private fun slotDots(slot: Cell.Slot, notes: List<Note>): Int {
        var d = 0
        val half = slot.half
        d = d or half(slot.start, half, notes, dots.noteFirst, dots.heldFirst)
        d = d or half(half, slot.end, notes, dots.noteSecond, dots.heldSecond)
        return d
    }

    /**
     * One half of a cell, from [from] to [to]: a note starts in it, or else a note started earlier
     * still sounds as it begins (held), or else nothing: a rest. Never both, so no time cell is
     * ever full like the end cell.
     */
    private fun half(from: Frac, to: Frac, notes: List<Note>, starts: Int, held: Int): Int = when {
        notes.any { it.start >= from && it.start < to } -> starts
        notes.any { it.start < from && it.soundEnd > from } -> held
        else -> 0
    }

    /** Where the routing key above [cellOnPage] takes the cursor, or null for no cell or the end cell. */
    fun routeTarget(page: Int, cellOnPage: Int, layer: Layer): Frac? {
        val cell = pageCells(page).getOrNull(cellOnPage) as? Cell.Slot ?: return null
        return nav.stops(Step.NOTE, layer).firstOrNull { it >= cell.start && it < cell.end } ?: cell.start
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

    }
}
