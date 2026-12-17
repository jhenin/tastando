package org.musictouch.simulator

import org.musictouch.core.Cue
import org.musictouch.core.Sound
import org.musictouch.core.Synth
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.sound.midi.MidiSystem
import javax.sound.midi.Receiver
import javax.sound.midi.ShortMessage
import javax.sound.midi.Synthesizer
import javax.swing.SwingUtilities

/**
 * [Synth] on the JDK's own MIDI synthesiser. Notes are timed on a scheduler thread; marks and
 * the end are reported on the Swing thread, and only if no newer [play] or [stop] came since.
 */
class MidiSynth : Synth, AutoCloseable {
    private val synth: Synthesizer? = try {
        MidiSystem.getSynthesizer().also { s ->
            s.open()
            SOUNDBANKS.map(::File).firstOrNull { it.canRead() }?.let { f ->
                try {
                    val bank = MidiSystem.getSoundbank(f)
                    s.unloadAllInstruments(s.defaultSoundbank)
                    s.loadAllInstruments(bank)
                } catch (e: Exception) {
                    System.err.println("Sound bank ${f.path} not loaded: ${e.message}")
                }
            }
        }
    } catch (e: Exception) {
        System.err.println("No MIDI synthesiser, playing silently: ${e.message}")
        null
    }
    private val out: Receiver? = synth?.receiver
    private val scheduler = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "midi").apply { isDaemon = true } }
    private val pending = ArrayList<ScheduledFuture<*>>()

    /** Changed by every play and stop, on the Swing thread. */
    @Volatile private var generation = 0
    private val sounding = HashSet<Pair<Int, Int>>()

    override fun play(sounds: List<Sound>, marksMs: List<Double>, onMark: (Int) -> Unit, onDone: () -> Unit) {
        stop()
        val gen = generation
        val lead = 30.0 // a little time to schedule everything before the first note
        sounds.map { it.channel to it.program }.distinct().forEach { (ch, prog) -> if (ch != 9) send(ShortMessage.PROGRAM_CHANGE, ch, prog, 0) }
        synchronized(pending) {
            for (s in sounds) {
                at(lead + s.atMs) { noteOn(s.channel, s.midi, s.velocity) }
                at(lead + s.atMs + s.durationMs) { noteOff(s.channel, s.midi) }
            }
            marksMs.forEachIndexed { i, ms -> at(lead + ms) { onSwing(gen) { onMark(i) } } }
            val end = sounds.maxOfOrNull { it.atMs + it.durationMs } ?: 0.0
            at(lead + maxOf(end, marksMs.lastOrNull() ?: 0.0) + 10) { onSwing(gen) { onDone() } }
        }
    }

    override fun stop() {
        generation++
        synchronized(pending) {
            pending.forEach { it.cancel(false) }
            pending.clear()
        }
        scheduler.execute { allOff() }
    }

    override fun cue(cue: Cue) {
        // Percussion channel: wood blocks and a closed hi-hat, short and distinct from the music.
        val (note, velocity) = when (cue) {
            Cue.EDGE -> 77 to 100
            Cue.REST -> 42 to 60
            Cue.PAGE -> 76 to 90
        }
        scheduler.execute { send(ShortMessage.NOTE_ON, CUE_CHANNEL, note, velocity) }
        scheduler.schedule({ send(ShortMessage.NOTE_OFF, CUE_CHANNEL, note, 0) }, 150, TimeUnit.MILLISECONDS)
    }

    private fun at(ms: Double, action: () -> Unit) {
        pending += scheduler.schedule(action, (ms * 1000).toLong(), TimeUnit.MICROSECONDS)
    }

    private fun onSwing(gen: Int, action: () -> Unit) =
        SwingUtilities.invokeLater { if (gen == generation) action() }

    private fun noteOn(ch: Int, midi: Int, velocity: Int) {
        if (ch to midi in sounding) noteOff(ch, midi)
        sounding += ch to midi
        send(ShortMessage.NOTE_ON, ch, midi, velocity)
    }

    private fun noteOff(ch: Int, midi: Int) {
        if (sounding.remove(ch to midi)) send(ShortMessage.NOTE_OFF, ch, midi, 0)
    }

    private fun allOff() {
        for ((ch, midi) in sounding.toList()) send(ShortMessage.NOTE_OFF, ch, midi, 0)
        sounding.clear()
    }

    private fun send(command: Int, ch: Int, a: Int, b: Int) {
        try { out?.send(ShortMessage(command, ch, a, b), -1) } catch (_: Exception) { }
    }

    override fun close() {
        stop()
        scheduler.shutdown()
        synth?.close()
    }

    companion object {
        private const val CUE_CHANNEL = 9
        private val SOUNDBANKS = listOf("/usr/share/sounds/sf2/default-GM.sf2", "/usr/share/sounds/sf2/FluidR3_GM.sf2", "/usr/share/sounds/sf2/TimGM6mb.sf2")
    }
}
