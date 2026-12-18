package org.musictouch.synth

import com.sun.jna.Pointer
import org.musictouch.core.Cue
import org.musictouch.core.Sound
import org.musictouch.core.Swell
import org.musictouch.core.Synth
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * [Synth] on FluidSynth. Its sequencer times the notes on the audio clock, and [positionMs] and
 * the marks read the same clock, so the cursor follows what is heard.
 *
 * [drivers]: audio outputs to try in order, by FluidSynth's names; none leaves the sound to
 * [openOutput] or, for tests, to [render]. [deliver] runs the callbacks: it must be the thread that calls [play] and
 * [stop] (see the threading contract in Ports.kt).
 */
class FluidSynth(bank: File, drivers: List<String>, private val deliver: Executor) : Synth, AutoCloseable {
    private val lib = FluidLib.instance ?: throw FluidSynthException("libfluidsynth is not installed")
    private val settings: Pointer
    private val synth: Pointer
    private val sequencer: Pointer
    private val output: Short
    private val event: Pointer
    private var driver: Pointer? = null

    /** The audio output in use, or null. */
    var driverName: String? = null; private set

    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "synth").apply { isDaemon = true } }
    private var watch: ScheduledFuture<*>? = null
    private var closed = false

    /** Changed by every play and stop: callbacks of an earlier play are dropped. */
    private var generation = 0

    /** The sequencer's time at the current play's time zero, or null when nothing plays. */
    private var zero: Int? = null

    init {
        settings = lib.new_fluid_settings() ?: throw FluidSynthException("no settings")
        lib.fluid_settings_setnum(settings, "synth.sample-rate", SAMPLE_RATE.toDouble())
        lib.fluid_settings_setnum(settings, "synth.gain", GAIN)
        lib.fluid_settings_setint(settings, "synth.midi-channels", 32) // 16 for the music, one for the cues
        lib.fluid_settings_setint(settings, "audio.period-size", 256)
        lib.fluid_settings_setint(settings, "audio.periods", 4)
        synth = lib.new_fluid_synth(settings) ?: run {
            lib.delete_fluid_settings(settings)
            throw FluidSynthException("no synthesiser")
        }
        if (lib.fluid_synth_sfload(synth, bank.path, 1) < 0) {
            lib.delete_fluid_synth(synth)
            lib.delete_fluid_settings(settings)
            throw FluidSynthException("sound bank ${bank.path} not loaded")
        }
        lib.fluid_synth_set_channel_type(synth, CUE_CHANNEL, DRUMS)
        lib.fluid_synth_program_change(synth, CUE_CHANNEL, 0)
        sequencer = lib.new_fluid_sequencer2(0)!! // 0: driven by the audio, not by the system's timer
        output = lib.fluid_sequencer_register_fluidsynth(sequencer, synth)
        event = lib.new_fluid_event()!!
        lib.fluid_event_set_source(event, ANY)
        lib.fluid_event_set_dest(event, output)
        if (drivers.isNotEmpty() && !openOutput(drivers)) {
            close()
            throw FluidSynthException("no audio output among $drivers")
        }
    }

    /** Sends the sound to the first of [drivers] that opens, and says whether one did. */
    fun openOutput(drivers: List<String>): Boolean {
        if (driver != null) return true
        for (name in drivers) {
            lib.fluid_settings_setstr(settings, "audio.driver", name)
            if (name == "oboe") lib.fluid_settings_setstr(settings, "audio.oboe.performance-mode", "LowLatency")
            driver = lib.new_fluid_audio_driver(settings, synth) ?: continue
            driverName = name
            return true
        }
        return false
    }

    /** Gives the audio output back, until [openOutput]: time stands still meanwhile. */
    fun closeOutput() {
        driver?.let(lib::delete_fluid_audio_driver)
        driver = null
        driverName = null
    }

    override fun play(sounds: List<Sound>, swells: List<Swell>, marksMs: List<Double>, onMark: (Int) -> Unit, onDone: () -> Unit) {
        stop()
        val gen = generation
        for (s in sounds.distinctBy { it.channel }) {
            if (s.channel != PERCUSSION) lib.fluid_synth_program_change(synth, s.channel, s.program)
            lib.fluid_synth_cc(synth, s.channel, PAN, s.pan)
            lib.fluid_synth_cc(synth, s.channel, REVERB, REVERB_LEVEL)
            lib.fluid_synth_cc(synth, s.channel, EXPRESSION, 127)
        }
        val start = lib.fluid_sequencer_get_tick(sequencer) + LEAD
        zero = start
        fun at(ms: Double) = start + ms.roundToInt()
        // A swell comes just before the notes of the same moment, so that they start at its level.
        for (s in swells) {
            lib.fluid_event_control_change(event, s.channel, EXPRESSION.toShort(), s.level)
            send(at(s.atMs) - 1)
        }
        for (s in separate(sounds)) {
            lib.fluid_event_noteon(event, s.channel, s.midi.toShort(), s.velocity.toShort())
            send(at(s.atMs))
            lib.fluid_event_noteoff(event, s.channel, s.midi.toShort())
            send(maxOf(at(s.atMs), at(s.atMs + s.durationMs) - 1))
        }
        val end = maxOf(sounds.maxOfOrNull { it.atMs + it.durationMs } ?: 0.0, marksMs.lastOrNull() ?: 0.0)
        var next = 0
        watch = timer.scheduleWithFixedDelay({
            val now = tick()?.let { it - start } ?: return@scheduleWithFixedDelay
            while (next < marksMs.size && marksMs[next] <= now) {
                val i = next++
                deliver.execute { if (gen == generation) onMark(i) }
            }
            if (now > end) {
                deliver.execute { if (gen == generation) { finish(); onDone() } }
                throw DONE // ends the repetition
            }
        }, 0, WATCH_MS, TimeUnit.MILLISECONDS)
    }

    private fun send(time: Int) { lib.fluid_sequencer_send_at(sequencer, event, time, 1) }

    private fun finish() {
        generation++
        zero = null
        watch?.cancel(false)
        watch = null
    }

    override fun stop() {
        finish()
        lib.fluid_sequencer_remove_events(sequencer, ANY, ANY, -1)
        for (ch in 0 until CUE_CHANNEL) lib.fluid_synth_all_notes_off(synth, ch)
    }

    override fun positionMs(): Double? = zero?.let { z -> maxOf(0, (tick() ?: z) - z).toDouble() }

    /** The watching thread may ask while [close] runs, hence the lock. */
    @Synchronized private fun tick(): Int? = if (closed) null else lib.fluid_sequencer_get_tick(sequencer)

    override fun cue(cue: Cue) {
        // Percussion sounds: wood blocks and a closed hi-hat, short and distinct from the music.
        val (key, velocity) = when (cue) {
            Cue.EDGE -> 77 to 100
            Cue.REST -> 42 to 60
            Cue.PAGE -> 76 to 90
        }
        lib.fluid_synth_noteon(synth, CUE_CHANNEL, key, velocity)
        timer.schedule({ cueOff(key) }, 150, TimeUnit.MILLISECONDS)
    }

    @Synchronized private fun cueOff(key: Int) { if (!closed) lib.fluid_synth_noteoff(synth, CUE_CHANNEL, key) }

    /** The next [frames] of sound, left and right alternating. Only without an audio output. */
    fun render(frames: Int): FloatArray {
        check(driver == null) { "the audio output already takes the sound" }
        return FloatArray(2 * frames).also { lib.fluid_synth_write_float(synth, frames, it, 0, 2, it, 1, 2) }
    }

    override fun close() {
        finish()
        timer.shutdownNow()
        synchronized(this) {
            if (closed) return
            closed = true
            driver?.let(lib::delete_fluid_audio_driver)
            lib.delete_fluid_event(event)
            lib.delete_fluid_sequencer(sequencer)
            lib.delete_fluid_synth(synth)
            lib.delete_fluid_settings(settings)
        }
    }

    companion object {
        const val SAMPLE_RATE = 48000
        /** Loud enough, without saturating in full chords. */
        private const val GAIN = 1.0
        /** Before the first note, in ms: time to schedule it. */
        private const val LEAD = 10
        private const val WATCH_MS = 5L
        private const val ANY: Short = -1
        private const val DRUMS = 1
        private const val PERCUSSION = 9
        private const val CUE_CHANNEL = 16
        private const val PAN = 10
        private const val EXPRESSION = 11
        private const val REVERB = 91
        private const val REVERB_LEVEL = 50
        private val DONE = object : RuntimeException("done") { override fun fillInStackTrace() = this }

        /**
         * One key of one channel can only sound once: a note ends where the same one starts again,
         * and the same note at the same moment (a unison of two hands) sounds once, as the longest
         * and the loudest.
         */
        internal fun separate(sounds: List<Sound>): List<Sound> =
            sounds.groupBy { it.channel to it.midi }.values.flatMap { same ->
                val single = same.groupBy { it.atMs }.toSortedMap().values.map { u ->
                    u.first().copy(durationMs = u.maxOf { it.durationMs }, velocity = u.maxOf { it.velocity })
                }
                single.mapIndexed { i, s ->
                    val next = single.getOrNull(i + 1)?.atMs ?: Double.MAX_VALUE
                    s.copy(durationMs = minOf(s.durationMs, next - s.atMs))
                }
            }.sortedBy { it.atMs }
    }
}

class FluidSynthException(message: String) : Exception(message)
