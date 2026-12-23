package com.extra.han.musictouch

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import org.musictouch.core.BrailleLine
import org.musictouch.core.Command
import org.musictouch.core.DeviceKey
import org.musictouch.core.Explorer
import org.musictouch.core.FrenchWords
import org.musictouch.core.MusicXmlReader
import org.musictouch.core.Speech
import org.musictouch.core.Words
import java.util.Locale
import java.util.concurrent.Executor

/**
 * Music Touch on the BrailleSense: the device's keys into the [Explorer], and its line, speech and
 * sound out. The device is the app's only while it is resumed with the window's focus: something
 * drawn over it (the task list, the options) takes the focus and needs the keys.
 */
class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val onMain = Executor { main.post(it) }

    private lateinit var log: SessionLog
    private lateinit var words: Words
    private lateinit var keys: HanKeys
    private lateinit var output: HanOutputPort
    private var androidSpeech: AndroidSpeech? = null
    private lateinit var sound: LateSynth
    private lateinit var media: MediaButtons
    private lateinit var explorer: Explorer
    private lateinit var updater: Updater
    private lateinit var cellsView: TextView
    private lateinit var textView: TextView

    private var resumed = false
    private var focused = false
    /** Whether the device is the app's now. Read on the binder thread too. */
    @Volatile private var holding = false

    private var scoreIndex = -1
    private var shown = ByteArray(0)
    private var lastKey = ""
    private var lastLogged = ""

    // ---- life cycle ----

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        log = SessionLog(this)
        logCrashes()
        describeDevice()
        words = FrenchWords.forLanguage(Locale.getDefault().language)
        // For a sighted person nearby. The device's screen reader must not read it over the app.
        cellsView = TextView(this).apply { setSingleLine() }
        textView = TextView(this).apply { textSize = 22f }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(cellsView)
            addView(textView)
        })

        output = HanOutputPort(this, log) { main.post { explorer.lineChanged() } }
        keys = HanKeys(this, log, ::onBrailleAnswer)
        media = MediaButtons(this, log) { e -> onMediaEvent("session", e) }
        sound = LateSynth(this, onMain, log) { explorer.announce(words.noSound()) }
        output.bind()
        if (!output.available) androidSpeech = AndroidSpeech(this, words.language, log)
        val line = object : BrailleLine {
            override val width get() = output.width
            override fun show(cells: ByteArray) { shown = cells.copyOf(); output.show(cells) }
        }
        explorer = Explorer(line, sound, androidSpeech ?: output as Speech, words, onOpenRequest = ::openNext, onUpdateRequest = { updater.press() })
        updater = Updater(this, onMain, words, log) { if (holding) explorer.announce(it) }
        explorer.addListener(::refresh)
        openNext()
        if (BuildConfig.DEBUG) takeTestChords()
    }

    override fun onResume() { super.onResume(); resumed = true; settle() }

    override fun onPause() { resumed = false; settle(); super.onPause() }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); focused = hasFocus; settle() }

    private fun settle() {
        val wanted = resumed && focused
        if (wanted == holding) return
        holding = wanted
        if (wanted) {
            log.line("in front")
            output.claim(); keys.claim(); media.claim(); sound.claim()
        } else {
            giveBack()
            if (explorer.playing) explorer.execute(Command.PLAY_PAUSE)
            sound.release()
            log.line("left")
        }
    }

    private fun giveBack() { keys.release(); output.release(); media.release() }

    override fun onDestroy() {
        receiver?.let(::unregisterReceiver)
        updater.close()
        keys.release(); output.close(); media.close(); sound.close(); androidSpeech?.close()
        log.line("closed")
        log.close()
        super.onDestroy()
    }

    /** A crash is written down, and must not leave the device's keys held. */
    private fun logCrashes() {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            log.line("CRASH in ${t.name}: ${e.stackTraceToString()}")
            holding = false
            runCatching { giveBack() }
            system?.uncaughtException(t, e)
        }
    }

    private fun describeDevice() {
        log.line("Music Touch ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) on ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, build ${Build.DISPLAY}, ${Build.SUPPORTED_ABIS.joinToString()}, ${Locale.getDefault()}")
        val codes = intArrayOf(
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_RECORD,
            KeyEvent.KEYCODE_BACK,
        )
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            val has = d.hasKeys(*codes).withIndex().filter { it.value }.joinToString(" ") { KeyEvent.keyCodeToString(codes[it.index]).removePrefix("KEYCODE_") }
            log.line("input device $id '${d.name}' keys: $has")
        }
    }

    // ---- scores ----

    /** The next of the scores in the APK; choosing a file comes later. */
    private fun openNext() {
        scoreIndex = (scoreIndex + 1) % SCORES.size
        val file = SCORES[scoreIndex]
        try {
            val t0 = System.nanoTime()
            val score = MusicXmlReader.read(assets.open(file).use { it.readBytes() })
            log.line("score: $file read in ${(System.nanoTime() - t0) / 1_000_000} ms, ${score.measures.size} bars, warnings ${score.warnings}")
            explorer.load(score, name = file.substringBeforeLast('.'))
        } catch (e: Exception) {
            log.line("score: $file FAILED, $e")
            explorer.loadFailed(e.message ?: "")
        }
    }

    // ---- keys ----

    /** On a binder thread: says at once whether the key is ours, and acts on the main thread. */
    private fun onBrailleAnswer(code: Int, value: Int, data: String?): Boolean {
        val key = DeviceKeys.chordOf(code, value, data)?.let(DeviceKeys::fromChord)
        val taken = holding && key != null && DeviceKeys.isOurs(key)
        log.line("KEY braille code=$code value=0x${Integer.toHexString(value)} data=$data: ${key ?: "unknown"}${if (taken) "" else ", left to the device"}")
        if (taken) main.post { if (holding) act(key) }
        return taken
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (BuildConfig.DEBUG && pcKeyboard.event(event)) return true
        val key = DeviceKeys.fromKeyCode(event.keyCode)
        logEvent("window", event, key)
        // Back does nothing: the Record button may send it, and must not close the app.
        if (key == null) return event.keyCode == KeyEvent.KEYCODE_BACK || super.dispatchKeyEvent(event)
        if (holding && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) act(key)
        return true
    }

    private fun onMediaEvent(from: String, event: KeyEvent) {
        val key = DeviceKeys.fromKeyCode(event.keyCode)
        logEvent(from, event, key)
        if (key != null && holding && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) act(key)
    }

    private fun logEvent(from: String, e: KeyEvent, key: DeviceKey?) = log.line(
        "KEY $from ${if (e.action == KeyEvent.ACTION_DOWN) "down" else "up"} ${KeyEvent.keyCodeToString(e.keyCode)} (${e.keyCode}) " +
            "scan=${e.scanCode} repeat=${e.repeatCount} device=${e.deviceId}: ${key ?: "unknown"}",
    )

    private fun act(key: DeviceKey) {
        lastKey = key.toString()
        if (key == DeviceKeys.EXIT) { finish(); return }
        explorer.press(key)
        log.line("  bar ${explorer.score?.measureAt(explorer.cursor)?.number} at ${explorer.cursor}, step ${explorer.step}, ${explorer.layerName()}, page ${explorer.page + 1}${if (explorer.playing) ", playing" else ""}")
        refresh()
    }

    // ---- screen ----

    private fun refresh() {
        if (explorer.lastSpoken != lastLogged) { lastLogged = explorer.lastSpoken; log.line("  says: $lastLogged") }
        val cells = shown.map { (0x2800 + (it.toInt() and 0xFF)).toChar() }.joinToString("")
        val paint = cellsView.paint
        // As large as fits across the screen.
        cellsView.setTextSize(TypedValue.COMPLEX_UNIT_PX, (paint.textSize * 0.97f * resources.displayMetrics.widthPixels / paint.measureText(cells).coerceAtLeast(1f)).coerceIn(8f, 80f))
        cellsView.text = cells
        textView.text = "${explorer.lastSpoken}\n\n$lastKey"
        if (explorer.playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ---- tests ----

    private var receiver: BroadcastReceiver? = null
    private val pcKeyboard = PcKeyboard(
        chord = { onBrailleAnswer(-1, 0, "0 0 $it") },
        media = { code -> onMediaEvent("PC", KeyEvent(KeyEvent.ACTION_DOWN, code)) },
    )

    /**
     * Debug builds only, for the emulator, which has no Braille keys:
     * `adb shell am broadcast -a musictouch.CHORD --ei chord 8192`, with a chord as the device sends it.
     */
    private fun takeTestChords() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                onBrailleAnswer(-1, 0, "0 0 ${intent.getIntExtra("chord", 0)}")
            }
        }
        registerReceiver(r, IntentFilter("musictouch.CHORD"), RECEIVER_EXPORTED_FLAG)
        receiver = r
    }

    private companion object {
        val SCORES = listOf("berceaux.mxl", "Victoria.mxl")
        const val RECEIVER_EXPORTED_FLAG = 2 // Context.RECEIVER_EXPORTED, named only since Android 13
    }
}
