package com.extra.han.musictouch.probe

/**
 * The bits of a chord as `han_brailleinput` hands it over, as the unofficial SDK found them on the
 * BrailleSense 7 (its `Chords`). Whether the 6 uses the same is what the probe is for.
 */
object Chords {
    const val DOT1 = 0x1000
    const val DOT2 = 0x0800
    const val DOT3 = 0x0400
    const val DOT4 = 0x4000
    const val DOT5 = 0x8000
    const val DOT6 = 0x10000
    const val DOT7 = 0x0200 // also Backspace
    const val DOT8 = 0x20000 // also Enter
    const val SPACE = 0x2000

    private val NAMES = listOf(
        DOT1 to ("dot 1" to "point 1"), DOT2 to ("dot 2" to "point 2"), DOT3 to ("dot 3" to "point 3"),
        DOT4 to ("dot 4" to "point 4"), DOT5 to ("dot 5" to "point 5"), DOT6 to ("dot 6" to "point 6"),
        DOT7 to ("dot 7 or backspace" to "point 7 ou retour arrière"), DOT8 to ("dot 8 or enter" to "point 8 ou entrée"),
        SPACE to ("space" to "espace"),
        0x00040000 to ("F1" to "F1"), 0x00080000 to ("F2" to "F2"), 0x00100000 to ("F3" to "F3"), 0x00200000 to ("F4" to "F4"),
        0x00400000 to ("scroll left up" to "défilement gauche haut"),
        0x00800000 to ("scroll right up" to "défilement droit haut"),
        0x01000000 to ("scroll left down" to "défilement gauche bas"),
        0x02000000 to ("scroll right down" to "défilement droit bas"),
        0x04000000 to ("control" to "contrôle"), 0x08000000 to ("alt" to "alt"),
    )

    /** The keys in [value], by name; bits nobody has named yet as hexadecimal. */
    fun names(value: Int, french: Boolean): List<String> {
        val out = ArrayList<String>()
        var rest = value
        for ((bit, name) in NAMES) if (value and bit != 0) {
            out += if (french) name.second else name.first
            rest = rest and bit.inv()
        }
        if (rest != 0) out += (if (french) "inconnu 0x" else "unknown 0x") + Integer.toHexString(rest)
        return out
    }

    /** Space with dots 1 3 5 6 (Z): the device's Exit, which leaves the probe. */
    fun isExit(value: Int) = value == SPACE or DOT1 or DOT3 or DOT5 or DOT6

    /** Enter alone switches what the cells show. */
    fun isEnter(value: Int) = value == DOT8
}
