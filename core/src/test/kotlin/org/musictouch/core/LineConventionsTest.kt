package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LineConventionsTest {
    private val shipped = LineConventions::class.java.getResourceAsStream(LineConventions.RESOURCE)!!.use { it.readBytes().decodeToString() }

    @Test fun theShippedFile() {
        val c = LineConventions.DEFAULT
        assertEquals(dots(1), c.bar)
        assertEquals(dots(1, 4), c.section)
        assertEquals(dots(2) to dots(5), c.noteFirst to c.noteSecond)
        assertEquals(dots(3) to dots(6), c.heldFirst to c.heldSecond)
        assertEquals(dots(1, 2, 3, 4, 5, 6), c.end)
        assertEquals(dots(7, 8), c.cursor)
        assertEquals(dots(3, 4, 5, 6), c.numberSign)
        assertEquals(dots(2, 4, 5), c.digits['0'])
    }

    private fun with(key: String, value: String) =
        LineConventions.parse(shipped.lines().joinToString("\n") { if (it.startsWith("$key ") || it.startsWith("$key=")) "$key = $value" else it })

    @Test fun anotherFileChangesTheLine() {
        val c = with("cursor", "8")
        assertEquals(dots(8), c.cursor)
        val tl = Timeline(Navigation(Fixtures.waltz), 32, Timeline.DEFAULT_SCALE, c)
        assertEquals(dots(1, 4, 2, 6, 8), tl.render(0, Layer.All, f(0))[0].toInt() and 0xFF)
    }

    @Test fun confusableConventionsAreRefused() {
        assertFailsWith<IllegalArgumentException>("a note on the bar row") { with("note.first", "1") }
        assertFailsWith<IllegalArgumentException>("the cursor on a held note") { with("cursor", "3 7") }
        assertFailsWith<IllegalArgumentException>("an end that a bar of eighths shows") { with("end", "1 2 5") }
        assertFailsWith<IllegalArgumentException>("a note start like a held note") { with("note.second", "6") }
        assertFailsWith<IllegalArgumentException>("two equal digits") { with("digit.9", "1") }
        assertFailsWith<IllegalArgumentException>("not a dot") { with("bar", "9") }
        assertFailsWith<IllegalArgumentException>("missing") { LineConventions.parse(shipped.replace("bar = 1", "")) }
    }
}
