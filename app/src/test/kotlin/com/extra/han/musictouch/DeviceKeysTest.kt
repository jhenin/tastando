package com.extra.han.musictouch

import org.musictouch.core.Command
import org.musictouch.core.DeviceKey
import org.musictouch.core.KeyMap
import org.musictouch.core.MediaButton
import org.musictouch.core.Side
import org.musictouch.core.dots
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceKeysTest {
    private val space = 0x2000
    private val bits = mapOf(1 to 0x1000, 2 to 0x800, 3 to 0x400, 4 to 0x4000, 5 to 0x8000, 6 to 0x10000)
    private fun chord(vararg d: Int) = d.sumOf { bits.getValue(it) }
    private fun command(chord: Int) = DeviceKeys.fromChord(chord)?.let { KeyMap.DEFAULT.commandFor(it) }

    @Test fun whereTheChordIs() {
        assertEquals(512, DeviceKeys.chordOf(-1, 67, "67 0 512"), "a real press")
        assertEquals(352, DeviceKeys.chordOf(-1, 352, "352 0 0"), "a routing key")
        assertEquals(7, DeviceKeys.chordOf(-1, 7, null))
        assertEquals(null, DeviceKeys.chordOf(-5, 2, "4"), "news of the service, not a key")
    }

    @Test fun brailleKeys() {
        assertEquals(DeviceKey.Chord(dots(1, 2, 4, 5), space = true), DeviceKeys.fromChord(space or chord(1, 2, 4, 5)))
        for (d in 1..6) assertEquals(DeviceKey.Chord(dots(d), space = false), DeviceKeys.fromChord(chord(d)))
        assertEquals(DeviceKey.Enter(), DeviceKeys.fromChord(0x20000))
        assertEquals(Command.OPEN, command(0x20000 or chord(1, 3, 5)))
        assertEquals(Command.UPDATE, command(0x20000 or chord(1, 3, 6)))
        assertEquals(Command.PLAY_PAUSE, command(space))
        assertEquals(Command.STOP_OR_ARPEGGIATE, command(0x200))
        assertEquals(DeviceKeys.EXIT, DeviceKeys.fromChord(space or chord(1, 3, 5, 6)))
    }

    @Test fun scrollRoutingAndFunctionKeys() {
        assertEquals(DeviceKey.Scroll(Side.LEFT, up = true), DeviceKeys.fromChord(0x400000))
        assertEquals(DeviceKey.Scroll(Side.LEFT, up = false), DeviceKeys.fromChord(0x1000000))
        assertEquals(DeviceKey.Scroll(Side.RIGHT, up = true), DeviceKeys.fromChord(0x800000))
        assertEquals(DeviceKey.Scroll(Side.RIGHT, up = false), DeviceKeys.fromChord(0x2000000))
        assertEquals(DeviceKey.Route(31), DeviceKeys.fromChord(383))
        assertEquals(DeviceKey.Route(0), DeviceKeys.fromKeyCode(352))
        assertEquals(Command.PAGE_BACK, command(0x40000 or 0x80000))
        assertEquals(Command.PAGE_FORWARD, command(0x100000 or 0x200000))
        assertEquals(Command.CANCEL, command(0x200000))
    }

    @Test fun mediaButtons() {
        for ((code, button) in mapOf(85 to MediaButton.PLAY, 126 to MediaButton.PLAY, 127 to MediaButton.PLAY, 86 to MediaButton.STOP,
            87 to MediaButton.FORWARD, 88 to MediaButton.BACK, 89 to MediaButton.BACK, 90 to MediaButton.FORWARD, 130 to MediaButton.RECORD))
            assertEquals(DeviceKey.Media(button), DeviceKeys.fromKeyCode(code))
        assertEquals(null, DeviceKeys.fromKeyCode(4), "Back")
    }

    @Test fun theDevicesOwnCommandsAreLeftToIt() {
        fun ours(chord: Int) = DeviceKeys.fromChord(chord)?.let { DeviceKeys.isOurs(it) } ?: false
        assertFalse(ours(0x40000), "F1, the main menu")
        assertFalse(ours(0x40000 or 0x200000), "F1 F4, running tasks")
        assertFalse(ours(0x200 or 0x200000), "Backspace F4, volume")
        assertFalse(ours(space or chord(2, 3, 4, 5)), "Space T, the time")
        assertFalse(ours(space or chord(1, 6)), "the battery")
        assertFalse(ours(space or chord(1, 3, 5)), "Space O, Global Options")
        assertFalse(ours(space or chord(1, 3, 6)), "Space U, the capital sign")
        assertFalse(ours(0), "nothing")
        assertTrue(ours(chord(1, 4)), "a digit of a bar number")
        assertTrue(ours(space or chord(1)))
        assertTrue(ours(0x400000))
        assertTrue(ours(space or chord(1, 3, 5, 6)), "Space Z")
    }
}
