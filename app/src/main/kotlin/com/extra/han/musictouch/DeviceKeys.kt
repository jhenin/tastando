package com.extra.han.musictouch

import android.view.KeyEvent
import org.musictouch.core.DeviceKey
import org.musictouch.core.KeyMap
import org.musictouch.core.MediaButton
import org.musictouch.core.Side
import org.musictouch.core.dots

/**
 * What the BrailleSense sends, as [DeviceKey]s: the only place that knows its codes. They come from
 * the unofficial SDK (see `third_party/`). On a BrailleSense 6 the Braille and routing keys are
 * confirmed (on a Mini); the scroll keys were read on a 7, and the media buttons are a guess.
 */
object DeviceKeys {
    private const val DOT1 = 0x1000
    private const val DOT2 = 0x0800
    private const val DOT3 = 0x0400
    private const val DOT4 = 0x4000
    private const val DOT5 = 0x8000
    private const val DOT6 = 0x10000
    private const val BACKSPACE = 0x0200 // dot 7
    private const val ENTER = 0x20000 // dot 8
    private const val SPACE = 0x2000
    private const val F1 = 0x40000
    private const val F2 = 0x80000
    private const val F3 = 0x100000
    private const val F4 = 0x200000
    private val SCROLL = mapOf(
        0x400000 to DeviceKey.Scroll(Side.LEFT, up = true),
        0x1000000 to DeviceKey.Scroll(Side.LEFT, up = false),
        0x800000 to DeviceKey.Scroll(Side.RIGHT, up = true),
        0x2000000 to DeviceKey.Scroll(Side.RIGHT, up = false),
    )
    private val DOTS = listOf(DOT1, DOT2, DOT3, DOT4, DOT5, DOT6)
    private val KNOWN = DOTS.sum() or BACKSPACE or ENTER or SPACE

    /** Space+Z, the device's Exit. */
    val EXIT = DeviceKey.Chord(dots(1, 3, 5, 6), space = true)
    private val ESCAPE = DeviceKey.Chord(dots(1, 5), space = true)
    private val PAGE_UP = DeviceKey.Chord(dots(1, 2, 6), space = true)
    private val PAGE_DOWN = DeviceKey.Chord(dots(3, 4, 5), space = true)

    /**
     * The chord in an answer of the Braille key service, or null if it is not a key. A real press
     * has it in the third field of [data] ("67 0 512"); routing keys have it in [value].
     */
    fun chordOf(code: Int, value: Int, data: String?): Int? {
        if (code != -1) return null
        return data.orEmpty().trim().split(' ').getOrNull(2)?.toIntOrNull()?.takeIf { it != 0 } ?: value
    }

    /** The key a chord stands for, or null for what is not ours to name. */
    fun fromChord(chord: Int): DeviceKey? {
        routing(chord)?.let { return it }
        if (chord in 272..303) return DeviceKey.Route(chord - 272)
        SCROLL[chord]?.let { return it }
        when (chord) {
            F4, SPACE or BACKSPACE or ENTER -> return ESCAPE // Escape; silence
            F1 or F2 -> return PAGE_UP
            F3 or F4 -> return PAGE_DOWN
        }
        if (chord == 0 || chord and KNOWN.inv() != 0) return null
        val cell = DOTS.foldIndexed(0) { i, acc, bit -> if (chord and bit != 0) acc or (1 shl i) else acc }
        val space = chord and SPACE != 0
        val enter = chord and ENTER != 0
        val backspace = chord and BACKSPACE != 0
        return when {
            enter -> if (space || backspace) null else DeviceKey.Enter(cell)
            backspace -> if (space || cell != 0) null else DeviceKey.Backspace
            else -> DeviceKey.Chord(cell, space)
        }
    }

    private fun routing(code: Int) = if (code in 352..391) DeviceKey.Route(code - 352) else null

    /**
     * Whether the app uses [key]. The others must be left to the device, so that its own commands
     * (time, battery, volume...) keep working. Space+O is its Global Options: Enter+O opens instead.
     */
    fun isOurs(key: DeviceKey, keyMap: KeyMap = KeyMap.DEFAULT): Boolean = when (key) {
        is DeviceKey.Route, is DeviceKey.Scroll, is DeviceKey.Media, DeviceKey.Backspace, EXIT -> true
        is DeviceKey.Chord -> !key.space || (key.dots != dots(1, 3, 5) && keyMap.commandFor(key) != null)
        is DeviceKey.Enter -> keyMap.commandFor(key) != null
    }

    /** The key an Android key code stands for, or null. */
    fun fromKeyCode(code: Int): DeviceKey? = routing(code) ?: when (code) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK ->
            DeviceKey.Media(MediaButton.PLAY)
        KeyEvent.KEYCODE_MEDIA_STOP -> DeviceKey.Media(MediaButton.STOP)
        KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD ->
            DeviceKey.Media(MediaButton.BACK)
        KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD ->
            DeviceKey.Media(MediaButton.FORWARD)
        KeyEvent.KEYCODE_MEDIA_RECORD -> DeviceKey.Media(MediaButton.RECORD)
        else -> null
    }
}
