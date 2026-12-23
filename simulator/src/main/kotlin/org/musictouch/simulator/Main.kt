package org.musictouch.simulator

import org.musictouch.core.Command
import org.musictouch.core.Describer
import org.musictouch.core.Explorer
import org.musictouch.core.MusicXmlException
import org.musictouch.core.MusicXmlReader
import org.musictouch.core.FrenchWords
import org.musictouch.core.Cue
import org.musictouch.core.Sound
import org.musictouch.core.Swell
import org.musictouch.core.Synth
import org.musictouch.synth.FluidSynth
import org.musictouch.synth.FluidSynthException
import java.awt.BorderLayout
import java.awt.Font
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import javax.swing.ButtonGroup
import javax.swing.JCheckBoxMenuItem
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JMenu
import javax.swing.JMenuBar
import javax.swing.JMenuItem
import javax.swing.JOptionPane
import javax.swing.JRadioButtonMenuItem
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.KeyStroke
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

/**
 * Arguments: `[--lang fr|en] [score file]`. Like the app, which follows the device's language,
 * the simulator follows the system's; `--lang` or `MUSIC_TOUCH_LANG` override it for tests.
 */
fun main(args: Array<String>) {
    var language = System.getenv("MUSIC_TOUCH_LANG") ?: java.util.Locale.getDefault().language
    var file: File? = null
    val it = args.iterator()
    while (it.hasNext()) {
        when (val a = it.next()) {
            "--lang" -> language = if (it.hasNext()) it.next() else language
            else -> file = File(a)
        }
    }
    SwingUtilities.invokeLater { Simulator(file, language).show() }
}

/** GeneralUser GS, the bank the device app will ship (fetched by tools/fetch-soundfont.sh). */
private val BANK = File("sounds/GeneralUser-GS.sf2")

/** Where a bank is looked for: from the project root or a module folder, then the system's. */
internal val SOUNDBANKS: List<File> = listOf(BANK, File("..", BANK.path)) + listOf(
    "/usr/share/sounds/sf2/FluidR3_GM.sf2",
    "/usr/share/sounds/sf2/default-GM.sf2",
    "/usr/share/sounds/sf2/TimGM6mb.sf2",
).map(::File)

/** FluidSynth, as on the device, or silence if it cannot run. */
private fun openSynth(): Synth {
    val bank = SOUNDBANKS.firstOrNull { it.canRead() }
    try {
        if (bank == null) throw FluidSynthException("no sound bank: run tools/fetch-soundfont.sh")
        if (bank.name != BANK.name) {
            System.err.println("${BANK.name} not found: run tools/fetch-soundfont.sh to hear what the device will play.")
        }
        // ALSA first: it starts at once (and shares the card, through PipeWire); PulseAudio was slow to start.
        return FluidSynth(bank, listOf("alsa", "pulseaudio"), SwingUtilities::invokeLater)
    } catch (e: FluidSynthException) {
        System.err.println("No sound: ${e.message}.")
        return SilentSynth
    }
}

/** Plays nothing, and says at once that it is done. */
private object SilentSynth : Synth {
    override fun play(sounds: List<Sound>, swells: List<Swell>, marksMs: List<Double>, onMark: (Int) -> Unit, onDone: () -> Unit) =
        SwingUtilities.invokeLater(onDone)
    override fun stop() {}
    override fun cue(cue: Cue) {}
    override fun positionMs(): Double? = null
}

