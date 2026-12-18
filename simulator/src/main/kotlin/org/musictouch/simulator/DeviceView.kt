package org.musictouch.simulator

import org.musictouch.core.BrailleLine
import org.musictouch.core.DeviceKey
import org.musictouch.core.Explorer
import org.musictouch.core.Layer
import org.musictouch.core.LineConventions
import org.musictouch.core.MediaButton
import org.musictouch.core.Note
import org.musictouch.core.Side
import org.musictouch.core.Timeline
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent

/**
 * The BrailleSense seen from above: Braille keyboard, the line with its routing keys and the
 * scroll keys at each end, then the front edge unfolded below it with the media buttons.
 * Under the cells, how a Braille reader would read them as text ([reader]). Under it all, the
 * developer's piano roll, drawn in the same columns as the cells.
 */
class DeviceView(cells: Int, private val input: ChordInput) : JComponent() {

    var explorer: Explorer? = null
    var showDots = true; set(v) { field = v; repaint() }
    var showRoll = true; set(v) { field = v; revalidate(); repaint() }

    /** How many cells the simulated line has. */
    var cells: Int = cells
        set(v) { field = v; dots = ByteArray(v); revalidate(); repaint() }

    private var dots = ByteArray(cells)

    /** Reads the cells as standard Braille text, if liblouis is there. */
    var reader: BrailleReader? = null; set(v) { field = v; readLine() }
    var showReading = true; set(v) { field = v; repaint() }
    private var reading: List<String>? = null

    /** The simulated line, as the core sees it. */
    val line: BrailleLine = object : BrailleLine {
        override val width: Int get() = this@DeviceView.cells
        override fun show(cells: ByteArray) {
            dots = cells.copyOf(this@DeviceView.cells)
            readLine()
            repaint()
        }
    }

    /** Asks the reader for the current cells; the answer is drawn when it comes, if still current. */
    private fun readLine() {
        val r = reader ?: return
        val shown = dots
        r.readLater(IntArray(shown.size) { shown[it].toInt() and 0xFF }) { text ->
            javax.swing.SwingUtilities.invokeLater { if (dots === shown) { reading = text; repaint() } }
        }
    }

    /** Reads the current cells now, waiting: for drawing without a window. */
    fun readNow() {
        reading = reader?.read(IntArray(dots.size) { dots[it].toInt() and 0xFF })
    }

    private class Shape(val rect: Rectangle, val key: SimKey, val label: String, val round: Boolean = false)

    // ---- geometry ----
    private val cellW = 26
    private val cellGap = 4
    private val margin = 24
    private val endW = 90
    private val lineX get() = margin + endW
    private val lineW get() = cells * (cellW + cellGap)
    private val bodyW get() = lineW + 2 * endW
    private val kbY = margin + 16
    private val lineY = kbY + 120
    private val frontY = lineY + 120
    private val rollY = frontY + 116
    private val rollH = 220

    fun cellX(i: Int) = lineX + i * (cellW + cellGap)

    private fun shapes(): List<Shape> = buildList {
        // Braille keyboard: dots 3 2 1 for the left hand, 4 5 6 for the right, space below.
        val keyW = 54
        val center = margin + bodyW / 2
        listOf(3, 2, 1).forEachIndexed { i, d -> add(Shape(Rectangle(center - 40 - (3 - i) * (keyW + 8), kbY, keyW, 34), SimKey.Dot(d), "dot $d")) }
        listOf(4, 5, 6).forEachIndexed { i, d -> add(Shape(Rectangle(center + 40 + i * (keyW + 8), kbY, keyW, 34), SimKey.Dot(d), "dot $d")) }
        add(Shape(Rectangle(center - 110, kbY + 46, 220, 30), SimKey.Space, "space"))
        add(Shape(Rectangle(center + 40 + 3 * (keyW + 8) + 16, kbY, 70, 34), SimKey.Direct(DeviceKey.Enter()), "Enter"))
        // Routing keys.
        for (i in 0 until cells) add(Shape(Rectangle(cellX(i), lineY, cellW, 12), SimKey.Direct(DeviceKey.Route(i)), ""))
        // Scroll keys, two at each end.
        val sy = lineY + 18
        add(Shape(Rectangle(lineX - 70, sy - 4, 54, 32), SimKey.Direct(DeviceKey.Scroll(Side.LEFT, true)), "up"))
        add(Shape(Rectangle(lineX - 70, sy + 32, 54, 32), SimKey.Direct(DeviceKey.Scroll(Side.LEFT, false)), "down"))
        add(Shape(Rectangle(lineX + lineW + 12, sy - 4, 54, 32), SimKey.Direct(DeviceKey.Scroll(Side.RIGHT, true)), "up"))
        add(Shape(Rectangle(lineX + lineW + 12, sy + 32, 54, 32), SimKey.Direct(DeviceKey.Scroll(Side.RIGHT, false)), "down"))
        // Media buttons on the front edge.
        val names = mapOf(MediaButton.BACK to "back", MediaButton.RECORD to "record", MediaButton.STOP to "stop", MediaButton.PLAY to "play", MediaButton.FORWARD to "forward")
        MediaButton.entries.forEachIndexed { i, b ->
            add(Shape(Rectangle(center - 150 + i * 66, frontY + 22, 40, 40), SimKey.Direct(DeviceKey.Media(b)), names.getValue(b), round = true))
        }
    }

