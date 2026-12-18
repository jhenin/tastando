#!/bin/sh
# Creates, once, the key that signs the app for other people's devices. keytool asks for a
# password, which is written nowhere: without it the key is useless.
# Back up the key file. An update installs over an earlier version only if it has the same key.
set -eu
DIR="${MUSIC_TOUCH_SIGNING_DIR:-$HOME/.config/music-touch/signing}"
KEY="$DIR/music-touch.keystore"
[ ! -e "$KEY" ] || { echo "There is already a key, left as it is: $KEY" >&2; exit 1; }
command -v keytool > /dev/null || { echo "keytool not found: it comes with the JDK." >&2; exit 1; }

umask 077
mkdir -p "$DIR"
echo "Choose a long password, without accents. Nothing shows while you type."
# The name is public, in every APK: no personal details. Valid for about 100 years.
keytool -genkeypair -keystore "$KEY" -storetype PKCS12 -alias music-touch -keyalg RSA -keysize 4096 \
    -validity 36500 -dname "CN=Music Touch"
echo "Created. Back up this file, and keep the password elsewhere: $KEY"
