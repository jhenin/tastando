package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals

class FracTest {
    @Test fun arithmetic() {
        assertEquals(f(1, 2), f(1, 3) + f(1, 6))
        assertEquals(f(-1, 2), f(1, -2))
        assertEquals(f(3, 2), f(1, 2) * 3)
        assertEquals(-1L, f(-1, 3).floor())
        assertEquals(f(1, 2), f(7, 2).mod(f(1)))
        assertEquals(f(2, 3), f(-1, 3).mod(f(1)))
    }
}
