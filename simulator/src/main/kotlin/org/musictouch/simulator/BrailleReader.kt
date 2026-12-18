package org.musictouch.simulator

import java.io.BufferedReader
import java.io.Writer
import java.util.concurrent.Executors

/**
 * How a Braille reader would read each cell as text, in their usual table, to check that the line's
 * conventions do not clash too much with reading habits. Uses liblouis through its Python binding
 * (package `python3-louis`), in one long-lived process; if it is missing, [available] is false.
 *
 * Each cell is read alone, as six dots: dots 7-8 are the cursor on every display. A cell liblouis
 * cannot read as text shows as "·"; a blank cell as a space.
 */
class BrailleReader(val table: Table) : AutoCloseable {
    /** The default table for a language: French integral Braille, otherwise UEB grade 1. */
    constructor(language: String) : this(forLanguage(language))

    /** A liblouis table, uncontracted, as a reader of that country reads cells. */
    data class Table(val file: String, val label: String)

    val label: String get() = table.label

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "braille-reader").apply { isDaemon = true } }
    private var process: Process? = null
    private var toPython: Writer? = null
    private var fromPython: BufferedReader? = null
    private val cache = HashMap<Int, String>()

    val available: Boolean = start()

    private fun start(): Boolean = try {
        val p = ProcessBuilder("python3", "-I", "-c", SCRIPT).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        process = p
        toPython = p.outputStream.bufferedWriter()
        fromPython = p.inputStream.bufferedReader()
        // Any answer will do: liblouis is there and reads this table (dot 1 is not "a" everywhere).
        read(intArrayOf(0x01)) != null
    } catch (_: Exception) {
        false
    }

    /** Each cell as text, waiting for liblouis; null if it is unavailable. */
    @Synchronized
    fun read(cells: IntArray): List<String>? {
        val six = cells.map { it and 0x3F }
        val missing = six.filter { it != 0 && it !in cache }.distinct()
        if (missing.isNotEmpty()) {
            val w = toPython ?: return null
            val r = fromPython ?: return null
            try {
                w.write(table.file + " " + missing.joinToString(",") { Integer.toHexString(it) } + "\n")
                w.flush()
                val answer = r.readLine() ?: return null
                answer.split('\u001f').zip(missing).forEach { (text, cell) -> cache[cell] = shown(text) }
            } catch (_: Exception) {
                return null
            }
        }
        return six.map { if (it == 0) " " else cache.getValue(it) }
    }

    /** As [read], off the caller's thread; [done] gets the result on the reader's thread. */
    fun readLater(cells: IntArray, done: (List<String>?) -> Unit) {
        worker.execute { done(read(cells)) }
    }

    /** One or two printable characters, or "·" for what liblouis leaves as dot numbers or nothing. */
    private fun shown(text: String): String {
        val t = text.trim()
        val printable = t.isNotEmpty() && !t.startsWith("\\") && t.none { it.code in 0xE000..0xF8FF || it.isISOControl() }
        return if (printable) t.take(2) else "·"
    }

    override fun close() {
        worker.shutdownNow()
        process?.destroy()
    }

    companion object {
        /** Uncontracted tables of several countries: the line is one set for all of them. */
        val TABLES = listOf(
            Table("fr-bfu-comp6.utb", "French Braille"),
            Table("en-ueb-g1.ctb", "English Braille (UEB)"),
            Table("de-g0.utb", "German Braille"),
            Table("es-g1.ctb", "Spanish Braille"),
            Table("it-it-comp6.utb", "Italian Braille"),
            Table("pt-pt-g1.utb", "Portuguese Braille"),
            Table("sv-g0.utb", "Swedish Braille"),
        )

        fun forLanguage(language: String): Table = TABLES.firstOrNull { it.file.startsWith(language.take(2) + "-") } ?: TABLES[1]

        // Reads lines "<table> <hex>,<hex>,…" and answers each cell's back-translation, separated by U+001F.
        private const val SCRIPT = """
import sys, louis
for line in sys.stdin:
    table, cells = line.split()
    out = []
    for h in cells.split(','):
        try:
            out.append(louis.backTranslateString(['unicode.dis', table], chr(0x2800 + int(h, 16))))
        except Exception:
            out.append('')
    sys.stdout.write('\x1f'.join(t.replace('\x1f', '').replace('\n', ' ') for t in out) + '\n')
    sys.stdout.flush()
"""
    }
}
