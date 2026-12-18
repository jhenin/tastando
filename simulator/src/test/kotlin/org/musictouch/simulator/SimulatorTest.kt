package org.musictouch.simulator

import org.musictouch.core.Command
import org.musictouch.core.Cue
import org.musictouch.core.DeviceKey
import org.musictouch.core.Explorer
import org.musictouch.core.KeyMap
import org.musictouch.core.MediaButton
import org.musictouch.core.MusicXmlReader
import org.musictouch.core.Side
import org.musictouch.core.Sound
import org.musictouch.core.Speech
import org.musictouch.core.Synth
import org.musictouch.core.dots
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SimulatorTest {
    private fun keys(vararg codes: Int, emit: (DeviceKey) -> Unit): ChordInput {
        val input = ChordInput(emit)
        val k = codes.map { Azerty.keys.getValue(it) }
        k.forEach(input::press)
        k.forEach(input::release)
        return input
    }

    @Test fun everyDeviceControlHasAKey() {
        val direct = Azerty.keys.values.filterIsInstance<SimKey.Direct>().map { it.key }.toSet()
        for (b in MediaButton.entries) assertTrue(DeviceKey.Media(b) in direct, "$b")
        for (s in Side.entries) for (up in listOf(true, false)) assertTrue(DeviceKey.Scroll(s, up) in direct)
        assertEquals((1..6).toSet(), Azerty.keys.values.filterIsInstance<SimKey.Dot>().map { it.dot }.toSet())
        for (k in Azerty.keys.values) assertNotNull(Azerty.label(k))
        // The plan's placement: little fingers A/Q and P/M, thumbs on C V B N ,
        assertEquals(SimKey.Direct(DeviceKey.Scroll(Side.LEFT, true)), Azerty.keys[KeyEvent.VK_A])
        assertEquals(SimKey.Direct(DeviceKey.Media(MediaButton.PLAY)), Azerty.keys[KeyEvent.VK_N])
        assertEquals(SimKey.Direct(DeviceKey.Media(MediaButton.FORWARD)), Azerty.keys[KeyEvent.VK_COMMA])
    }

    @Test fun chordsComeOutWhenAllKeysAreReleased() {
        val got = ArrayList<DeviceKey>()
        keys(KeyEvent.VK_SPACE, KeyEvent.VK_F, KeyEvent.VK_S, KeyEvent.VK_K) { got += it }
        assertEquals(listOf<DeviceKey>(DeviceKey.Chord(dots(1, 3, 5), space = true)), got)
        assertEquals(Command.OPEN, KeyMap.DEFAULT.commandFor(got.single()))

        got.clear()
        val input = ChordInput { got += it }
        val n = Azerty.keys.getValue(KeyEvent.VK_N)
        input.press(n); input.press(n) // a held key does not repeat
        input.release(n)
        assertEquals(listOf<DeviceKey>(DeviceKey.Media(MediaButton.PLAY)), got)
    }

    @Test fun rightScrollKeysActOnPress() {
        val got = ArrayList<DeviceKey>()
        val input = ChordInput { got += it }
        input.press(Azerty.keys.getValue(KeyEvent.VK_M))
        assertEquals(listOf<DeviceKey>(DeviceKey.Scroll(Side.RIGHT, up = false)), got, "no waiting for the release")
        input.release(Azerty.keys.getValue(KeyEvent.VK_M))
        assertEquals(1, got.size)
    }

    @Test fun loadsGeneralUserWhenFetched() {
        val bank = MidiSynth.SOUNDBANKS.take(2).firstOrNull { it.canRead() }
        org.junit.jupiter.api.Assumptions.assumeTrue(bank != null, "run tools/fetch-soundfont.sh")
        MidiSynth().use { assertEquals(bank!!.canonicalFile, it.soundbank?.canonicalFile) }
    }

    @Test fun readsCellsAsStandardBraille() {
        val fr = BrailleReader("fr")
        org.junit.jupiter.api.Assumptions.assumeTrue(fr.available, "liblouis for Python (python3-louis) is needed")
        val d = org.musictouch.core.LineConventions.DEFAULT
        // The held hyphen reads as a hyphen; a bar with a note, as French integral Braille has it.
        assertEquals(listOf("-", "a", "b", " ", "é"), fr.read(intArrayOf(d.heldFirst or d.heldSecond, d.bar, d.bar or d.noteFirst, 0, 0x3F)))
        assertEquals(listOf("a"), fr.read(intArrayOf(d.bar or d.cursor)), "the cursor's dots 7-8 are left out")
        fr.close()
        BrailleReader("en").use { assertEquals(listOf("-", "a"), it.read(intArrayOf(0x24, 0x01))) }
    }

    @Test fun commonCellsReadAlikeInManyCountries() {
        val probe = BrailleReader("fr")
        org.junit.jupiter.api.Assumptions.assumeTrue(probe.available, "liblouis for Python (python3-louis) is needed")
        probe.close()
        val d = org.musictouch.core.LineConventions.DEFAULT
        val held = d.heldFirst or d.heldSecond
        val quarter = d.noteFirst or d.heldSecond
        for (t in BrailleReader.TABLES) BrailleReader(t).use { r ->
            assertTrue(r.available, "${t.file} loads")
            val (h, q) = r.read(intArrayOf(held, quarter))!!
            assertTrue(h == "-" || h == "\u00ad", "${t.label}: a held note reads as a hyphen, not '$h'")
            if (t.file.take(2) in listOf("fr", "de", "it", "pt", "sv")) assertEquals("?", q, "${t.label}: a quarter note")
        }
    }

    @Test fun drawsThePreview() {
        System.setProperty("java.awt.headless", "true")
        val input = ChordInput {}
        val view = DeviceView(32, input)
        val synth = object : Synth {
            override fun play(sounds: List<Sound>, marksMs: List<Double>, onMark: (Int) -> Unit, onDone: () -> Unit) {}
            override fun stop() {}
            override fun cue(cue: Cue) {}
            override fun positionMs(): Double? = null
        }
        val speech = object : Speech { override fun say(text: String) {} ; override fun stop() {} }
        val ex = Explorer(view.line, synth, speech)
        view.explorer = ex
        ex.load(MusicXmlReader.read(File(System.getProperty("testScores"), "little-waltz.musicxml").readBytes()))
        repeat(6) { ex.press(DeviceKey.Media(MediaButton.FORWARD)) }
        input.press(Azerty.keys.getValue(KeyEvent.VK_N))
        view.reader = BrailleReader("fr")
        view.readNow()
        val size = view.preferredSize
        view.setSize(size)
        val img = BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB)
        view.paint(img.createGraphics())
        val dir = File(System.getProperty("previews")).apply { mkdirs() }
        ImageIO.write(img, "png", File(dir, "device.png"))
    }
}
