package com.extra.han.musictouch

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import dev.emassey0135.braillesense.han.HanOutput
import dev.emassey0135.braillesense.han.IHanOutputService
import org.musictouch.core.BrailleLine
import org.musictouch.core.Speech
import java.util.concurrent.Executors

/**
 * The Braille line and the device's speech, through its output service, used only between [claim]
 * and [release]. Every call is made in order on one thread, so that a slow service never holds a
 * key. What was shown or said last while the service was away is sent when it comes.
 *
 * The service's active switch is for the whole device: it is only ever set on.
 */
class HanOutputPort(private val context: Context, private val log: SessionLog, private val onMeasured: (Int) -> Unit) : BrailleLine, Speech {
    @Volatile override var width = 32; private set
    /** False where there is no such service: not a BrailleSense. */
    var available = false; private set

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "output") }
    private val token = Binder()
    /** Held around every use of the device's line, so that nothing of ours lands after [release]. */
    private val claim = Any()
    @Volatile private var claimed = false
    @Volatile private var service: IHanOutputService? = null
    private var measured = false
    @Volatile private var cells: ByteArray? = null
    @Volatile private var unsaid: String? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            log.line("output: connected")
            val s = IHanOutputService.Stub.asInterface(binder)
            service = s
            worker.execute {
                attempt("register") { s.register(token) }
                take()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) { service = null; log.line("output: disconnected") }

        override fun onBindingDied(name: ComponentName) { log.line("output: died, binding again"); service = null; context.unbindService(this); bind() }
    }

    fun bind() {
        val intent = Intent("com.jawon.han.output.ACTION_HAN_OUTPUT")
            .setClassName("com.jawon.han.accessibility", "com.jawon.han.output.HanOutputService")
        available = try { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) } catch (e: Exception) { log.line("output: $e"); false }
        log.line("output: service ${if (available) "found" else "absent"}")
    }

    fun claim() {
        claimed = true
        worker.execute { take() }
    }

    /** At once, on the caller's thread: the next app may write as soon as this returns. */
    fun release() = synchronized(claim) {
        claimed = false
        unsaid = null
        service?.let { s -> attempt("stop speech") { s.stopTTS() } }
        Unit
    }

    fun close() {
        release()
        service?.let { s -> attempt("unregister") { s.unregister(token) } }
        worker.shutdown()
        if (available) runCatching { context.unbindService(connection) }
    }

    override fun show(cells: ByteArray) {
        this.cells = cells.copyOf()
        use("cells") { sendCells(it) }
    }

    override fun say(text: String) {
        unsaid = text
        use("speech") { sendSpeech(it) }
    }

    override fun stop() {
        unsaid = null
        use("stop speech") { it.stopTTS() }
    }

    private fun take() = synchronized(claim) {
        val s = service ?: return@synchronized
        if (!claimed) return@synchronized
        attempt("take") {
            s.setActiveOutputService(true)
            if (!measured) measure(s)
            log.line("output: taken, speech status ${s.ttsStatus}, last answer to switch ${s.activeOutputService}")
            s.brailleCursorType(0)
            s.brailleCursorBlinkOn(false)
            sendCells(s)
            sendSpeech(s)
        }
    }

    /** The line's width: how many lines the service wraps a long word onto. */
    private fun measure(s: IHanOutputService) {
        val long = 1600
        s.displayBrailleWordWrap("x".repeat(long), true)
        var lines = 0
        for (i in 0 until 40) {
            lines = s.brailleTotalCellLine
            if (lines > 1) break
            Thread.sleep(50)
        }
        val w = if (lines > 0) long / lines else 0
        log.line("output: line measured, $lines lines, so $w cells")
        measured = true
        if (w in 8..80 && w != width) { width = w; onMeasured(w) }
    }

    private fun sendCells(s: IHanOutputService) {
        val c = cells ?: return
        s.displayRawBraille(c)
        s.brailleCursorPos(-1) // the line draws its own cursor
    }

    private fun sendSpeech(s: IHanOutputService) {
        val text = unsaid ?: return
        unsaid = null
        s.stopTTS()
        // Mode 1 plays; an empty Braille text leaves the cells alone, as far as is known.
        val answer = s.displayAndPlayTTS(1, HanOutput(text, text, "", ""), false, false, false, -1, -1, -1, -1, null)
        if (answer != 0) log.line("speech: answered $answer")
        sendCells(s)
    }

    private fun use(what: String, action: (IHanOutputService) -> Unit) {
        if (!claimed || worker.isShutdown) return
        worker.execute { synchronized(claim) { service?.let { s -> if (claimed) attempt(what) { action(s) } } } }
    }

    private fun attempt(what: String, action: () -> Unit) = try { action() } catch (e: Exception) { log.line("$what FAILED: $e") }
}
