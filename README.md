# music-touch

A score explorer for blind musicians, for the HIMS BrailleSense 6. The music is heard; the
Braille line only shows a map of time under the fingers. Prototype stage: a PC simulator of the
device, and the music logic that the Android app will reuse.

## Run

```
./gradlew :simulator:run --args=samples/little-waltz.musicxml
./gradlew :simulator:run --args=samples/Victoria.mxl
./gradlew test
```

Run `tools/fetch-soundfont.sh` once: it downloads GeneralUser GS (32 MB, the sound bank the
device app will ship) into `sounds/`. The simulator speaks the system's language (French or
English); add `--lang fr` or `--lang en` to choose, e.g.
`./gradlew :simulator:run --args="--lang fr samples/Victoria.mxl"`.

Needs a JDK 21. Speech uses `spd-say` (Speech Dispatcher) when it is installed, with the SVOX
Pico voice if the speech server offers it (package `speech-dispatcher-pico`); what is said is
also shown in the developer panel. Without GeneralUser GS, sound falls back to the system's
General MIDI bank in `/usr/share/sounds/sf2/`.

## Controls

The main controls stay under the hands that rest on the Braille line: thumbs on the front edge,
little fingers on the scroll keys at each end of the line.

| Device | Simulator (AZERTY) | Action |
|---|---|---|
| Back / Forward | `C` / `,` | Previous / next step, and hear it |
| Play | `N` | Play from the cursor / pause |
| Stop | `B` | While playing: stop and go back to where playing started. Otherwise: play the chord at the cursor as an arpeggio |
| Record | `V` | Unused for now |
| Left scroll up / down | `A` / `Q` | Larger / smaller step: section, Braille page, bar, beat, note |
| Right scroll up / down | `P` / `M` | One vertical axis: everything, each staff, each voice, then each note sounding at the cursor, top to bottom. Each press plays the new choice (while playing, the music goes on in a new staff or voice). Moving the cursor from a single note keeps its voice. Describing names the choice |
| Routing key | click above a cell | Jump there and hear it; on the cursor's cell: describe, press again for details. On the end cell: "end of the score" |
| Enter | `Enter` | Describe at the cursor |
| Braille keys dots 1 2 3 / 4 5 6, space | `F D S` / `J K L`, space bar | Chords below |
| Space + 3 / Space + 6 | | Slower / faster |
| Space + 2 / Space + 5 | | Wider / narrower cells; the widest is one bar per cell, a whole piece on a few pages |
| Space + G (1 2 4 5) | | Go to a bar: type its number (Braille digits, a to j; the number sign is optional), then Enter. The line shows the number as it is typed; any other key cancels |
| Space + 1 2 3 / Space + 4 5 6 | | Start / end |
| Space + E (1 5) | | Cancel: leave number entry, stop speech |
| Space + H (1 2 5) | | Spoken help |
| Space + O (1 3 5) | | Open a score |

Simulator only: `F9` developer panel, `F10` hide the dots, `F11` hide the standard Braille
reading under the line (each cell as French or English Braille text, through liblouis:
package `python3-louis`), `Ctrl+O` open, View menu for 20, 32
or 40 cells. All bindings are in `core/.../Keys.kt` (`KeyMap.DEFAULT`) and
`simulator/.../Keyboard.kt` (`Azerty`).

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
- These dots are set in one data file, `core/src/main/resources/org/musictouch/core/braille-line.properties`,
  read by the app and the simulator alike. A change that would make two meanings look alike is
  refused when it loads.
- At the widest setting each cell is a whole bar, and only sections are marked.
- The line shows fixed pages that start on a bar line. During playback the page stays still and
  the cursor moves cell by cell, whatever the step size; a short sound marks a page turn. A pause
  leaves the cursor where the music was, and moving on starts from there.

These choices follow Challis and Edwards (2000), *Design principles for tactile interaction*:
show the shape of the piece, avoid empty space, keep marks simple, no double presses, nothing
moving under the fingers. Every key acts the instant it is pressed: no double presses, no timed
holds. They are hypotheses to test with blind musicians.

## Layout

- `core/`: pure Kotlin, no desktop or Android code. MusicXML reading (`MusicXmlReader`), the
  score model, navigation, the Braille timeline, descriptions (all wording in `Words`, to
  translate by subclassing), and `Explorer`, which turns each control into an action. It talks to
  the device only through `BrailleLine`, `Synth` and `Speech` (`Ports.kt`).
- `simulator/`: the device drawn on screen, with sound from the JDK's MIDI synthesiser.
- `samples/`: two short original scores used by the tests, and Victoria's *O magnum mysterium*
  (four voices, 74 bars; edition by Miguel Astor, CPDL, freely distributable) for a long score.
- Playback: parts spread from left to right, strong beats a little louder, sung or slurred notes
  joined, some reverb.
- `bibliography/`: papers and pages consulted (copyrighted, not in the repository).

## Not done yet

- The device probe and the Android app (they need the Android SDK). On the BrailleSense, the
  keys and the display come from the unofficial `braillesense-sdk`; whether the media buttons and
  scroll keys reach an app on the BrailleSense 6 is not yet confirmed.
- First and second endings are announced but not marked on the line; playback follows the
  written order without taking repeats.
- Sound on the device: Android offers no General MIDI synthesiser an app can play notes on, so
  the app must ship its own synthesiser and sound bank (a SoundFont). The simulator should use
  the same bank so that what is tested is what is heard.
- Time-wise MusicXML, percussion (approximate), mid-bar changes of key or meter.

## Trial script (draft)

To run with blind musicians, not blindfolded sighted people. Before each task, explain only the
controls it needs.

1. Open the waltz. Without playing it, say how many bars it has, whether it starts with a pickup,
   where a section starts, and where there is a repeat.
2. Find bar 4 and say what the right hand plays there.
3. Name the chord at the start of bar 2, then play its notes one at a time with the right scroll keys.
4. In bar 4, play only voice 2 of the right hand, then only the left hand.
5. Play from bar 1, pause in bar 3, and say where you stopped.

Note the time taken, errors, and the participant's own words, especially on the Braille line.
