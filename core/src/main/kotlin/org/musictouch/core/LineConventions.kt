package org.musictouch.core

import java.io.StringReader
import java.util.Properties

/**
 * What each dot of the Braille line means, as cell bits (bit 0 = dot 1). Read from
 * `braille-line.properties`, a resource of this library, so the app and the simulator always use
 * the same conventions. Each value is checked: two meanings that could look alike are refused.
 */
class LineConventions(
    val bar: Int,
    val section: Int,
    val noteFirst: Int,
    val noteSecond: Int,
    val heldFirst: Int,
    val heldSecond: Int,
    val end: Int,
    val cursor: Int,
    val numberSign: Int,
    /** The Braille digits '0' to '9'. */
    val digits: Map<Char, Int>,
) {
    /** The digit a cell stands for, or null. */
    val digitOf: Map<Int, Char> = digits.entries.associate { (k, v) -> v to k }

    init {
        val all = listOf(bar, section, noteFirst, noteSecond, heldFirst, heldSecond, end, cursor, numberSign) + digits.values
        require(all.all { it in 1..0xFF }) { "every convention needs at least one dot" }
        val time = listOf(bar, section, noteFirst, noteSecond, heldFirst, heldSecond)
        require(time.none { it and cursor != 0 }) { "the cursor's dots must be its own" }
        val marks = bar or section
        require(listOf(noteFirst, noteSecond, heldFirst, heldSecond).none { it and marks != 0 }) { "notes must not share dots with bar marks" }
        require(bar != section) { "bar and section must differ" }
        // Within a half, a note starts or one is held, never both; each must be told apart.
        val firsts = listOf(0, noteFirst, heldFirst)
        val seconds = listOf(0, noteSecond, heldSecond)
        require(noteFirst != heldFirst && noteSecond != heldSecond) { "a note start and a held note must differ" }
        require(firsts.none { a -> seconds.any { b -> a != 0 && a and b != 0 } }) { "the two halves must not share dots" }
        // No time cell may look like the end cell.
        val cells = listOf(0, bar, section).flatMap { m -> firsts.flatMap { a -> seconds.map { b -> m or a or b } } }
        require(end !in cells) { "the end cell must not look like a time cell" }
        require(digits.keys == ('0'..'9').toSet()) { "all ten digits are needed" }
        require(digitOf.size == 10 && numberSign !in digitOf) { "digits and the number sign must all differ" }
    }

    companion object {
        const val RESOURCE = "braille-line.properties"

        /** The conventions shipped with the library. */
        val DEFAULT: LineConventions by lazy {
            val text = LineConventions::class.java.getResourceAsStream(RESOURCE)?.use { it.readBytes().decodeToString() }
                ?: error("$RESOURCE is missing from the library")
            parse(text)
        }

        /** Reads conventions in the format of [RESOURCE]. */
        fun parse(text: String): LineConventions {
            val p = Properties().apply { load(StringReader(text)) }
            fun cell(key: String): Int {
                val value = p.getProperty(key) ?: throw IllegalArgumentException("$RESOURCE: '$key' is missing")
                val numbers = value.split(Regex("[^0-9]+")).filter { it.isNotEmpty() }.map { it.toInt() }
                require(numbers.isNotEmpty() && numbers.all { it in 1..8 }) { "$RESOURCE: '$key' must list dots 1 to 8, not '$value'" }
                return dots(*numbers.toIntArray())
            }
            return LineConventions(
                bar = cell("bar"),
                section = cell("section"),
                noteFirst = cell("note.first"),
                noteSecond = cell("note.second"),
                heldFirst = cell("held.first"),
                heldSecond = cell("held.second"),
                end = cell("end"),
                cursor = cell("cursor"),
                numberSign = cell("number.sign"),
                digits = ('0'..'9').associateWith { cell("digit.$it") },
            )
        }
    }
}
