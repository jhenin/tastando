package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigationTest {
    private val nav = Navigation(Fixtures.waltz)

    @Test fun layers() {
        assertEquals(
            listOf(Layer.All, Layer.OneStaff(0), Layer.OneVoice("0:1", 0, 1), Layer.OneVoice("0:2", 0, 2), Layer.OneStaff(1)),
            nav.layers,
        )
        assertEquals(listOf(Layer.All, Layer.OneStaff(0), Layer.OneStaff(1)), Navigation(Fixtures.duet).layers)
    }

    @Test fun noteStops() {
        val expected = listOf(f(0), f(1), f(2), f(3), f(4), f(9, 2), f(5), f(6), f(7), f(22, 3), f(23, 3), f(8),
            f(10), f(12), f(13), f(14), f(15), f(16))
        assertEquals(expected, nav.stops(Step.NOTE, Layer.All))
        // The left hand alone: its rests count where it is silent.
        assertEquals(listOf(0, 1, 4, 6, 7, 10, 13, 14, 16).map { f(it) }, nav.stops(Step.NOTE, Layer.OneStaff(1)))
    }

    @Test fun barsBeatsSections() {
        assertEquals(listOf(0, 1, 4, 7, 10, 13, 16).map { f(it) }, nav.stops(Step.BAR, Layer.All))
        assertEquals((0..18).map { f(it) }, nav.stops(Step.BEAT, Layer.All))
        assertEquals(listOf(f(0), f(10)), nav.stops(Step.SECTION, Layer.All))
        val duet = Navigation(Fixtures.duet)
        assertEquals(listOf(0, 3, 6, 9).map { f(it, 2) }.take(4), duet.stops(Step.BEAT, Layer.All).take(4))
    }

    @Test fun edges() {
        assertNull(nav.previous(Step.NOTE, Layer.All, f(0)))
        assertNull(nav.next(Step.NOTE, Layer.All, f(16)))
        assertEquals(f(4), nav.previous(Step.BAR, Layer.All, f(9, 2)))
    }

    @Test fun sounding() {
        assertEquals(listOf(43, 71, 74, 79).take(1), nav.soundingAt(Layer.All, f(3)).map { it.soundingMidi }.take(1))
        assertTrue(nav.soundingAt(Layer.All, f(9)).any { it.soundingMidi == 79 }, "a tied note is heard through its tie")
    }
}
