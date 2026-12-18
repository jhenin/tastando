# music-touch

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
- **No blank cell for silence**: row 3 marks silence (dot 3 first half, dot 6 second half, hyphen
  3-6 for both). Blank slot = a note still held. Bar marks: 1-2-3 thin, 1-6 thick (section start).
  Cursor: dots 7-8 (the usual Braille display convention). Row 1 = first staff, row 2 = others.
- Pages start on a bar and never shift while the cursor stays on them (no moving dots under fingers).
- Speech only on demand (describe); moves and selections are heard, not spoken. Music pauses for a
  description; the short step and speed confirmations are spoken over the music, which goes on.
- While playing, the cursor follows the music cell by cell, whatever the step; changing voice,
  speed or step never restarts or stops it (a single note does pause it).
- Right scroll keys = one vertical axis: everything, staves, voices, then single notes at the cursor.
- Locations use the words sighted musicians use: bar numbers, rehearsal marks. Never printed page
  or line in what is said (they only make sense in print).
- Trials must be with blind musicians; the developer's eyes-off tests are only sanity checks.
- Before changing an interaction, check it against these rules and ask the user if it conflicts.

## Build and test
- `./gradlew test` (core + simulator). `./gradlew :simulator:run --args=samples/little-waltz.musicxml`.
- `SimulatorTest.drawsThePreview` writes `simulator/build/previews/device.png`: read it to check
  the drawing without opening a window. Launching the real simulator speaks aloud (spd-say).
- JDK 21 from the system (`openjdk-21-jdk`). If Gradle reports a missing compiler after a JDK
  change, `./gradlew --stop` (stale toolchain probe in the daemon).
- `samples/*.musicxml` are original pieces written by `samples/generate.py`
  (`python3 -I samples/generate.py samples`); tests depend on their exact content.
  `samples/Victoria.mxl` (user-supplied, CPDL, freely distributable) is the long-score test
  (`LongScoreTest`): 74 bars, four voices, untyped credits only (so no title is read).
- Speech prefers the Pico engine; the user's speech server runs permanently (`-t 0`), so a newly
  installed engine appears only after that server restarts. Don't kill it without asking.

## Code map
- `core/` pure Kotlin, no AWT/Android (the Android app will reuse it). Times are exact `Frac`
  in quarter notes. `MusicXmlReader` (DOM only, external entities off) → `Score` →
  `Navigation` (layers, stops per `Step`) → `Timeline` (cells, pages, routing) and `Describer`
  (all text via `Words`, to be subclassed for French) → `Explorer` (the state machine; every
  control ends in `press`). Device access only through `BrailleLine`, `Synth`, `Speech`
  (`Ports.kt`); single-threaded, callbacks on the caller's thread.
- All bindings in one table: `KeyMap.DEFAULT` (`Keys.kt`); AZERTY mapping in
  `simulator/.../Keyboard.kt` (`Azerty`).
- Test fakes: `core/src/test/.../Fixtures.kt` (`FakeSynth` lets a test fire playback marks).

## Device facts (unofficial `github.com/emassey0135/braillesense-sdk`, Apache-2.0, made for the 7)
- An app gets the Braille keys only if its package starts with `com.extra.han.`.
- Reported working on a BrailleSense 6 / 6 Mini in its open PRs #1 and #2 (unmerged): routing keys
  send 352+ (decoded as `Route`); the 6's settings provider is locked by firmware 9.0.85194.
- Scroll key codes known on the 7 only (`0x400000`, `0x1000000`, `0x800000`, `0x2000000`); media
  button codes unknown; Record reportedly acts as Android Back. A probe app is planned to confirm.
- The final app must package its own SoundFont and synthesiser (requirement from the user); choose
  a bank whose licence allows redistribution, and use the same bank in the simulator.
- The app speaks the device's language (`FrenchWords.forLanguage(Locale)`; English otherwise); the
  voice follows `Words.language`. The simulator does the same from the system locale; `--lang fr`
  or `MUSIC_TOUCH_LANG=fr` override it for tests. French octaves: middle C = do 3.
- Sound bank: GeneralUser GS v2.0.3, fetched by `tools/fetch-soundfont.sh` (pinned commit and
  sha256) into `sounds/` (git-ignored); the simulator loads it first, the app will ship it.
- Android SDK in `~/Android/Sdk` (platform 37, build-tools 36 and 37, platform-tools; licences
  accepted at the user's request on 2026-12-18). `local.properties` points to it (git-ignored);
  `settings.gradle.kts` includes the Android modules only when an SDK is found.
- `probe/`: the device probe app (`com.extra.han.musictouch.probe`, AGP 9.5.3, minSdk 31). It uses
  the SDK's AIDL files copied unchanged (Apache-2.0, see `probe/third_party/`), not the whole SDK
  (which needs the NDK for liblouis). Its log, in Download on the device, will settle the key codes.

## Working with this user
- Plans first for design changes (they use plan mode); keep them short and concrete.
- Don't commit unless asked. `bibliography/` holds copyrighted PDFs: never publish it.
