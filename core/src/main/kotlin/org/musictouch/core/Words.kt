package org.musictouch.core

/**
 * Every word the app says. To translate, subclass and override. Kept apart from the logic in
 * [Describer] and [Explorer].
 */
open class Words {
    /** The language of this wording, as a code for the voice ("en", "fr"). */
    open val language: String = "en"

    open fun noScore() = "No score open. Space with dots 1 3 5 opens one."
    open fun opened(title: String?, bars: Int) = "${title ?: "Untitled score"}, $bars bars."
    open fun cannotOpen(reason: String) = "Cannot open this score. $reason"

    open fun step(step: Step) = when (step) {
        Step.SECTION -> "by section"
        Step.PAGE -> "by Braille page"
        Step.BAR -> "by bar"
        Step.BEAT -> "by beat"
        Step.NOTE -> "by note"
    }

    open fun speed(percent: Int) = "speed $percent percent"
    open fun cells(beatsPerCell: String) = "each cell, $beatsPerCell"
    open fun oneBar() = "one bar"
    open fun goToBar() = "Go to bar: type the number, then Enter."
    open fun digit(d: Char) = d.toString()
    open fun noBar(number: String) = "There is no bar $number."
    open fun noNumber() = "No number typed."
    open fun beatsPerCell(f: Frac) = when (f) {
        Frac.of(2) -> "two beats"
        Frac.ONE -> "one beat"
        Frac.of(1, 2) -> "half a beat"
        Frac.of(1, 3) -> "a third of a beat"
        Frac.of(1, 4) -> "a quarter of a beat"
        Frac.of(1, 6) -> "a sixth of a beat"
        else -> "$f of a beat"
    }

    open fun everything() = "everything"

    open fun staffName(score: Score, staffIndex: Int): String {
        val st = score.staves[staffIndex]
        val part = score.parts[st.part]
        val multiPart = score.parts.size > 1
        val name = st.partName.ifBlank { "part ${st.part + 1}" }
        val own = when {
            st.stavesInPart == 1 -> return if (multiPart || st.partName.isNotBlank()) name else "the staff"
            st.stavesInPart == 2 && isKeyboard(part) -> if (st.numberInPart == 1) "right hand" else "left hand"
            st.stavesInPart == 2 -> if (st.numberInPart == 1) "upper staff" else "lower staff"
            else -> "staff ${st.numberInPart}"
        }
        return if (multiPart) "$name, $own" else own
    }

    protected fun isKeyboard(part: Part) =
        part.program in 0..23 || Regex("piano|organ|harpsichord|keyboard|celesta|harp", RegexOption.IGNORE_CASE).containsMatchIn(part.name)

    open fun layer(score: Score, layer: Layer): String = when (layer) {
        Layer.All -> everything()
        is Layer.OneStaff -> staffName(score, layer.staff)
        is Layer.OneVoice ->
            if (score.staves.size > 1) "${staffName(score, layer.staff)}, voice ${layer.number}" else "voice ${layer.number}"
    }

    // ---- positions ----

    open fun bar(number: String) = "bar $number"
    open fun pickup() = "pickup bar"
    open fun beat(whole: Long, rest: Frac): String {
        val tail = when (rest) {
            Frac.ZERO -> ""
            Frac.of(1, 2) -> " and a half"
            Frac.of(1, 4) -> " and a quarter"
            Frac.of(3, 4) -> " and three quarters"
            Frac.of(1, 3) -> " and a third"
            Frac.of(2, 3) -> " and two thirds"
            else -> " plus $rest"
        }
        return "beat $whole$tail"
    }

    open fun rehearsal(mark: String) = "rehearsal $mark"
    open fun endOfScore() = "end of the score"

    // ---- notes ----

    open fun pitch(p: Pitch): String {
        val acc = when (p.alter) {
            0 -> ""
            1 -> " sharp"
            -1 -> " flat"
            2 -> " double sharp"
            -2 -> " double flat"
            else -> " altered ${p.alter}"
        }
        return "${p.step}$acc ${p.octave}"
    }

    open fun length(n: Note): String {
        val base = n.type ?: typeFromDuration(n)
        val dots = when (n.dots) { 0 -> ""; 1 -> "dotted "; 2 -> "double dotted "; else -> "${n.dots} dots " }
        val tuplet = n.tuplet?.let { (a, b) -> if (a == 3 && b == 2) " triplet" else " tuplet $a in $b" } ?: ""
        return "$dots${base ?: "note"}$tuplet"
    }