    override fun getPreferredSize() = Dimension(bodyW + 2 * margin, (if (showRoll) rollY + rollH else frontY + 100) + margin)

    init {
        isFocusable = true
        val mouse = object : MouseAdapter() {
            private var down: SimKey? = null
            override fun mousePressed(e: MouseEvent) {
                requestFocusInWindow()
                val hit = shapes().firstOrNull { it.rect.contains(e.point) }?.key ?: return
                if (hit !is SimKey.Direct) return // Braille chords come from the keyboard
                down = hit
                input.press(hit)
                repaint()
            }
            override fun mouseReleased(e: MouseEvent) {
                down?.let { input.release(it) }
                down = null
                repaint()
            }
        }
        addMouseListener(mouse)
        toolTipText = ""
    }

    override fun getToolTipText(e: MouseEvent): String? {
        val s = shapes().firstOrNull { it.rect.contains(e.point) } ?: return null
        return when (s.key) {
            is SimKey.Direct -> if ((s.key.key as? DeviceKey.Route) != null) "Routing key ${(s.key.key as DeviceKey.Route).cell + 1}" else null
            else -> "Use the keyboard for Braille chords"
        }
    }

    // ---- painting ----

    override fun paintComponent(g0: Graphics) {
        val g = g0 as Graphics2D
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color(0xF4F4F2)
        g.fillRect(0, 0, getWidth(), getHeight())

        // Body and front edge.
        g.color = Color(0x2E3134)
        g.fill(RoundRectangle2D.Double(margin.toDouble(), margin.toDouble(), bodyW.toDouble(), (frontY - margin - 14).toDouble(), 28.0, 28.0))
        g.color = Color(0x3C4045)
        g.fill(RoundRectangle2D.Double(margin.toDouble(), (frontY - 4).toDouble(), bodyW.toDouble(), 104.0, 16.0, 16.0))
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 11)
        g.color = Color(0xB8BEC4)
        g.drawString("front edge (unfolded)", margin + 12, frontY + 14)
        g.drawString("key lock", margin + 40, frontY + 52)
        g.drawString("media mode: application", margin + 110, frontY + 52)
        g.drawString("power", margin + bodyW - 70, frontY + 52)

        // The line itself.
        g.color = Color(0x1B1D1F)
        g.fillRoundRect(lineX - 8, lineY + 16, lineW + 12, 64, 10, 10)
        for (i in 0 until cells) paintCell(g, i, cellX(i), lineY + 22)
        if (showReading) paintReading(g)

        val held = input.held
        for (s in shapes()) paintKey(g, s, s.key in held)

