# tastando

Score explorer for blind musicians on the HIMS BrailleSense 6 (Android 12, 32 cells). Music is
heard; the Braille line is only a tactile map of time. Read `README.md` for controls and the
Braille line encoding.

## Who and what
- The developer is sighted, French, on an AZERTY keyboard (Linux, X11). A real BrailleSense 6 is
  reachable only through someone else: everything must be testable in the PC simulator first.
- First users: blind musicians who do **not** read Braille music. First use: studying scores.
- Main controls by design: front media buttons (thumbs) and the scroll keys at each end of the
  line (little fingers), so the hands stay on the line.

## Design rules (decided with the user, from `bibliography/`, mainly Challis & Edwards 2000)
- Every key acts the instant it is pressed: **no double presses, no timed holds**.
- **Every cell is time, one meaning per row** (columns = halves of the cell): row 1 bars (dot 1
  bar start, 1-4 section start, read at a glance along the top); row 2 note starts on all staves;
  row 3 a note still held (hyphen 3-6 when held throughout); a blank half is a rest; row 4 the
  cursor (dots 7-8, the usual Braille display convention). Challis & Edwards warn against
  *excessive* empty space, not blank cells: held notes are long and common, rests rarer, so
  blank = rest. No bar-line cells; one full cell ends
  the score. The line only maps time: never encode the music itself in Braille, it is heard.
- **One set of line conventions for all countries** (the app will be international): note and held
  cells are lower cells that read as the same punctuation in most tables (2-6 "?", 2-5 ":", 3-6
  "-"); only bar cells vary. Check changes with the simulator's reading line, in several tables.
- Pages start on a bar and never shift while the cursor stays on them (no moving dots under fingers).
- Speech only on demand (describe); moves and selections are heard, not spoken. Music pauses for a
  description; the short step and speed confirmations are spoken over the music, which goes on.
- While playing, the cursor follows the music cell by cell, whatever the step; changing voice,
  speed or step never restarts or stops it (a single note does pause it). Experiment: Back /
  Forward and routing keys while playing move the music there and it plays on; start, end and go to
  bar still pause.
- Right scroll keys = one vertical axis: everything, staves, voices, then single notes at the cursor.
- Locations use the words sighted musicians use: bar numbers, rehearsal marks. Never printed page
  or line in what is said (they only make sense in print).
- Trials must be with blind musicians; the developer's eyes-off tests are only sanity checks.
- Before changing an interaction, check it against these rules and ask the user if it conflicts.

## Build and test
- `./gradlew test` (core + simulator). `./gradlew :simulator:run --args=samples/berceaux.mxl`.
- `tools/build-device-apk.sh` builds and signs `app/build/device/tastando.apk` (ARM only). It asks
  for the key's password, which only the user knows: they run it, in their own terminal. Never ask
  for the password, replace the key (`~/.config/tastando/signing/`) or sign with another. The APK is
  what the user hands to the helper (the app's README and LISEZMOI are for that
  helper only). Needs `tools/fetch-fluidsynth-android.sh` once (`app/native/`, git-ignored; NDK).
- Updates: Enter+U (`Updater`) reads `version.properties` and `tastando.apk` from the latest GitHub
  release of `jhenin/tastando`. For a new version: raise `versionCode` and `versionName`, build, then
  `tools/publish-app.sh` (it publishes: only when the user asks). Debug builds look at
  `http://10.0.2.2:8099/` instead (the PC). Only the scores in `packedScores` (`app/build.gradle.kts`) go
  into the APK, which is public: check the rights before adding one.
