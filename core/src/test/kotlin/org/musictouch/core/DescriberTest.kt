package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DescriberTest {
    private val nav = Navigation(Fixtures.waltz)
    private val d = Describer(nav, Words())

    @Test fun positions() {
        assertEquals("pickup bar, beat 3", d.position(f(0)))
        assertEquals("bar 1", d.position(f(1)))
        assertEquals("bar 2, beat 1 and a half", d.position(f(9, 2)))
        assertEquals("bar 3, beat 1 and a third", d.position(f(22, 3)))
        assertEquals("end of the score", d.position(f(19)))
    }

    @Test fun brief() {
        assertEquals(
            "bar 5. right hand: grace C sharp 5, then, D 5, quarter. left hand: G 2, quarter.",
            d.brief(f(13), Layer.All, null),
        )
        assertEquals("bar 2. left hand: chord C 4, A 3, F sharp 3, D 3, half.", d.brief(f(4), Layer.OneStaff(1), null))
        assertEquals("bar 3, beat 3. right hand: holding G 5. left hand: holding D 4, B 3, G 3.", d.brief(f(9), Layer.All, null))
        assertEquals("bar 5, beat 2. right hand: rest, quarter. left hand: rest, half.", d.brief(f(14), Layer.All, null))
        assertEquals("bar 5, beat 2. silence.", d.brief(f(14), Layer.OneVoice("0:2", 0, 2), null))
    }

    @Test fun detailsAndHarmony() {
        assertEquals("chord D dominant seventh", d.chordName(nav.soundingAt(Layer.All, f(4)).filter { it.staff == 1 }))
        assertEquals("chord G major", d.chordName(nav.soundingAt(Layer.All, f(7))))
        val at13 = d.details(f(13), Layer.All, null)
        assertTrue("accent" in at13 && "finger 3" in at13, at13)
        val at10 = d.details(f(10), Layer.All, null)
        for (part in listOf("rehearsal A", "dynamic f", "key G major", "time 3 4", "tempo quarter = 120")) {
            assertTrue(part in at10, "$part in: $at10")
        }
        assertTrue("page" !in at10 && "line" !in at10, "print layout is not described: $at10")
    }

    @Test fun duetNames() {
        val words = Words()
        val duet = Fixtures.duet
        assertEquals("Flute", words.staffName(duet, 0))
        assertEquals("Clarinet in B flat", words.staffName(duet, 1))
        assertEquals("right hand", words.staffName(Fixtures.waltz, 0))
        assertEquals("right hand, voice 2", words.layer(Fixtures.waltz, Layer.OneVoice("0:2", 0, 2)))
    }
}
