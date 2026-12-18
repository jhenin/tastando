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
class MidiSynth(banks: List<File> = SOUNDBANKS) : Synth, AutoCloseable {
    /** The sound bank in use, or null for the JDK's own small one. */
    var soundbank: File? = null; private set

    private val synth: Synthesizer? = try {
        MidiSystem.getSynthesizer().also { s ->
            s.open()
            banks.firstOrNull { it.canRead() }?.let { f ->
                try {
                    val bank = MidiSystem.getSoundbank(f)
                    s.unloadAllInstruments(s.defaultSoundbank)
                    s.loadAllInstruments(bank)
                    soundbank = f
                } catch (e: Exception) {
                    System.err.println("Sound bank ${f.path} not loaded: ${e.message}")
                }
            }
            if (soundbank?.name != BANK.name) {
                System.err.println("${BANK.name} not found: run tools/fetch-soundfont.sh to hear what the device will play.")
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

    /** When the current play's time zero sounds, in [System.nanoTime], or null when nothing plays. */
    @Volatile private var zeroNanos: Long? = null

    override fun positionMs(): Double? = zeroNanos?.let { maxOf(0.0, (System.nanoTime() - it) / 1e6) }

    override fun play(sounds: List<Sound>, marksMs: List<Double>, onMark: (Int) -> Unit, onDone: () -> Unit) {
        stop()
        val gen = generation
        val lead = 30.0 // a little time to schedule everything before the first note
        zeroNanos = System.nanoTime() + (lead * 1e6).toLong()
        for (s in sounds.distinctBy { it.channel }) {
            if (s.channel != 9) send(ShortMessage.PROGRAM_CHANGE, s.channel, s.program, 0)
            send(ShortMessage.CONTROL_CHANGE, s.channel, PAN, s.pan)
            send(ShortMessage.CONTROL_CHANGE, s.channel, REVERB, REVERB_LEVEL)
        }
        synchronized(pending) {
            for (s in sounds) {
                at(lead + s.atMs) { noteOn(s.channel, s.midi, s.velocity) }
                at(lead + s.atMs + s.durationMs) { noteOff(s.channel, s.midi) }
            }
            marksMs.forEachIndexed { i, ms -> at(lead + ms) { onSwing(gen) { onMark(i) } } }
            val end = sounds.maxOfOrNull { it.atMs + it.durationMs } ?: 0.0
            at(lead + maxOf(end, marksMs.lastOrNull() ?: 0.0) + 10) { onSwing(gen) { zeroNanos = null; onDone() } }
        }
    }

    override fun stop() {
        generation++
        zeroNanos = null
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
        private const val PAN = 10
        private const val REVERB = 91
        private const val REVERB_LEVEL = 50

        /**
         * GeneralUser GS, the bank the device app will ship (fetched by tools/fetch-soundfont.sh),
         * looked for from the project root or a module folder; then the system's banks as fallbacks.
         */
        val BANK = File("sounds/GeneralUser-GS.sf2")
        val SOUNDBANKS: List<File> = listOf(BANK, File("..", BANK.path)) + listOf(
            "/usr/share/sounds/sf2/FluidR3_GM.sf2",
            "/usr/share/sounds/sf2/default-GM.sf2",
            "/usr/share/sounds/sf2/TimGM6mb.sf2",
        ).map(::File)
    }
}
