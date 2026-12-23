package org.musictouch.core

/**
 * French wording, as French musicians speak: fixed do (do, ré, mi), octaves numbered from the
 * French convention (middle C is do 3), note values by name (noire, croche), rests by name
 * (soupir, demi-pause).
 */
open class FrenchWords : Words() {
    override val language = "fr"

    override fun noScore() = "Aucune partition ouverte. Espace avec les points 1 3 5 en ouvre une."
    override fun opened(title: String?, bars: Int) = "${title ?: "Partition sans titre"}, $bars mesures."
    override fun cannotOpen(reason: String) = "Impossible d'ouvrir cette partition. $reason"

    override fun step(step: Step) = when (step) {
        Step.SECTION -> "par section"
        Step.PAGE -> "par page braille"
        Step.BAR -> "par mesure"
        Step.BEAT -> "par temps"
        Step.NOTE -> "par note"
    }

    override fun speed(percent: Int) = "vitesse $percent pour cent"
    override fun cells(beatsPerCell: String) = "chaque cellule, $beatsPerCell"
    override fun oneBar() = "une mesure"
    override fun goToBar() = "Aller à la mesure : tapez le numéro, puis Entrée."
    override fun noBar(number: String) = "Il n'y a pas de mesure $number."
    override fun noNumber() = "Aucun numéro tapé."
    override fun beatsPerCell(f: Frac) = when (f) {
        Frac.of(2) -> "deux temps"
        Frac.ONE -> "un temps"
        Frac.of(1, 2) -> "un demi-temps"
        Frac.of(1, 3) -> "un tiers de temps"
        Frac.of(1, 4) -> "un quart de temps"
        Frac.of(1, 6) -> "un sixième de temps"
        else -> "$f de temps"
    }

    override fun everything() = "tout"

    override fun staffName(score: Score, staffIndex: Int): String {
        val st = score.staves[staffIndex]
        val part = score.parts[st.part]
        val multiPart = score.parts.size > 1
        val name = st.partName.ifBlank { "partie ${st.part + 1}" }
        val own = when {
            st.stavesInPart == 1 -> return if (multiPart || st.partName.isNotBlank()) name else "la portée"
            st.stavesInPart == 2 && isKeyboard(part) -> if (st.numberInPart == 1) "main droite" else "main gauche"
            st.stavesInPart == 2 -> if (st.numberInPart == 1) "portée du haut" else "portée du bas"
            else -> "portée ${st.numberInPart}"
        }
        return if (multiPart) "$name, $own" else own
    }

    override fun layer(score: Score, layer: Layer): String = when (layer) {
        Layer.All -> everything()
        is Layer.OneStaff -> staffName(score, layer.staff)
        is Layer.OneVoice ->
            if (score.staves.size > 1) "${staffName(score, layer.staff)}, voix ${layer.number}" else "voix ${layer.number}"
    }

    // ---- positions ----

    override fun bar(number: String) = "mesure $number"
    override fun pickup() = "anacrouse"
    override fun beat(whole: Long, rest: Frac): String {
        val tail = when (rest) {
            Frac.ZERO -> ""
            Frac.of(1, 2) -> " et demi"
            Frac.of(1, 4) -> " et quart"
            Frac.of(3, 4) -> " et trois quarts"
            Frac.of(1, 3) -> " et un tiers"
            Frac.of(2, 3) -> " et deux tiers"
            else -> " plus $rest"
        }
        return "temps $whole$tail"
    }

    override fun rehearsal(mark: String) = "repère $mark"
    override fun endOfScore() = "fin de la partition"

    // ---- notes ----

    private val names = mapOf('C' to "do", 'D' to "ré", 'E' to "mi", 'F' to "fa", 'G' to "sol", 'A' to "la", 'B' to "si")

    override fun noteName(step: Char, alter: Int): String {
        val acc = when (alter) {
            0 -> ""
            1 -> " dièse"
            -1 -> " bémol"
            2 -> " double dièse"
            -2 -> " double bémol"
            else -> " altéré $alter"
        }
        return names.getValue(step) + acc
    }

    /** French octaves start one lower: the English C 4 is do 3. */
    override fun pitch(p: Pitch) = "${noteName(p.step, p.alter)} ${p.octave - 1}"

    private val values = mapOf(
        "breve" to "carrée", "whole" to "ronde", "half" to "blanche", "quarter" to "noire", "eighth" to "croche",
        "16th" to "double croche", "32nd" to "triple croche", "64th" to "quadruple croche",
    )
    private val rests = mapOf(
        "breve" to "bâton de pause", "whole" to "pause", "half" to "demi-pause", "quarter" to "soupir", "eighth" to "demi-soupir",
        "16th" to "quart de soupir", "32nd" to "huitième de soupir", "64th" to "seizième de soupir",
    )

    private fun valueType(n: Note): String? = n.type ?: when (n.duration) {
        Frac.of(8) -> "breve"; Frac.of(4) -> "whole"; Frac.of(2) -> "half"; Frac.ONE -> "quarter"
        Frac.of(1, 2) -> "eighth"; Frac.of(1, 4) -> "16th"; Frac.of(1, 8) -> "32nd"; else -> null
    }

    private fun withDotsAndTuplet(n: Note, base: String, feminine: Boolean): String {
        val dots = when (n.dots) {
            0 -> ""
            1 -> if (feminine) " pointée" else " pointé"
            2 -> if (feminine) " doublement pointée" else " doublement pointé"
            else -> " à ${n.dots} points"
        }
        val tuplet = n.tuplet?.let { (a, b) -> if (a == 3 && b == 2) ", triolet" else ", $a pour $b" } ?: ""
        return "$base$dots$tuplet"
    }

