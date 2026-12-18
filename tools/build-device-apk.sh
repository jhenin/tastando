#!/bin/sh
# Builds the app for the BrailleSense and signs it: app/build/device/music-touch.apk.
# Asks for the password of the key made by tools/create-signing-key.sh, and keeps it nowhere.
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
KEY="${MUSIC_TOUCH_SIGNING_DIR:-$HOME/.config/music-touch/signing}/music-touch.keystore"
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties")}"
TOOLS="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
OUT="$ROOT/app/build/device/music-touch.apk"
[ -e "$KEY" ] || { echo "No signing key: $KEY. Run tools/create-signing-key.sh, or restore your backup." >&2; exit 1; }

rm -f "$OUT" "$OUT.part" # never leave an older one to be sent by mistake
"$ROOT/gradlew" -q -p "$ROOT" :app:assembleRelease
mkdir -p "$(dirname "$OUT")"
trap 'rm -f "$OUT.part"' EXIT
"$TOOLS/apksigner" sign --ks "$KEY" --ks-key-alias music-touch --v4-signing-enabled false \
    --out "$OUT.part" "$ROOT/app/build/outputs/apk/release/app-release-unsigned.apk" ||
    { echo "Not signed: wrong password? Nothing was made." >&2; exit 1; }
"$TOOLS/zipalign" -c 4 "$OUT.part"
"$TOOLS/apksigner" verify "$OUT.part"
mv "$OUT.part" "$OUT"
echo "Ready: $OUT"
