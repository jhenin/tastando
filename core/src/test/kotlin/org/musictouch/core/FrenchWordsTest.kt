package org.musictouch.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FrenchWordsTest {
    private val nav = Navigation(Fixtures.waltz)
    private val d = Describer(nav, FrenchWords())

    @Test fun pitchesUseFrenchNamesAndOctaves() {
        val w = FrenchWords()
        assertEquals("do 3", w.pitch(Pitch('C', 0, 4)), "middle C is do 3")
        assertEquals("fa dièse 2", w.pitch(Pitch('F', 1, 3)))
        assertEquals("si bémol 4", w.pitch(Pitch('B', -1, 5)))
    }

    @Test fun describesInFrench() {
        assertEquals("anacrouse, temps 3. main droite: ré 4, noire. main gauche: soupir.", d.brief(f(0), Layer.All, null))
        assertEquals("mesure 2. main gauche: accord do 3, la 2, fa dièse 2, ré 2, blanche.", d.brief(f(4), Layer.OneStaff(1), null))
        assertTrue(d.details(f(4), Layer.All, null).contains("accord ré septième de dominante"))
    }

    @Test fun explorerSpeaksFrench() {
        val speech = FakeSpeech()
        val ex = Explorer(FakeLine(), FakeSynth(), speech, FrenchWords())
        ex.load(Fixtures.waltz)
        assertEquals("Little Waltz, 7 mesures.", speech.said.last())
        ex.press(DeviceKey.Scroll(Side.LEFT, up = false))
        assertEquals("par temps", speech.said.last())
    }

    @Test fun pickedByLanguageCode() {
        assertTrue(FrenchWords.forLanguage("fr") is FrenchWords)
        assertTrue(FrenchWords.forLanguage("fr-FR") is FrenchWords)
        assertTrue(FrenchWords.forLanguage("en") !is FrenchWords)
        assertEquals("en", FrenchWords.forLanguage("de").language, "unknown: English words, English voice")
    }
}