    override fun length(n: Note): String {
        val t = valueType(n)
        return withDotsAndTuplet(n, values[t] ?: t ?: "note", feminine = true)
    }

    override fun rest(n: Note): String {
        if (n.wholeMeasureRest) return "pause d'une mesure"
        val t = valueType(n)
        val name = rests[t] ?: "silence"
        // Pause and demi-pause are feminine, soupir and its parts masculine.
        return withDotsAndTuplet(n, name, feminine = t == "whole" || t == "half" || t == "breve" || name == "silence")
    }

    override fun note(n: Note) = "${pitch(n.pitch!!)}, ${length(n)}${if (n.tieStart) ", liée" else ""}"
    override fun chord(pitches: List<String>, length: String) = "accord ${pitches.joinToString(", ")}, $length"
    override fun grace(pitches: List<String>) = "petite note ${pitches.joinToString(", ")}, puis"
    override fun holding(pitches: List<String>) = "tenu : ${pitches.joinToString(", ")}"
    override fun silence() = "silence"
    override fun percussion() = "percussions"

    // ---- details ----

    override fun key(fifths: Int, mode: String?): String {
        val minor = mode == "minor"
        val majors = listOf("do bémol", "sol bémol", "ré bémol", "la bémol", "mi bémol", "si bémol", "fa", "do", "sol", "ré", "la", "mi", "si", "fa dièse", "do dièse")
        val minors = listOf("la bémol", "mi bémol", "si bémol", "fa", "do", "sol", "ré", "la", "mi", "si", "fa dièse", "do dièse", "sol dièse", "ré dièse", "la dièse")
        val i = (fifths + 7).coerceIn(0, 14)
        return "tonalité ${if (minor) minors[i] + " mineur" else majors[i] + " majeur"}"
    }

    override fun time(beats: Int, beatType: Int) = "chiffrage $beats $beatType"
    override fun dynamic(text: String) = "nuance $text"
    override fun articulation(name: String) = when (name) {
        "staccato" -> "staccato"
        "staccatissimo" -> "staccatissimo"
        "accent" -> "accent"
        "strong-accent" -> "marcato"
        "tenuto" -> "tenuto"
        "detached-legato" -> "louré"
        "fermata" -> "point d'orgue"
        "breath-mark" -> "respiration"
        else -> name.replace('-', ' ')
    }
    override fun slurStart() = "début de liaison"
    override fun slurEnd() = "fin de liaison"
    override fun fingering(f: String) = "doigté $f"
    override fun lyrics(texts: List<String>) = "paroles ${texts.joinToString(", ")}"
    override fun ending(numbers: String) = when (numbers) {
        "1" -> "première fois"
        "2" -> "deuxième fois"
        "3" -> "troisième fois"
        else -> "fois $numbers"
    }
    override fun repeatStart() = "début de reprise"
    override fun repeatEnd(times: Int?) = if (times != null && times > 2) "reprise, $times fois en tout" else "reprise"

    override fun chordName(root: String, quality: String, inversion: Int) =
        "accord $root $quality" + when (inversion) {
            1 -> ", premier renversement"; 2 -> ", deuxième renversement"; 3 -> ", troisième renversement"; else -> ""
        }

    override fun quality(q: String) = when (q) {
        "major" -> "majeur"
        "minor" -> "mineur"
        "diminished" -> "diminué"
        "augmented" -> "augmenté"
        "dominant seventh" -> "septième de dominante"
        "major seventh" -> "septième majeure"
        "minor seventh" -> "mineur septième"
        "half diminished seventh" -> "septième semi-diminuée"
        "diminished seventh" -> "septième diminuée"
        "suspended fourth" -> "quarte suspendue"
        else -> q
    }

    override fun noSound() = "Il n'y a pas de son."

    override fun lookingForUpdate() = "Recherche d'une mise à jour."
    override fun upToDate(version: String) = "La version $version est la dernière."
    override fun updateAvailable(version: String) = "La version $version est disponible. Entrée U encore l'installe."
    override fun updating() = "Téléchargement. Music Touch se fermera. Ensuite, rouvrez-le."
    override fun downloaded(percent: Int) = "$percent pour cent téléchargés."
    override fun allowUpdates() = "Entrée U encore ouvre un réglage. Autorisez-y Music Touch, puis rouvrez-le."
    override fun cannotCheckUpdate() = "Impossible de chercher les mises à jour. Vérifiez le Wi-Fi."
    override fun updateFailed() = "La mise à jour a échoué."

    override fun help() =
        "Retour et Avance déplacent. Lecture lit ou met en pause. Stop revient, ou égrène l'accord. " +
            "Touches de défilement gauches : la taille du pas. Touches de défilement droites : ce que vous entendez, de tout jusqu'aux notes seules. " +
            "Les touches de curseur sautent à leur cellule ; sur le curseur, elles décrivent et nomment ce que vous entendez. " +
            "Espace 3 et 6 : plus lent, plus rapide. Espace 2 et 5 : cellules plus larges, plus étroites. " +
            "Espace G va à un numéro de mesure. Espace 1 2 3 et Espace 4 5 6 : début et fin. " +
            "Sans les boutons de devant : Espace 1 et 4 déplacent, Espace lit, Retour arrière arrête. " +
            "Espace 1 2 6 et Espace 3 4 5 : page braille précédente et suivante. Entrée O ouvre une partition. Entrée U met Music Touch à jour."

    companion object {
        /**
         * The wording for a language code such as "fr" or "en"; English when unknown. The app
         * passes the device's language; speech then uses [Words.language], so the voice always
         * matches the words.
         */
        fun forLanguage(code: String): Words = if (code.lowercase().startsWith("fr")) FrenchWords() else Words()
    }
}
