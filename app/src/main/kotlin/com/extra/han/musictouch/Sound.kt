package com.extra.han.musictouch

import android.content.Context
import org.musictouch.core.Cue
import org.musictouch.core.Sound
import org.musictouch.core.Swell
import org.musictouch.core.Synth
import org.musictouch.synth.FluidSynth
import java.io.File
import java.util.concurrent.Executor
import kotlin.concurrent.thread

/**
 * FluidSynth with the bank of the APK, opened in the background: until then nothing sounds, and a
 * play ends at once. The audio output is held only between [claim] and [release].
 */
class LateSynth(private val context: Context, private val main: Executor, private val log: SessionLog, private val onFailed: () -> Unit) : Synth {
    private var synth: FluidSynth? = null
    private var claimed = false
    private var closed = false

    init {
        thread(name = "open synth") {
            try {
                val t0 = System.nanoTime()
                val s = FluidSynth(bank(), emptyList(), main)
                log.line("sound: bank ready in ${(System.nanoTime() - t0) / 1_000_000} ms")
                main.execute { if (closed) s.close() else { synth = s; if (claimed) open(s) } }
            } catch (e: Throwable) { // a missing library is an Error
                log.line("sound: FAILED, $e")
                main.execute(onFailed)
            }
        }
    }

    /** FluidSynth reads the bank from a file: it is copied out of the APK the first time. */
    private fun bank(): File {
        val file = File(context.filesDir, BANK)
        val size = context.assets.openFd(BANK).use { it.length }
        if (file.length() != size) {
            val part = File(context.filesDir, "$BANK.part")
            context.assets.open(BANK).use { from -> part.outputStream().use { from.copyTo(it) } }
            check(part.length() == size && part.renameTo(file)) { "bank not copied" }
            log.line("sound: bank copied")
        }
        return file
    }

    private fun open(s: FluidSynth) {
        if (s.openOutput(listOf("oboe", "opensles"))) log.line("sound: output ${s.driverName}")
        else { log.line("sound: no output"); onFailed() }
    }

    fun claim() { claimed = true; synth?.let(::open) }
    fun release() { claimed = false; synth?.let { it.stop(); it.closeOutput() } }
    fun close() { closed = true; synth?.close(); synth = null }

    override fun play(sounds: List<Sound>, swells: List<Swell>, marksMs: List<Double>, onMark: (Int) -> Unit, onDone: () -> Unit) {
        synth?.play(sounds, swells, marksMs, onMark, onDone) ?: main.execute(onDone)
    }
    override fun stop() { synth?.stop() }
    override fun cue(cue: Cue) { synth?.cue(cue) }
    override fun positionMs(): Double? = synth?.positionMs()

    private companion object { const val BANK = "GeneralUser-GS.sf2" }
}