    private fun typeFromDuration(n: Note): String? = when (n.duration) {
        Frac.of(4) -> "whole"; Frac.of(2) -> "half"; Frac.ONE -> "quarter"; Frac.of(1, 2) -> "eighth"
        Frac.of(1, 4) -> "16th"; Frac.of(1, 8) -> "32nd"; else -> null
    }

    open fun rest(n: Note) = if (n.wholeMeasureRest) "whole bar rest" else "rest, ${length(n)}"
    open fun note(n: Note) = "${pitch(n.pitch!!)}, ${length(n)}${if (n.tieStart) ", tied" else ""}"
    open fun chord(pitches: List<String>, length: String) = "chord ${pitches.joinToString(", ")}, $length"
    open fun grace(pitches: List<String>) = "grace ${pitches.joinToString(", ")}, then"
    open fun holding(pitches: List<String>) = "holding ${pitches.joinToString(", ")}"
    open fun silence() = "silence"
    open fun percussion() = "percussion"

    // ---- details ----

    open fun key(fifths: Int, mode: String?): String {
        val minor = mode == "minor"
        val majors = listOf("C flat", "G flat", "D flat", "A flat", "E flat", "B flat", "F", "C", "G", "D", "A", "E", "B", "F sharp", "C sharp")
        val minors = listOf("A flat", "E flat", "B flat", "F", "C", "G", "D", "A", "E", "B", "F sharp", "C sharp", "G sharp", "D sharp", "A sharp")
        val i = (fifths + 7).coerceIn(0, 14)
        return "key ${if (minor) minors[i] + " minor" else majors[i] + " major"}"
    }

    open fun time(beats: Int, beatType: Int) = "time $beats $beatType"
    open fun tempo(text: String) = "tempo $text"
    open fun dynamic(text: String) = "dynamic $text"
    open fun articulation(name: String) = name.replace('-', ' ')
    open fun slurStart() = "slur begins"
    open fun slurEnd() = "slur ends"
    open fun fingering(f: String) = "finger $f"
    open fun lyrics(texts: List<String>) = if (texts.size == 1) "lyric ${texts[0]}" else "lyrics ${texts.joinToString(", ")}"
    open fun ending(numbers: String) = "ending $numbers"
    open fun repeatStart() = "repeat begins"
    open fun repeatEnd(times: Int?) = if (times != null && times > 2) "repeat, $times times in all" else "repeat back"
    open fun chordName(root: String, quality: String, inversion: Int) =
        "chord $root $quality" + when (inversion) { 1 -> ", first inversion"; 2 -> ", second inversion"; 3 -> ", third inversion"; else -> "" }

    open fun quality(q: String) = q
    open fun noteName(step: Char, alter: Int) = pitch(Pitch(step, alter, 0)).removeSuffix(" 0")

    open fun noSound() = "There is no sound."

    // ---- updates ----

    open fun lookingForUpdate() = "Looking for an update."
    open fun upToDate(version: String) = "Version $version is the latest."
    open fun updateAvailable(version: String) = "Version $version is available. Enter U again installs it."
    open fun updating() = "Downloading. Music Touch will close. Then open it again."
    open fun downloaded(percent: Int) = "$percent percent downloaded."
    open fun allowUpdates() = "Enter U again opens a setting. Allow Music Touch there, then open it again."
    open fun cannotCheckUpdate() = "Cannot look for updates. Check the Wi-Fi."
    open fun updateFailed() = "The update failed."

    open fun help() =
        "Back and Forward move. Play plays or pauses. Stop returns, or spreads the chord. " +
            "Left scroll keys: step size. Right scroll keys: what you hear, from everything down to single notes. " +
            "Routing keys jump there; on the cursor, they describe and name what you hear. " +
            "Space 3 and 6: slower, faster. Space 2 and 5: wider, narrower cells. " +
            "Space G goes to a bar number. Space 1 2 3 and Space 4 5 6: start and end. " +
            "Without the front buttons: Space 1 and 4 move, Space plays, Backspace stops. " +
            "Space 1 2 6 and Space 3 4 5: previous and next Braille page. Enter O opens a score. Enter U updates Music Touch."

    open fun join(parts: List<String>) = parts.filter { it.isNotBlank() }.joinToString(". ") + "."
}
