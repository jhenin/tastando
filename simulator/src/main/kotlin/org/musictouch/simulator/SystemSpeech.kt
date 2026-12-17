package org.musictouch.simulator

import org.musictouch.core.Speech
import java.util.concurrent.Executors

/**
 * [Speech] through Speech Dispatcher's `spd-say`, if installed. Either way the text is also kept
 * for the developer panel, so the simulator works silently too.
 */
class SystemSpeech(private val language: String = "en") : Speech {
    private val command = listOf("/usr/bin/spd-say", "/usr/local/bin/spd-say").firstOrNull { java.io.File(it).canExecute() }
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "speech").apply { isDaemon = true } }

    val available: Boolean get() = command != null

    override fun say(text: String) {
        val cmd = command ?: return
        worker.execute {
            run(listOf(cmd, "--stop"))
            run(listOf(cmd, "--language", language, "--priority", "text", text))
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
