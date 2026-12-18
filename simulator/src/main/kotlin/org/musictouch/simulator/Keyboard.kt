package org.musictouch.simulator

import org.musictouch.core.DeviceKey
import org.musictouch.core.MediaButton
import org.musictouch.core.Side
import java.awt.event.KeyEvent

/** A key of the simulated device, as drawn and as pressed. */
sealed interface SimKey {
    /** A control that acts as soon as it is pressed. */
    data class Direct(val key: DeviceKey) : SimKey

    /** A key of the Braille keyboard: its effect comes when the whole chord is released. */
    data class Dot(val dot: Int) : SimKey

    data object Space : SimKey
}

/**
 * The PC keyboard as the device, for an AZERTY layout. Letters are placed so the same fingers
 * do the work: little fingers on A/Q and P/M for the scroll keys, thumbs on the bottom row for
 * the media buttons, and the usual S D F / J K L for a Braille keyboard.
 */
object Azerty {
    val keys: Map<Int, SimKey> = mapOf(
        KeyEvent.VK_A to SimKey.Direct(DeviceKey.Scroll(Side.LEFT, up = true)),
        KeyEvent.VK_Q to SimKey.Direct(DeviceKey.Scroll(Side.LEFT, up = false)),
        KeyEvent.VK_P to SimKey.Direct(DeviceKey.Scroll(Side.RIGHT, up = true)),
        KeyEvent.VK_M to SimKey.Direct(DeviceKey.Scroll(Side.RIGHT, up = false)),
        KeyEvent.VK_C to SimKey.Direct(DeviceKey.Media(MediaButton.BACK)),
        KeyEvent.VK_V to SimKey.Direct(DeviceKey.Media(MediaButton.RECORD)),
        KeyEvent.VK_B to SimKey.Direct(DeviceKey.Media(MediaButton.STOP)),
        KeyEvent.VK_N to SimKey.Direct(DeviceKey.Media(MediaButton.PLAY)),
        KeyEvent.VK_COMMA to SimKey.Direct(DeviceKey.Media(MediaButton.FORWARD)),
        KeyEvent.VK_ENTER to SimKey.Direct(DeviceKey.Enter()),
        KeyEvent.VK_BACK_SPACE to SimKey.Direct(DeviceKey.Backspace),
        KeyEvent.VK_F to SimKey.Dot(1),
        KeyEvent.VK_D to SimKey.Dot(2),
        KeyEvent.VK_S to SimKey.Dot(3),
        KeyEvent.VK_J to SimKey.Dot(4),
        KeyEvent.VK_K to SimKey.Dot(5),
        KeyEvent.VK_L to SimKey.Dot(6),
        KeyEvent.VK_SPACE to SimKey.Space,
    )

    /** The letter printed on the drawing for [key]. */
    fun label(key: SimKey): String? {
        val code = keys.entries.firstOrNull { it.value == key }?.key ?: return null
        return when (code) {
            KeyEvent.VK_COMMA -> ","
            KeyEvent.VK_SPACE -> "space"
            KeyEvent.VK_ENTER -> "Enter"
            else -> KeyEvent.getKeyText(code)
        }
    }
}

/**
 * Turns presses and releases into device keys. Direct keys act as soon as they are pressed.
 * Braille keys add up while any is held, as on a Perkins keyboard, and make one chord when the
 * last is released. Enter pressed while dots are held makes one chord with them. Held keys do
 * not repeat.
 */
class ChordInput(private val emit: (DeviceKey) -> Unit) {
    val held = LinkedHashSet<SimKey>()
    private var chordDots = 0
    private var chordSpace = false

    fun press(key: SimKey) {
        if (!held.add(key)) return
        when (key) {
            is SimKey.Direct -> if (key.key is DeviceKey.Enter && chordDots != 0 && !chordSpace) {
                val chord = DeviceKey.Enter(chordDots)
                chordDots = 0
                emit(chord)
            } else {
                emit(key.key)
            }
            is SimKey.Dot -> chordDots = chordDots or (1 shl (key.dot - 1))
            SimKey.Space -> chordSpace = true
        }
    }

    fun release(key: SimKey) {
        if (!held.remove(key)) return
        if (key is SimKey.Direct) return
        if (held.none { it !is SimKey.Direct } && (chordDots != 0 || chordSpace)) {
            val chord = DeviceKey.Chord(chordDots, chordSpace)
            chordDots = 0
            chordSpace = false
            emit(chord)
        }
    }

    /** Forgets every held key, without acting: when the window loses the keyboard. */
    fun releaseAll() {
        held.clear()
        chordDots = 0
        chordSpace = false
    }
}
