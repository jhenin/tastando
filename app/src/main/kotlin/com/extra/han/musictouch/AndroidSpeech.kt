package com.extra.han.musictouch

import android.content.Context
import android.speech.tts.TextToSpeech
import org.musictouch.core.Speech
import java.util.Locale

/** Android's own speech, where the device's output service is absent. */
class AndroidSpeech(context: Context, language: String, log: SessionLog) : Speech {
    private var ready = false
    private var unsaid: String? = null
    private val tts: TextToSpeech = TextToSpeech(context) { status -> started(status, language, log) }

    private fun started(status: Int, language: String, log: SessionLog) {
        ready = status == TextToSpeech.SUCCESS
        log.line("Android speech: ${if (ready) "ready" else "failed, $status"}")
        if (!ready) return
        tts.language = Locale.forLanguageTag(language)
        unsaid?.let(::say)
    }

    override fun say(text: String) {
        if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "say") else unsaid = text
    }

    override fun stop() { unsaid = null; if (ready) tts.stop() }

    fun close() = tts.shutdown()
}
