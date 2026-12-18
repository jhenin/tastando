# Music Touch probe

A small app that finds out what the BrailleSense 6 gives an app, before the real app is written:
which codes its scroll keys, front buttons and routing keys send, how wide its Braille line is,
whether raw dots (7 and 8 included) reach the cells, and whether the device's speech answers.
Everything is written to the screen, to logcat (tag `MusicTouchProbe`) and to a text file in the
device's **Download** folder, `music-touch-probe-<date>-<time>.txt`.

## Build

```
./gradlew :probe:assembleDebug
```

The APK is `probe/build/outputs/apk/debug/probe-debug.apk`. It needs the Android SDK
(`local.properties` with `sdk.dir=…`, or `ANDROID_HOME`).

## On the device

1. Install the APK: with a computer, `adb install probe-debug.apk`; without one, copy it to the
   device and open it from the File Manager (Android asks to allow installing from there once).
2. Open **Music Touch probe**. The launcher lists it under Programs (its package starts with
   `com.extra.han.`, the only kind the device yields the Braille keys to). A beep sounds, then it
   speaks its instructions, in French if the device is in French.
3. Press each key once, slowly, and wait for it to be named:
   - the four scroll keys at the ends of the Braille line (left up, left down, right up, right down);
   - the five buttons on the front edge, from left to right;
   - a few routing keys (first, middle, last cell);
   - Space with a few dots, a few dots alone, Enter, Backspace;
   - Enter alone switches the cells between a line of the music map and a dot test.
4. Read the cells: the dot test should show cell 1 with dot 1 alone, cell 2 dot 2 alone, … cell 8
   dot 8 alone, cell 10 all eight dots. Note anything different.
5. Leave with Space + Z (dots 1 3 5 6), or Home.
6. Send back the file from the Download folder.

The probe takes the keys and the display only while it is in front, and gives them back as soon as
it leaves, as the device's own apps do. It changes no setting.
