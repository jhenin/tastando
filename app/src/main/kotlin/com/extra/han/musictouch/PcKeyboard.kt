package com.extra.han.musictouch

import android.view.KeyEvent

/**
 * Test builds only: the PC keyboard in the emulator as the device, laid out as in the simulator
 * (AZERTY; keys are told by their place). Makes the chords and key codes the device would send.
 */
class PcKeyboard(private val chord: (Int) -> Unit, private val media: (Int) -> Unit) {
    private val held = HashSet<Int>()
    private var braille = 0

    /** Whether [e] was one of these keys. */
    fun event(e: KeyEvent): Boolean {
        val scan = e.scanCode
        val bit = BRAILLE[scan]
        val direct = DIRECT[scan]
        val button = MEDIA[scan]
        if (bit == null && direct == null && button == null) return false
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (e.repeatCount > 0 || !held.add(scan)) return true
            when {
                bit != null -> braille = braille or bit
                button != null -> media(button)
                else -> { chord(direct!! or (if (direct == ENTER) braille else 0)); if (direct == ENTER) braille = 0 }
            }
        } else if (e.action == KeyEvent.ACTION_UP) {
            held.remove(scan)
            // Braille keys add up, and act when the last is released.
            if (bit != null && held.none { it in BRAILLE } && braille != 0) { val c = braille; braille = 0; chord(c) }
        }
        return true
    }

    private companion object {
        const val ENTER = 0x20000
        // Linux key numbers, by place: 33 is F, 16 is A on an AZERTY keyboard.
        val BRAILLE = mapOf(33 to 0x1000, 32 to 0x800, 31 to 0x400, 36 to 0x4000, 37 to 0x8000, 38 to 0x10000, 57 to 0x2000) // F D S J K L space
        val DIRECT = mapOf(16 to 0x400000, 30 to 0x1000000, 25 to 0x800000, 39 to 0x2000000, 28 to ENTER, 14 to 0x200) // A Q P M Enter Backspace
        val MEDIA = mapOf(
            46 to KeyEvent.KEYCODE_MEDIA_PREVIOUS, 47 to KeyEvent.KEYCODE_MEDIA_RECORD, 48 to KeyEvent.KEYCODE_MEDIA_STOP,
            49 to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 50 to KeyEvent.KEYCODE_MEDIA_NEXT,
        ) // C V B N ,
    }
}
