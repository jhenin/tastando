# tastando

A score explorer for blind musicians, for the HIMS BrailleSense 6. The music is heard; the
Braille line only shows a map of time under the fingers. Prototype stage: a PC simulator of the
device, and a first Android app for the real one, built on the same music logic.

## Run

```
tools/fetch-soundfont.sh            # once: GeneralUser GS (32 MB) into sounds/
./gradlew :simulator:run --args=samples/berceaux.mxl
./gradlew :simulator:run --args="--lang fr samples/Victoria.mxl"
./gradlew test

tools/fetch-fluidsynth-android.sh   # once, for the app: needs the Android NDK
tools/run-emulator.sh               # the app in the Android emulator, with the PC keys below
tools/create-signing-key.sh         # once, for the app: then back up the key file it names
tools/build-device-apk.sh           # app/build/device/tastando.apk, for the BrailleSense
tools/publish-app.sh                # puts that APK on GitHub, where the app finds its updates
```

- Needs a JDK 21. The app (`app/`) builds only when an Android SDK is found
  (`local.properties` with `sdk.dir=...`, or `ANDROID_HOME`); the rest builds without it.
- Language: like the app, which follows the device's language, the simulator follows the
  system's (French or English); `--lang fr|en` or `TASTANDO_LANG` overrides it.
- Speech: `spd-say` (Speech Dispatcher), with the SVOX Pico voice when the speech server offers it
  (package `speech-dispatcher-pico`). What is said is also shown in the developer panel.
- Sound: FluidSynth (package `libfluidsynth3`); silent without it. GeneralUser GS is the bank the app ships; without it, the system's
  General MIDI bank in `/usr/share/sounds/sf2/`.
- The reading line under the simulated Braille display needs liblouis for Python
  (`python3-louis`).

## Controls

The main controls stay under the hands that rest on the Braille line: thumbs on the front edge,
little fingers on the scroll keys at each end of the line.

| Device | Simulator (AZERTY) | Action |
|---|---|---|
| Back / Forward | `C` / `,` | Previous / next step, and hear it. While playing (experiment): the music goes there and plays on |
| Play | `N` | Play from the cursor / pause |
| Stop | `B` | While playing: stop and go back to where playing started. Otherwise: play the chord at the cursor as an arpeggio |
| Record | `V` | Unused for now |
| Left scroll up / down | `A` / `Q` | Larger / smaller step: section, Braille page, bar (at startup), beat, note |
| Right scroll up / down | `P` / `M` | One vertical axis: everything, each staff, each voice, then each note sounding at the cursor, top to bottom. Each press plays the new choice (while playing, the music goes on in a new staff or voice). Moving the cursor from a single note keeps its voice. Describing names the choice |
| Routing key | click above a cell | Jump there and hear it (while playing, experiment: the music goes there and plays on); on the cursor's cell: describe, press again for details. On the end cell: "end of the score" |
| Enter | `Enter` | Describe at the cursor |
| Space alone | space bar | Play / pause, as Play |
| Backspace | `Backspace` | As Stop. While typing a bar number: take the last digit away |
| Space + 1 / Space + 4, or dot 1 / dot 4 alone | | Previous / next step, as Back / Forward |
| Space + 1 2 6 / Space + 3 4 5, on the device also F1 F2 / F3 F4 | | Previous / next Braille page, whatever the step |
| Braille keys dots 1 2 3 / 4 5 6, space | `F D S` / `J K L`, space bar | Chords below |
| Space + 3 / Space + 6 | | Slower / faster |
| Space + 2 / Space + 5 | | Wider / narrower cells; the widest is one bar per cell, a whole piece on a few pages |
| Space + G (1 2 4 5) | | Go to a bar: type its number (Braille digits, a to j; the number sign is optional), then Enter. The line shows the number as it is typed; any other key cancels |
| Space + 1 2 3 / Space + 4 5 6 | | Start / end |
| Space + E (1 5) | | Cancel: leave number entry, stop speech |
| Space + H (1 2 5) | | Spoken help |
| Enter + O (1 3 5) | `F S K`, then `Enter` while holding them | Open a score. In the app for now: the next of its two scores. `Space + O` also works in the simulator; on the device it is the system's Global Options |
| Enter + U (1 3 6) | | In the app: look for a new version; again: install it. The first time, it opens Android's setting that allows this. The app closes to update, and must be opened again |
| Space + Z (1 3 5 6) | | In the app: leave |

Simulator only: `F1` keys, `F9` developer panel (status and piano roll), `F10` hide the dots,
`F11` hide the reading line, `Ctrl+O` open. View menu: 20, 32 or 40 cells, and the reading line's
table (French, English, German, Spanish, Italian, Portuguese, Swedish). All bindings are in
`core/.../Keys.kt` (`KeyMap.DEFAULT`) and `simulator/.../Keyboard.kt` (`Azerty`).

## The Braille line

Every cell is time: one beat by default (Space + 2 / 5 changes it). The left column is the first
half of the cell, the right column the second half. Each row has one meaning:

