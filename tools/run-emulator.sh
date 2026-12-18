#!/bin/sh
# Builds the test version of the app and opens it in the Android emulator. Keys as in the simulator.
# Needs, from sdkmanager: emulator, system-images;android-31;google_apis;x86_64.
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties")}"
ADB="$SDK/platform-tools/adb"
AVD=musictouch
APP=com.extra.han.musictouch

"$ROOT/gradlew" -q -p "$ROOT" :app:assembleDebug
if ! "$SDK/emulator/emulator" -list-avds | grep -qx "$AVD"; then
    echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n "$AVD" -k "system-images;android-31;google_apis;x86_64"
    # The PC keyboard goes to the app.
    sed -i "s/^hw.keyboard *=.*/hw.keyboard=yes/" "${ANDROID_AVD_HOME:-$HOME/.android/avd}/$AVD.avd/config.ini"
fi
if ! "$ADB" devices | grep -q '^emulator-.*device$'; then
    # A wide screen, for the line of 32 cells. Further arguments go to the emulator (-no-window...).
    setsid "$SDK/emulator/emulator" -avd "$AVD" -skin 1000x500 -prop qemu.hw.mainkeys=1 \
        -no-snapshot -no-boot-anim -no-metrics "$@" > "${TMPDIR:-/tmp}/music-touch-emulator.log" 2>&1 < /dev/null &
    "$ADB" wait-for-device
    until [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 1; done
fi
"$ADB" install -r "$ROOT/app/build/outputs/apk/debug/app-debug.apk" > /dev/null
"$ADB" shell am start -n "$APP/.MainActivity" > /dev/null
echo "Running. What it logs: $ADB logcat -s MusicTouch"
