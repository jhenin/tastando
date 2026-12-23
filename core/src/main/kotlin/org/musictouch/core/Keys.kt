package org.musictouch.core

/** The five buttons on the BrailleSense's front edge, left to right (order to be confirmed on a device). */
enum class MediaButton { BACK, RECORD, STOP, PLAY, FORWARD }

enum class Side { LEFT, RIGHT }

/** A physical control of the device, as the platform layer reports it. */
sealed interface DeviceKey {
    data class Media(val button: MediaButton) : DeviceKey

    /** One of the up/down keys at each end of the Braille line. */
    data class Scroll(val side: Side, val up: Boolean) : DeviceKey

    /** The routing key above cell [cell], counted from 0. */
    data class Route(val cell: Int) : DeviceKey

    /** A Braille keyboard chord. [dots]: bit 0 is dot 1 ... bit 7 is dot 8; none for Space alone. */
    data class Chord(val dots: Int, val space: Boolean) : DeviceKey

    /** Enter alone, or with dots. */
    data class Enter(val dots: Int = 0) : DeviceKey

    data object Backspace : DeviceKey
}

enum class Command {
    PREVIOUS, NEXT,
    /** To the start of the previous or next Braille page, whatever the step. */
    PAGE_BACK, PAGE_FORWARD,
    PLAY_PAUSE,
    /** While playing: stop and go back to where playing started. Otherwise: arpeggiate. */
    STOP_OR_ARPEGGIATE,
    STEP_LARGER, STEP_SMALLER,
    /**
     * Along the vertical axis: everything, each staff, each voice, then each note sounding at
     * the cursor, top to bottom. Up goes toward everything. The new choice is heard at once.
     */
    LAYER_UP, LAYER_DOWN,
    SLOWER, FASTER,
    /** Each Braille cell covers more time, or less. */
    CELLS_WIDER, CELLS_NARROWER,
    /** "What is this?" at the cursor; again for more detail. */
    DESCRIBE,
    /** Type a bar number on the Braille keys, then Enter. */
    GO_TO_BAR,
    TO_START, TO_END,
    /** Leaves number entry and silences speech. */
    CANCEL,
    HELP,
    OPEN,
    /** Looks for a new version of the app; again to install it. */
    UPDATE,
}

/** Dots as Braille readers name them: dots(1, 2, 5) is the letter h. */
fun dots(vararg numbers: Int): Int = numbers.fold(0) { acc, d -> acc or (1 shl (d - 1)) }

/**
 * Which control does what. Routing keys are not here: they act on the cell they are above.
 * Everything goes through this one table so that it can be changed after a trial.
 * Every key acts as soon as it is pressed: no double presses, no timed holds.
 * Where the BrailleSense has a standard key for something, it is bound here too.
 */
class KeyMap(private val table: Map<DeviceKey, Command>) {
    fun commandFor(key: DeviceKey): Command? = table[key]

    /** The controls bound to [command], for help texts. */
    fun keysFor(command: Command): List<DeviceKey> = table.filterValues { it == command }.keys.toList()

    companion object {
        val DEFAULT = KeyMap(
            mapOf(
                DeviceKey.Media(MediaButton.BACK) to Command.PREVIOUS,
                DeviceKey.Media(MediaButton.FORWARD) to Command.NEXT,
                DeviceKey.Media(MediaButton.PLAY) to Command.PLAY_PAUSE,
                DeviceKey.Media(MediaButton.STOP) to Command.STOP_OR_ARPEGGIATE,
                DeviceKey.Scroll(Side.LEFT, up = true) to Command.STEP_LARGER,
                DeviceKey.Scroll(Side.LEFT, up = false) to Command.STEP_SMALLER,
                DeviceKey.Scroll(Side.RIGHT, up = true) to Command.LAYER_UP,
                DeviceKey.Scroll(Side.RIGHT, up = false) to Command.LAYER_DOWN,
                DeviceKey.Chord(dots(3), space = true) to Command.SLOWER,
                DeviceKey.Chord(dots(6), space = true) to Command.FASTER,
                DeviceKey.Chord(dots(2), space = true) to Command.CELLS_WIDER,
                DeviceKey.Chord(dots(5), space = true) to Command.CELLS_NARROWER,
                DeviceKey.Chord(dots(1, 2, 5), space = true) to Command.HELP,
                // As everywhere on the device: previous and next item, page, top and bottom...
                DeviceKey.Chord(dots(1), space = true) to Command.PREVIOUS,
                DeviceKey.Chord(dots(4), space = true) to Command.NEXT,
                DeviceKey.Chord(dots(1, 2, 6), space = true) to Command.PAGE_BACK,
                DeviceKey.Chord(dots(3, 4, 5), space = true) to Command.PAGE_FORWARD,
                // ... and in its Media Player.
                DeviceKey.Chord(0, space = true) to Command.PLAY_PAUSE,
                DeviceKey.Backspace to Command.STOP_OR_ARPEGGIATE,
                // One finger, for quick repeated steps.
                DeviceKey.Chord(dots(1), space = false) to Command.PREVIOUS,
                DeviceKey.Chord(dots(4), space = false) to Command.NEXT,
                DeviceKey.Enter(dots(1, 3, 5)) to Command.OPEN, // Enter+O, the device's Open
                DeviceKey.Chord(dots(1, 3, 5), space = true) to Command.OPEN, // the device may keep Space+O for itself
                DeviceKey.Enter(dots(1, 3, 6)) to Command.UPDATE, // Enter+U; Space+U is the device's capital sign
                DeviceKey.Chord(dots(1, 2, 4, 5), space = true) to Command.GO_TO_BAR, // Space+G
                DeviceKey.Chord(dots(1, 2, 3), space = true) to Command.TO_START,
                DeviceKey.Chord(dots(4, 5, 6), space = true) to Command.TO_END,
                DeviceKey.Chord(dots(1, 5), space = true) to Command.CANCEL, // Space+E, escape on the BrailleSense
                DeviceKey.Enter() to Command.DESCRIBE,
            )
        )
    }
}