| Row | Dots | Meaning |
|---|---|---|
| 1 | 1 | A bar starts here |
| 1 | 1-4 | A section starts here (beginning, repeat, double bar, rehearsal mark, new key or meter) |
| 2 | 2 / 5 | A note starts, on any staff (the music itself is heard, not read) |
| 3 | 3 / 6 | A note still held; a cell held throughout is the hyphen, 3-6. A blank half is a rest |
| 4 | 7-8 | The cursor |

- One full cell (dots 1 to 6) ends the score.
- At the widest setting each cell is a whole bar, and only sections are marked.
- The dots are set in one data file, `core/src/main/resources/org/tastando/core/braille-line.properties`,
  read by the app and the simulator alike. A change that would make two meanings look alike is
  refused when it loads.
- One set for every country: notes and held notes use lower cells that read as the same
  punctuation in nearly all Braille tables (2-6 "?", 2-5 ":", 3-6 "-"). The simulator shows how
  each cell reads, under the line, in a chosen country's table.
- The line shows fixed pages that start at a bar. During playback the page stays still and
  the cursor moves cell by cell, whatever the step size; a short sound marks a page turn. A pause
  leaves the cursor where the music was, and moving on starts from there.

These choices follow Challis and Edwards (2000), *Design principles for tactile interaction*:
show the shape of the piece, avoid excessive empty space (so a blank half is a rest, rarer than a
held note), keep marks simple, no double presses, nothing moving under the fingers. Every key acts the instant it is pressed: no double presses, no timed
holds. They are hypotheses to test with blind musicians.

## Layout

- `core/`: pure Kotlin, no desktop or Android code. MusicXML reading (`MusicXmlReader`), the
  score model, navigation, the Braille timeline (`Timeline`, dots from `LineConventions`),
  descriptions (all wording in `Words`; French in `FrenchWords`), playback timing (`Playback`),
  and `Explorer`, which turns each control into an action. It talks to the device only through
  `BrailleLine`, `Synth` and `Speech` (`Ports.kt`).
- `simulator/`: the device drawn on screen, with sound from `synth/`, speech
  from Speech Dispatcher, and the standard Braille reading line (`BrailleReader`).
- `synth/`: the synthesiser, FluidSynth (LGPL-2.1) called through JNA, for the simulator and the app.
- `app/`: the Android app (`com.extra.han.tastando`); instructions for a first try on the
  device in `app/LISEZMOI.md` (French) and `app/README.md`.
- `tools/fetch-soundfont.sh`, `sounds/`: the sound bank (downloaded, not in git) and its licence.
- `samples/`: Victoria's *O magnum mysterium* (four voices, 74 bars; edition by Miguel Astor, CPDL,
  freely distributable) and Fauré's *Les Berceaux* (voice and piano, 37 bars;
  public domain edition).
- `core/src/test/scores/`: two short original scores, for the tests only.
- Playback: parts spread from left to right, strong beats a little louder, sung or slurred notes
  joined, some reverb. Dynamics count for both hands of a piano; hairpins, "cresc." and "dim."
  change the loudness gradually (`Dynamics`): from note to note on a piano, within held notes for
  voices, strings, winds and organs.
- `bibliography/`: papers and pages consulted (copyrighted, not in the repository).

## Not done yet

- The app has run only in the Android emulator. On a real BrailleSense 6, still to confirm: the
  Braille line, the device's speech, the Braille, scroll and media keys, and the delay of the sound.
  They go through the unofficial `braillesense-sdk`'s service interfaces.
- Choosing a score file in the app: it has two scores inside.
- First and second endings are announced but not marked on the line; playback follows the
  written order without taking repeats.
- Time-wise MusicXML, percussion (approximate), mid-bar changes of key or meter.

## Licence

Copyright © 2026 Jérôme Hénin. Tastando is free software under the GNU General Public License,
version 3 or (at your option) any later version (`LICENSE`), without any warranty. This does not cover what comes from others:

- The libraries, sound bank and device interface files, each under its own licence, listed in
  `app/src/main/assets/licences/README.txt`.
- `samples/berceaux.mxl` and `.mscz`: music by Gabriel Fauré (public domain), typeset by David Galvin,
  Creative Commons Attribution 3.0 (https://creativecommons.org/licenses/by/3.0/), from
  [IMSLP](https://imslp.org/wiki/3_Songs%2C_Op.23_(Faur%C3%A9%2C_Gabriel)); converted with MuseScore.
- `samples/Victoria.mxl`: edition © 2002 Miguel Astor, distributed under the CPDL License
  (https://www.cpdl.org).

## Trial script (draft)

To run with blind musicians, not blindfolded sighted people. Before each task, explain only the
controls it needs.

1. Open *Les Berceaux*. Without playing it, say how many bars it has and where a section starts.
2. Find bar 4 and say what the soprano sings there.
3. Name the chord at the start of bar 2, then play its notes one at a time with the right scroll keys.
4. In bar 4, play only the soprano, then only the left hand.
5. Play from bar 1, pause in bar 3, and say where you stopped.
6. Open the Victoria. Go to bar 41, then find where the triple-time section starts.

Note the time taken, errors, and the participant's own words, especially on the Braille line.
