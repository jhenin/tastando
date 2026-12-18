package com.extra.han.musictouch.probe

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.IInterface
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.ScrollView
import android.widget.TextView
import dev.emassey0135.braillesense.han.HanOutput
import dev.emassey0135.braillesense.han.IHanBrailleInputService
import dev.emassey0135.braillesense.han.IHanBrailleInputServiceCallback
import dev.emassey0135.braillesense.han.IHanOutputService
import org.musictouch.core.Frac
import org.musictouch.core.Layer
import org.musictouch.core.MusicXmlReader
import org.musictouch.core.Navigation
import org.musictouch.core.Timeline
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.sin

/**
 * Finds out what the BrailleSense 6 really gives an app: every key event, every chord from the
 * device's key service, every media button, the width of the line, whether raw dots (7 and 8
 * included) reach the cells, and whether the device's speech answers. Everything goes to the
 * screen, logcat and a file in Download. Each key is named aloud so that a blind tester knows it
 * was heard. Space with dots 1 3 5 6 (Z), or Home, leaves.
 *
 * Calls to the device's services follow the unofficial SDK's findings on the BrailleSense 7: keys
 * and display are taken only while the probe is in front, and the output service's active switch
 * is only ever set on.
 */
class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "probe-output") }
    private val french = Locale.getDefault().language == "fr"

    private lateinit var text: TextView
    private lateinit var scroll: ScrollView
    private lateinit var log: ProbeLog

    private var input: IHanBrailleInputService? = null
    private var output: IHanOutputService? = null
    private val token = Binder()
    @Volatile private var claimed = false
    private var width = 0
    private var showingDotTest = false
    private var session: MediaSession? = null
    private var tts: TextToSpeech? = null

    // ---- life cycle ----

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply { typeface = android.graphics.Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(false) }
        scroll = ScrollView(this).apply { addView(text); isFocusable = false }
        setContentView(scroll)
        log = ProbeLog(this) { line -> main.post { text.append(line + "\n"); scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) } } }
        log.line("Music Touch probe ${packageName}, log file Download/${log.fileName}")
        describeDevice()
        checkCore()
        bindOutput()
        startMediaSession()
        beep()
    }

    override fun onResume() {
        super.onResume()
        log.line("resumed")
        claim()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        log.line("window focus $hasFocus")
        if (hasFocus) claim() else release()
    }

    override fun onPause() {
        log.line("paused")
        release()
        super.onPause()
    }

    override fun onDestroy() {
        release()
        session?.release()
        tts?.shutdown()
        if (output != null) {
            worker.execute { runCatching { output?.unregister(token) } }
            runCatching { unbindService(connection) }
        }
        worker.shutdown()
        log.line("destroyed")
        log.close()
        super.onDestroy()
    }

    // ---- what the device is ----

    private fun describeDevice() {
        log.line("device ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}, ${Build.PRODUCT}), Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT}, build ${Build.DISPLAY}, locale ${Locale.getDefault()}")
        val mediaKeys = intArrayOf(
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_RECORD,
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_BACK,
        )
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            val has = d.hasKeys(*mediaKeys).withIndex().filter { it.value }.joinToString(" ") { short(mediaKeys[it.index]) }
            log.line("input device $id '${d.name}' sources 0x${Integer.toHexString(d.sources)} keyboard ${d.keyboardType} vendor ${d.vendorId} product ${d.productId} external ${d.isExternal} keys: $has")
        }
    }

    /** The music logic on Android: its XML parser is not the desktop's. */
    private fun checkCore() {
        for (name in listOf("little-waltz.musicxml", "Victoria.mxl")) {
            try {
                val t0 = System.nanoTime()
                val score = MusicXmlReader.read(assets.open(name).use { it.readBytes() })
                val ms = (System.nanoTime() - t0) / 1_000_000
                log.line("core: $name read in $ms ms, ${score.measures.size} bars, ${score.notes.size} notes, warnings ${score.warnings}")
            } catch (e: Throwable) {
                log.line("core: $name FAILED: $e")
            }
        }
    }

    // ---- the keys ----

    private val callback = object : IHanBrailleInputServiceCallback.Stub() {
        // On a binder thread. A chord that arrives once the probe has left is the device's.
        override fun onResponse(code: Int, value: Int, data: String?): Boolean {
            val taken = claimed
            main.post { chord(code, value, data, taken) }
            return taken
        }
    }

    private fun claim() {
        if (claimed) return
        claimed = true
        if (input == null) {
            val service = runCatching { getSystemService("han_brailleinput") }.getOrNull()
            log.line("han_brailleinput: ${service?.javaClass?.name ?: "none"}")
            val binder = (service as? IInterface)?.asBinder()
            if (binder != null) {
                try {
                    val s = IHanBrailleInputService.Stub.asInterface(binder)
                    s.registerCallback(callback)
                    input = s
                    log.line("key callback registered")
                } catch (e: Exception) {
                    log.line("registerCallback refused: $e")
                }
            }
        }
        worker.execute { takeOutput() }
    }

    private fun release() {
        if (!claimed) return
        claimed = false
        input?.let { s -> runCatching { s.unregisterCallback(callback) }.onFailure { log.line("unregisterCallback: $it") } }
        input = null
        output?.let { o -> runCatching { o.stopTTS() } }
        tts?.stop()
    }

    private fun chord(code: Int, value: Int, data: String?, taken: Boolean) {
        val names = Chords.names(value, french)
        log.line("CHORD code=$code value=0x${Integer.toHexString(value)} data=$data taken=$taken: ${names.joinToString(", ")}")
        if (!taken) return
        when {
            Chords.isExit(value) -> { say(if (french) "Au revoir" else "Goodbye"); finish() }
            Chords.isEnter(value) -> { say(names.joinToString(", ")); toggleCells() }
            else -> say(names.ifEmpty { listOf("code $code") }.joinToString(", "))
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val device = event.device
        log.line(
            "KEY ${if (event.action == KeyEvent.ACTION_DOWN) "down" else if (event.action == KeyEvent.ACTION_UP) "up" else "action ${event.action}"} " +
                "${KeyEvent.keyCodeToString(event.keyCode)} (${event.keyCode}) scan=${event.scanCode} repeat=${event.repeatCount} " +
                "meta=0x${Integer.toHexString(event.metaState)} flags=0x${Integer.toHexString(event.flags)} " +
                "source=0x${Integer.toHexString(event.source)} device=${event.deviceId} '${device?.name}'",
        )
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val code = event.keyCode
            say(
                if (code in 272..303 || code in 352..391) {
                    val cell = if (code >= 352) code - 352 else code - 272
                    (if (french) "routine " else "routing ") + (cell + 1)
                } else {
                    short(code)
                },
            )
        }
        // Everything is the probe's, so that Back and the media buttons show what they send
        // instead of acting. Home still leaves, as does Space Z.
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        log.line("MOTION $event")
        return super.dispatchGenericMotionEvent(event)
    }

    private fun short(keyCode: Int) = KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").lowercase().replace('_', ' ')

    // ---- media buttons that skip the window ----

    /**
     * Media buttons may go to the media session that played last rather than to the window, so
     * the probe holds one, playing, and has played a beep.
     */
    private fun startMediaSession() {
        val s = MediaSession(this, "MusicTouchProbe")
        s.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                @Suppress("DEPRECATION")
                val e = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                log.line("MEDIA SESSION ${e?.let { "${if (it.action == KeyEvent.ACTION_DOWN) "down" else "up"} ${KeyEvent.keyCodeToString(it.keyCode)} (${it.keyCode}) scan=${it.scanCode} device=${it.deviceId}" }}")
                if (e != null && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) say((if (french) "session " else "session ") + short(e.keyCode))
                return true
            }
        })
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        s.setPlaybackState(PlaybackState.Builder().setActions(actions).setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        s.isActive = true
        session = s
        log.line("media session active")
    }

    /** A short tone: the sound path works, and the probe is the app that played last. */
    private fun beep() {
        val rate = 44100
        val samples = ShortArray(rate / 4) { i ->
            val fade = minOf(1.0, minOf(i, rate / 4 - i) / 400.0)
            (sin(2 * PI * 660 * i / rate) * 6000 * fade).toInt().toShort()
        }
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            main.postDelayed({ track.release() }, 1000)
            log.line("beep played (AudioTrack, ${track.sampleRate} Hz)")
        } catch (e: Exception) {
            log.line("beep FAILED: $e")
        }
    }

    // ---- speech and cells ----

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val o = IHanOutputService.Stub.asInterface(binder)
            output = o
            log.line("output service connected: $name")
            worker.execute {
                runCatching { o.register(token) }.onFailure { log.line("output register: $it") }
                takeOutput()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            output = null
            log.line("output service disconnected")
        }
    }

    private fun bindOutput() {
        val intent = Intent("com.jawon.han.output.ACTION_HAN_OUTPUT")
            .setClassName("com.jawon.han.accessibility", "com.jawon.han.output.HanOutputService")
        val bound = runCatching { bindService(intent, connection, BIND_AUTO_CREATE) }
        log.line("output service bind: ${bound.getOrElse { it.toString() }}")
        if (bound.getOrNull() != true) {
            // Not a BrailleSense: Android's own speech, so the probe can be tried on any phone.
            tts = TextToSpeech(this) { status -> log.line("Android speech: ${if (status == TextToSpeech.SUCCESS) "ready" else "failed $status"}"); intro() }
        }
    }

    /** On the worker: speech and cells are ours while in front. Only ever switched on. */
    private fun takeOutput() {
        val o = output ?: return
        if (!claimed) return
        try {
            o.setActiveOutputService(true)
            if (width == 0) width = measure(o)
            log.line("output: active ${o.activeOutputService}, cell lines ${o.brailleCellLine}/${o.brailleTotalCellLine}, TTS status ${o.ttsStatus}, engine ${o.ttsEngineType}, top ${o.topPackageName}")
            showCells(o)
            main.post { intro() }
        } catch (e: Exception) {
            log.line("output FAILED: $e")
        }
    }

    /** The line's width, as the SDK measures it: how many lines a long word wraps onto. */
    private fun measure(o: IHanOutputService): Int {
        val probe = 1600
        o.displayBrailleWordWrap("x".repeat(probe), true)
        var lines = 0
        for (i in 0 until 40) {
            lines = o.brailleTotalCellLine
            if (lines > 1) break
            Thread.sleep(50)
        }
        val w = if (lines > 0) probe / lines else 0
        log.line("display measured: $lines lines for $probe cells, so $w cells")
        return if (w in 8..80) w else 32
    }

    private fun toggleCells() {
        showingDotTest = !showingDotTest
        worker.execute { output?.let { showCells(it) } }
    }

    /**
     * Either a real line of the time map (the waltz's first page, cursor on dots 7-8), or a dot
     * test: cell 1 dot 1 alone, cell 2 dot 2 alone, up to cell 8 dot 8, then all eight dots.
     */
    private fun showCells(o: IHanOutputService) {
        val cells = if (showingDotTest) {
            ByteArray(width) { i -> if (i < 8) (1 shl i).toByte() else if (i == 9) 0xFF.toByte() else 0 }
        } else {
            try {
                val score = MusicXmlReader.read(assets.open("little-waltz.musicxml").use { it.readBytes() })
                Timeline(Navigation(score), width, Timeline.DEFAULT_SCALE).render(0, Layer.All, Frac.ZERO)
            } catch (e: Throwable) {
                log.line("time map FAILED: $e")
                ByteArray(width)
            }
        }
        o.displayRawBraille(cells)
        o.brailleCursorPos(-1)
        log.line("cells (${if (showingDotTest) "dot test" else "waltz, page 1"}): " + cells.joinToString(" ") { dots(it.toInt() and 0xFF) })
    }

    private fun dots(bits: Int) = if (bits == 0) "-" else (1..8).filter { bits and (1 shl (it - 1)) != 0 }.joinToString("")

    private var introduced = false

    private fun intro() {
        if (introduced) return
        introduced = true
        say(
            if (french) {
                "Sonde Music Touch. Appuyez sur chaque touche une fois, lentement : les quatre touches de défilement, " +
                    "les cinq boutons de la tranche avant, quelques touches de routine, espace avec des points, entrée. " +
                    "Chaque touche est nommée. Entrée change les points affichés. Espace Z, ou la touche d'accueil, quitte. " +
                    "Tout est écrit dans le dossier Téléchargements."
            } else {
                "Music Touch probe. Press each key once, slowly: the four scroll keys, the five buttons on the front edge, " +
                    "a few routing keys, space with dots, enter. Each key is named. Enter changes the dots shown. " +
                    "Space Z, or Home, leaves. Everything is written to the Download folder."
            },
        )
    }

    private fun say(words: String) {
        val o = output
        if (o != null) {
            worker.execute {
                if (!claimed) return@execute
                try {
                    o.stopTTS()
                    val r = o.displayAndPlayTTS(1, HanOutput(words, words, "", ""), false, false, false, -1, -1, -1, -1, null)
                    if (r != 0) log.line("speech answered $r")
                } catch (e: Exception) {
                    log.line("speech FAILED: $e")
                }
            }
        } else {
            tts?.speak(words, TextToSpeech.QUEUE_FLUSH, null, "probe")
        }
    }
}