- `tools/run-emulator.sh [-no-window ...]` runs the debug build (x86_64) in an Android 12 emulator,
  with the simulator's PC keys (`PcKeyboard`). Chords can be injected: `adb shell am broadcast -a
  tastando.CHORD --ei chord 8192`. Log: `adb logcat -s Tastando`. No HIMS services there.
- `SimulatorTest.drawsThePreview` writes `simulator/build/previews/device.png`: read it to check
  the drawing without opening a window. Launching the real simulator speaks aloud (spd-say).
- JDK 21 from the system (`openjdk-21-jdk`). If Gradle reports a missing compiler after a JDK
  change, `./gradlew --stop` (stale toolchain probe in the daemon).
- `core/src/test/scores/*.musicxml` are short original pieces for the tests, which depend on their
  exact content. `samples/berceaux.mxl` (user-supplied from IMSLP, typeset by David Galvin, CC BY 3.0: keep
  the credit; exported from the `.mscz` by MuseScore): voice and piano, with hairpins.
  `samples/Victoria.mxl` (user-supplied, CPDL, freely distributable) is the long-score test
  (`LongScoreTest`): 74 bars, four voices, untyped credits only (so no title is read).
- Speech prefers the Pico engine; the user's speech server runs permanently (`-t 0`), so a newly
  installed engine appears only after that server restarts. Don't kill it without asking.

## Code map
- `core/` pure Kotlin, no AWT/Android (the Android app uses it too). Times are exact `Frac`
  in quarter notes. `MusicXmlReader` (DOM only, external entities off) → `Score` →
  `Navigation` (layers, stops per `Step`) → `Timeline` (cells, pages, routing) and `Describer`
  (all text via `Words`, to be subclassed for French) → `Explorer` (the state machine; every
  control ends in `press`). Device access only through `BrailleLine`, `Synth`, `Speech`
  (`Ports.kt`); single-threaded, callbacks on the caller's thread.
- The line's dot conventions are data, not code: `core/src/main/resources/org/tastando/core/
  braille-line.properties`, loaded by `LineConventions` (which refuses confusable values). The app
  gets it inside the core library; the simulator draws from it too. Change dots there only.
- Under the simulated line, each cell as standard Braille text (`BrailleReader`, liblouis via
  `python3-louis`, French integral or UEB grade 1 by language; dots 7-8 left out): to check the
  conventions against Braille readers' habits.
- `synth/` (Kotlin/JVM, no AWT/Android): `FluidSynth`, the `Synth` port on libfluidsynth 2.x through
  JNA (`FluidLib`). Its sequencer times notes on the audio clock; marks and `positionMs` read that
  clock. Its tests render to memory, without a sound card. MuseScore, Verovio and alphaTab were
  considered for playback and set aside: our score-to-notes layer (`Playback`, `Dynamics`) stays.
- Held notes swell by MIDI expression (`Swell`), which can only lower a channel: overlapping notes
  are struck at the loudest level they will reach. Not for pianos, which keep one level per note.
- All bindings in one table: `KeyMap.DEFAULT` (`Keys.kt`); AZERTY mapping in
  `simulator/.../Keyboard.kt` (`Azerty`).
- Test fakes: `core/src/test/.../Fixtures.kt` (`FakeSynth` lets a test fire playback marks).

## Device facts (unofficial `github.com/emassey0135/braillesense-sdk`, Apache-2.0, made for the 7)
- An app gets the Braille keys only if its package starts with `com.extra.han.`.
- Reported working on a BrailleSense 6 / 6 Mini in its open PRs #1 and #2 (unmerged): routing keys
  send 352+ (decoded as `Route`); the 6's settings provider is locked by firmware 9.0.85194.
- Scroll key codes known on the 7 only (`0x400000`, `0x1000000`, `0x800000`, `0x2000000`); media
  button codes unknown; Record reportedly acts as Android Back. The app's log will confirm.
- The manual: the front Media Mode switch must be at the far left for the app to get the buttons; even
  so, in ordinary apps Play = Recent Apps, Stop = main menu, Record = Back. Hence the Braille-key
  equivalents, taken from the device's standard keys (Space+1/4, Space+126/345, Space, Backspace).
- Keys the app does not use must be answered "not taken", so the device's own commands keep working.
- The final app must package its own SoundFont and synthesiser (requirement from the user); choose
  a bank whose licence allows redistribution, and use the same bank in the simulator.
- The app speaks the device's language (`FrenchWords.forLanguage(Locale)`; English otherwise); the
  voice follows `Words.language`. The simulator does the same from the system locale; `--lang fr`
  or `TASTANDO_LANG=fr` override it for tests. French octaves: middle C = do 3.
- Sound bank: GeneralUser GS v2.0.3, fetched by `tools/fetch-soundfont.sh` (pinned commit and
  sha256) into `sounds/` (git-ignored); the simulator loads it first, the app will ship it.
- Android SDK in `~/Android/Sdk` (platform 37, build-tools 36 and 37, platform-tools; licences
  accepted at the user's request on 2026-12-18). `local.properties` points to it (git-ignored);
  `settings.gradle.kts` includes the Android modules only when an SDK is found.
- `app/` (`com.extra.han.tastando`, AGP 9.5.3, minSdk 31): `DeviceKeys` is the only place with device
  codes; `HanKeys` and `HanOutputPort` reach the HIMS services, held only while the app is in front.
  It uses the SDK's AIDL files copied unchanged (Apache-2.0, see `app/third_party/`), not the whole
  SDK (which needs the NDK for liblouis). Its log, in Download on the device, will settle the codes.

## Working with this user
- Plans first for design changes (they use plan mode); keep them short and concrete.
- Licence: GPL-3.0-or-later. Credits for what others made: `README.md` and the app's
  `assets/licences/README.txt`; keep both up to date when adding a library or a score.
- Don't commit unless asked. `bibliography/` holds copyrighted PDFs: never publish it.