class Simulator(
    private val initial: File?, language: String = java.util.Locale.getDefault().language,
) {
    private val frame = JFrame("music-touch simulator: BrailleSense 6")
    private val synth = openSynth()
    private val words = FrenchWords.forLanguage(language)
    private val speech = SystemSpeech(words.language)
    private lateinit var view: DeviceView
    private val input = ChordInput { key -> explorer.press(key); view.repaint() }
    private val status = JTextArea(5, 80).apply {
        isEditable = false
        isFocusable = false
        font = Font(Font.MONOSPACED, Font.PLAIN, 13)
        lineWrap = true
        wrapStyleWord = true
    }
    private val statusPane = JScrollPane(status)
    private var lastDir: File? = initial?.parentFile ?: File("samples").takeIf { it.isDirectory }

    private val explorer: Explorer by lazy {
        Explorer(view.line, synth, speech, words, onOpenRequest = { SwingUtilities.invokeLater { chooseFile() } },
            onUpdateRequest = { explorer.announce(words.cannotCheckUpdate()) }) // only the app updates itself
    }

    fun show() {
        view = DeviceView(32, input)
        view.explorer = explorer
        view.reader = BrailleReader(words.language)
        explorer.addListener { updateStatus(); view.repaint() }

        frame.defaultCloseOperation = JFrame.DISPOSE_ON_CLOSE
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(e: WindowEvent) { (synth as? AutoCloseable)?.close(); System.exit(0) }
            override fun windowDeactivated(e: WindowEvent) { input.releaseAll(); view.repaint() }
        })
        frame.jMenuBar = menus()
        frame.contentPane.add(view, BorderLayout.CENTER)
        frame.contentPane.add(statusPane, BorderLayout.SOUTH)

        // Device keys are read before Swing's own key handling, wherever the focus is.
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(KeyEventDispatcher { e ->
            if (!frame.isActive || e.isControlDown || e.isAltDown || e.isMetaDown) return@KeyEventDispatcher false
            val key = Azerty.keys[e.keyCode] ?: return@KeyEventDispatcher false
            when (e.id) {
                KeyEvent.KEY_PRESSED -> input.press(key)
                KeyEvent.KEY_RELEASED -> input.release(key)
            }
            view.repaint()
            true
        })

        frame.pack()
        frame.setLocationRelativeTo(null)
        frame.isVisible = true
        view.requestFocusInWindow()
        if (!speech.available) status.text = "spd-say not found: speech is shown here only."
        initial?.let(::open) ?: updateStatus()
    }

    private fun menus() = JMenuBar().apply {
        add(JMenu("File").apply {
            add(JMenuItem("Open score…").apply {
                accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_O, KeyEvent.CTRL_DOWN_MASK)
                addActionListener { chooseFile() }
            })
            add(JMenuItem("Quit").apply {
                accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_W, KeyEvent.CTRL_DOWN_MASK)
                addActionListener { frame.dispose() }
            })
        })
        add(JMenu("View").apply {
            add(JCheckBoxMenuItem("Developer panel", true).apply {
                accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_F9, 0)
                addActionListener { view.showRoll = isSelected; statusPane.isVisible = isSelected; frame.pack() }
            })
            add(JCheckBoxMenuItem("Show dots", true).apply {
                accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_F10, 0)
                addActionListener { view.showDots = isSelected }
            })
            add(JCheckBoxMenuItem("Show standard Braille reading", true).apply {
                accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_F11, 0)
                addActionListener { view.showReading = isSelected }
            })
            add(JMenu("Braille reading table").also { menu ->
                val tables = ButtonGroup()
                for (t in BrailleReader.TABLES) {
                    val item = JRadioButtonMenuItem(t.label, t == view.reader?.table)
                    item.addActionListener { view.reader?.close(); view.reader = BrailleReader(t) }
                    tables.add(item)
                    menu.add(item)
                }
            })
            addSeparator()
            val group = ButtonGroup()
            for (cells in listOf(20, 32, 40)) {
                add(JRadioButtonMenuItem("$cells cells", cells == 32).apply {
                    group.add(this)
                    addActionListener { view.cells = cells; explorer.lineChanged(); frame.pack() }
                })
            }
        })
        add(JMenu("Help").apply {
            add(JMenuItem("Keys").apply {
                accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0)
                addActionListener { JOptionPane.showMessageDialog(frame, KEYS_HELP, "Keys", JOptionPane.PLAIN_MESSAGE) }
            })
            add(JMenuItem("Say help").addActionListenerAnd { explorer.execute(Command.HELP) })
        })
    }

    private fun JMenuItem.addActionListenerAnd(action: () -> Unit) = apply { addActionListener { action() } }

    private fun chooseFile() {
        input.releaseAll()
        val chooser = JFileChooser(lastDir).apply {
            fileFilter = FileNameExtensionFilter("MusicXML (.musicxml, .xml, .mxl)", "musicxml", "xml", "mxl")
        }
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) open(chooser.selectedFile)
    }

    private fun open(file: File) {
        lastDir = file.parentFile
        try {
            val score = MusicXmlReader.read(file.readBytes())
            explorer.load(score, name = file.nameWithoutExtension)
            frame.title = "music-touch simulator: ${score.title ?: file.name}"
            if (score.warnings.isNotEmpty()) System.err.println(score.warnings.joinToString("\n"))
        } catch (e: MusicXmlException) {
            explorer.loadFailed(e.message ?: "")
        } catch (e: java.io.IOException) {
            explorer.loadFailed(e.message ?: "")
        }
    }

    private fun updateStatus() {
        val s = explorer.score
        if (s == null) { status.text = "No score. Ctrl+O or Enter+O opens one.\nSaid: ${explorer.lastSpoken}"; return }
        val nav = explorer.navigation!!
        val pos = Describer(nav, words).position(explorer.cursor)
        val tl = explorer.currentTimeline!!
        status.text = buildString {
            val hearing = explorer.focusedNote?.pitch?.let { "note " + words.pitch(it) } ?: explorer.layerName()
            explorer.numberEntry?.let { append("GO TO BAR: #$it   (Enter to go)\n") }
            append("$pos   |   step: ${explorer.step.name.lowercase()}   |   hearing: $hearing")
            append("   |   speed ${(explorer.speed * 100).toInt()}%   |   page ${explorer.page + 1}/${tl.pageCount}")
            append(if (explorer.playing) "   |   PLAYING" else "")
            append("\nSaid: ${explorer.lastSpoken}")
            if (s.warnings.isNotEmpty()) append("\nWarnings: ${s.warnings.joinToString("; ")}")
        }
    }

    companion object {
        val KEYS_HELP = """
            Thumbs (front edge):   C back   V record   B stop / arpeggiate   N play / pause   , forward
            Left little finger:    A step larger    Q step smaller   (section, Braille page, bar, beat, note)
            Right little finger:   P up, M down: everything, each staff, each voice, then the
                                   single notes at the cursor, top to bottom. Each press plays.
                                   Describing names the choice.
            Routing keys:          click above a cell (on the cursor: describe, again for details)
            Enter:                 describe at the cursor
            Braille keyboard:      F D S = dots 1 2 3,  J K L = dots 4 5 6,  space bar = space
              Space+3 / Space+6    slower / faster
              Space+2 / Space+5    wider / narrower cells (widest: one bar per cell)
              Space+G (1 2 4 5)    go to a bar: type its number (a to j), then Enter
              Space+1 2 3 / 4 5 6  start / end
              Space+E (1 5)        cancel: leave number entry, stop speech
              Space+H (1 2 5)      spoken help
              Space+1 / Space+4    previous / next step (also dot 1 / dot 4 alone)
              Space+1 2 6 / 3 4 5  previous / next Braille page
              Space, Backspace     play or pause, stop
              Enter+O (1 3 5)      open a score (hold the dots, then Enter)
              Enter+U (1 3 6)      update the app (on the device only)
            F9: developer panel   F10: show or hide the dots   F11: standard Braille reading (table: View menu)   Ctrl+O: open
        """.trimIndent()
    }
}
