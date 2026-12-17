package org.musictouch.simulator

import org.musictouch.core.Speech
import java.util.concurrent.Executors

/**
 * [Speech] through Speech Dispatcher's `spd-say`, if installed. Either way the text is also kept
 * for the developer panel, so the simulator works silently too.
 *
 * Uses the first of [preferred] voice engines that the speech server offers (SVOX Pico, Android's
 * former built-in voice, sounds closer to a phone than espeak-ng), otherwise the server's default.
 */
class SystemSpeech(
    private val language: String = "en",
    preferred: List<String> = listOf("pico"),
) : Speech {
    private val command = listOf("/usr/bin/spd-say", "/usr/local/bin/spd-say").firstOrNull { java.io.File(it).canExecute() }
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "speech").apply { isDaemon = true } }

    val available: Boolean get() = command != null

    /** The voice engine in use, or null for the server's default. */
    val module: String? = command?.let { cmd -> modules(cmd).let { offered -> preferred.firstOrNull { it in offered } } }

    private fun modules(cmd: String): Set<String> = try {
        val p = ProcessBuilder(cmd, "--list-output-modules").redirectErrorStream(true).start()
        val lines = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        lines.drop(1).map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    override fun say(text: String) {
        val cmd = command ?: return
        worker.execute {
            run(listOf(cmd, "--stop"))
            val engine = module?.let { listOf("--output-module", it) }.orEmpty()
            run(listOf(cmd) + engine + listOf("--language", language, "--priority", "text", text))
        }
    }

    override fun stop() {
        val cmd = command ?: return
        worker.execute { run(listOf(cmd, "--stop")) }
    }

    private fun run(args: List<String>) {
        try {
            // The text is one argument: no shell is involved.
            ProcessBuilder(args).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
        } catch (_: Exception) {
        }
    }
}