        if (showRoll) paintRoll(g)
    }

    /** Each cell as a reader would read it, under the cell, with the table's name at the left. */
    private fun paintReading(g: Graphics2D) {
        val r = reader
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 10)
        g.color = Color(0x9AA0A6)
        val y = lineY + 97
        if (r == null || !r.available) {
            g.drawString("standard Braille reading needs liblouis (package python3-louis)", lineX, y)
            return
        }
        g.drawString(r.label, margin + 10, y)
        val text = reading ?: return
        g.font = Font(Font.MONOSPACED, Font.BOLD, 14)
        g.color = Color(0xE8E2C8)
        val fm = g.fontMetrics
        for (i in 0 until minOf(cells, text.size)) {
            val s = text[i]
            g.drawString(s, cellX(i) + (cellW - fm.stringWidth(s)) / 2, y + 2)
        }
    }

    private val cursorDots get() = explorer?.lineDots?.cursor ?: LineConventions.DEFAULT.cursor

    private fun paintCell(g: Graphics2D, i: Int, x: Int, y: Int) {
        val d = dots[i].toInt() and 0xFF
        val r = 7.0
        for (dot in 1..8) {
            val col = if (dot in listOf(1, 2, 3, 7)) 0 else 1
            val row = when (dot) { 1, 4 -> 0; 2, 5 -> 1; 3, 6 -> 2; else -> 3 }
            val cx = x + 6 + col * 12.0
            val cy = y + 6 + row * 13.0
            val up = d and (1 shl (dot - 1)) != 0
            if (up && showDots) {
                // The cursor's dots in orange, as the conventions file names them.
                g.color = if (cursorDots and (1 shl (dot - 1)) != 0) Color(0xFFB347) else Color(0xF2F2F2)
                g.fill(Ellipse2D.Double(cx - r / 2, cy - r / 2, r, r))
            } else {
                g.color = Color(0x45494E)
                g.fill(Ellipse2D.Double(cx - 1.5, cy - 1.5, 3.0, 3.0))
            }
        }
    }

    private fun paintKey(g: Graphics2D, s: Shape, down: Boolean) {
        val r = s.rect
        g.color = if (down) Color(0xFFB347) else Color(0x5A5F66)
        if (s.round) g.fillOval(r.x, r.y, r.width, r.height) else g.fillRoundRect(r.x, r.y, r.width, r.height, 8, 8)
        if (s.key == SimKey.Direct(DeviceKey.Media(MediaButton.STOP))) {
            // The middle button carries a tactile dot.
            g.color = Color(0xD0D0D0)
            g.fillOval(r.x + r.width / 2 - 3, r.y + r.height / 2 - 3, 6, 6)
        }
        if (s.label.isEmpty()) return
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 10)
        g.color = Color(0xE6E6E6)
        val fm = g.fontMetrics
        val below = s.round
        val ly = if (below) r.y + r.height + 12 else r.y + 13
        g.drawString(s.label, r.x + (r.width - fm.stringWidth(s.label)) / 2, ly)
        Azerty.label(s.key)?.let { k ->
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 12)
            g.color = Color(0xFFD27F)
            val w = g.fontMetrics.stringWidth(k)
            g.drawString(k, r.x + (r.width - w) / 2, if (below) ly + 14 else r.y + r.height - 5)
        }
    }

    /** The piano roll of what the line shows: one column per cell, pitch upward. */
    private fun paintRoll(g: Graphics2D) {
        val ex = explorer ?: return
        val score = ex.score ?: return
        val tl = ex.currentTimeline ?: return
        val pageCells = tl.pageCells(ex.page)
        val top = rollY
        g.color = Color.WHITE
        g.fillRect(margin, top, bodyW, rollH)
        g.color = Color(0x888888)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 11)
        g.drawString("developer view: page ${ex.page + 1} of ${tl.pageCount}, columns match the cells above", margin + 6, top + 14)

        val pitched = score.notes.mapNotNull { it.soundingMidi }
        if (pitched.isEmpty()) return
        val lo = pitched.min() - 2
        val hi = pitched.max() + 2
        val y0 = top + 22
        val h = rollH - 30
        fun y(midi: Int) = y0 + (hi - midi) * h / (hi - lo + 1)
        val rowH = maxOf(3, h / (hi - lo + 1))

        // C lines for orientation.
        g.color = Color(0xEEEEEE)
        for (m in lo..hi) if (m % 12 == 0) {
            g.drawLine(margin, y(m) + rowH / 2, margin + bodyW, y(m) + rowH / 2)
            g.color = Color(0xBBBBBB); g.drawString("C${m / 12 - 1}", margin + 4, y(m) + rowH); g.color = Color(0xEEEEEE)
        }

        val cursorCell = tl.cursorCellOnPage(ex.page, ex.cursor)
        val heard = ex.heard.map { it.id }.toSet()
        val layer = ex.layer
        for ((i, c) in pageCells.withIndex()) {
            val x = cellX(i)
            when (c) {
                is Timeline.Cell.End -> {
                    g.color = Color(0x555555)
                    g.stroke = BasicStroke(3f)
                    g.drawLine(x - cellGap / 2, y0, x - cellGap / 2, y0 + h)
                    g.stroke = BasicStroke(1f)
                }
                is Timeline.Cell.Slot -> {
                    if (c.barStart) {
                        g.color = Color(0x555555)
                        g.stroke = BasicStroke(if (c.sectionStart) 3f else 1f)
                        g.drawLine(x - cellGap / 2, y0, x - cellGap / 2, y0 + h)
                        g.stroke = BasicStroke(1f)
                        g.drawString(score.measures[c.measure].number, x + 2, y0 + 10)
                    }
                    if (i == cursorCell) {
                        g.color = Color(0x33FFB347, true)
                        g.fillRect(x - cellGap / 2, y0, cellW + cellGap, h)
                    }
                    for (n in score.notes) {
                        val midi = n.soundingMidi ?: continue
                        if (n.isRest || n.continuation) continue
                        if (n.start >= c.end || n.soundEnd <= c.start) continue
                        val a = ((maxOf(n.start.toDouble(), c.start.toDouble()) - c.start.toDouble()) / (c.end - c.start).toDouble())
                        val b = ((minOf(n.soundEnd.toDouble(), c.end.toDouble()) - c.start.toDouble()) / (c.end - c.start).toDouble())
                        val nx = x + (a * cellW).toInt()
                        val nw = maxOf(2, ((b - a) * cellW).toInt() + if (b >= 1.0) cellGap else 0)
                        g.color = noteColor(n, layer, n.id in heard)
                        g.fillRect(nx, y(midi), nw, rowH)
                        if (n.start >= c.start) { g.color = Color(0x222222); g.fillRect(nx, y(midi), 2, rowH) }
                    }
                }
            }
        }
    }

    private fun noteColor(n: Note, layer: Layer, heard: Boolean): Color {
        if (heard) return Color(0xFF8C00)
        val base = STAFF_COLORS[n.staff % STAFF_COLORS.size]
        return if (layer.includes(n)) base else Color(base.red, base.green, base.blue, 50)
    }

    companion object {
        private val STAFF_COLORS = listOf(Color(0x3A7BD5), Color(0x2E9E6A), Color(0x9B59B6), Color(0xC0392B))
    }
}
