#!/bin/sh
# Publishes app/build/device/music-touch.apk on GitHub, where the app looks for its updates.
# Before: raise versionCode and versionName in app/build.gradle.kts, then tools/build-device-apk.sh.
set -eu
REPO=jhenin/music-touch # as in UPDATE_URL, app/build.gradle.kts
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties")}"
TOOLS="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
APK="$ROOT/app/build/device/music-touch.apk"
[ -e "$APK" ] || { echo "No APK: run tools/build-device-apk.sh first." >&2; exit 1; }

"$TOOLS/apksigner" verify "$APK"
PACKAGE="$("$TOOLS/aapt2" dump badging "$APK" | sed -n '/^package:/p')"
CODE="$(echo "$PACKAGE" | sed "s/.* versionCode='\([^']*\)'.*/\1/")"
NAME="$(echo "$PACKAGE" | sed "s/.* versionName='\([^']*\)'.*/\1/")"
grep -q "versionCode = $CODE\$" "$ROOT/app/build.gradle.kts" ||
    { echo "The APK is version $CODE, not that of app/build.gradle.kts: build it again." >&2; exit 1; }

# The app compares version codes: one that does not go up would never be offered.
LAST="$(gh release list --repo "$REPO" --limit 1 --json tagName --jq '.[].tagName')"
if [ -n "$LAST" ]; then
    OLD="$(gh release download "$LAST" --repo "$REPO" --pattern version.properties --output - | sed -n 's/^versionCode=//p')"
    [ "$CODE" -gt "$OLD" ] || { echo "Version code $CODE is not above the published $OLD." >&2; exit 1; }
fi

DIR="$(mktemp -d)"
trap 'rm -rf "$DIR"' EXIT
printf 'versionCode=%s\nversionName=%s\n' "$CODE" "$NAME" > "$DIR/version.properties"
gh release create "v$NAME" "$APK" "$DIR/version.properties" --repo "$REPO" --title "Music Touch $NAME" --notes "" --latest
