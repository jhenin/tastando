package org.musictouch.core

/*
 * What the core needs from a device. The simulator and the Android app each provide these.
 *
 * Threading: the core is not thread-safe. Call [Explorer] from one thread only, and deliver
 * every callback below on that same thread (the UI thread in practice).
 */

/** The refreshable Braille line. */
interface BrailleLine {
    /** How many cells the line has. */
    val width: Int

    /** Shows [cells], one byte per cell: bit 0 is dot 1 ... bit 7 is dot 8. */
    fun show(cells: ByteArray)
}

/** One note to sound, timed from the start of a [Synth.play] call. */
data class Sound(
    val atMs: Double,
    val durationMs: Double,
    val midi: Int,
    val velocity: Int,
    val channel: Int,
    val program: Int,
    /** Stereo position, 0 (left) to 127 (right); 64 is the centre. */
    val pan: Int = 64,
)

/** From [atMs] on, the notes of [channel] sound at [level] out of 127 (MIDI expression). */
data class Swell(val atMs: Double, val channel: Int, val level: Int)

/** Short non-speech signals. */
enum class Cue {
    /** Nothing further in that direction. */
    EDGE,
    /** The cursor is on silence. */
    REST,
    /** The Braille line shows a new page. */
    PAGE,
}

interface Synth {
    /**
     * Plays [sounds], replacing whatever is playing. [swells] change the loudness of notes while
     * they sound; every channel starts at 127. Calls [onMark] with i when the time
     * [marksMs] [i] is reached, and [onDone] once everything has ended, unless [stop] or another
     * [play] came first.
     */
    fun play(
        sounds: List<Sound>,
        swells: List<Swell> = emptyList(),
        marksMs: List<Double> = emptyList(),
        onMark: (Int) -> Unit = {},
        onDone: () -> Unit = {},
    )

    fun stop()

    fun cue(cue: Cue)

    /**
     * How far the current [play] has got, in its own milliseconds (as in [Sound.atMs]), or null
     * when nothing is playing. Lets playback carry on from the same moment after a change.
     */
    fun positionMs(): Double?
}

interface Speech {
    /** Says [text], cutting off anything still being said. */
    fun say(text: String)

    fun stop()
}
