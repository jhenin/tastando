#!/bin/sh
# Downloads the GeneralUser GS SoundFont (S. Christian Collins, licence in
# sounds/GeneralUser-GS-LICENSE.txt) at a pinned version into sounds/, and checks it.
# The bank is 32 MB, so it is not kept in git; the simulator and, later, the app use it.
set -eu
COMMIT=684543d5e5efaef08d02be50dcda8d552478fa60 # GeneralUser GS v2.0.3
SHA256=9575028c7a1f589f5770fccc8cff2734566af40cd26ed836944e9a5152688cfe
DIR="$(cd "$(dirname "$0")/.." && pwd)/sounds"
OUT="$DIR/GeneralUser-GS.sf2"

if [ -f "$OUT" ] && echo "$SHA256  $OUT" | sha256sum -c --status; then
    echo "Already there: $OUT"; exit 0
fi
mkdir -p "$DIR"
curl -fL --max-time 600 -o "$OUT.part" \
    "https://raw.githubusercontent.com/mrbumpy409/GeneralUser-GS/$COMMIT/GeneralUser-GS.sf2"
if ! echo "$SHA256  $OUT.part" | sha256sum -c --status; then
    rm -f "$OUT.part"; echo "Checksum mismatch: not installed." >&2; exit 1
fi
mv "$OUT.part" "$OUT"
echo "Installed: $OUT"
