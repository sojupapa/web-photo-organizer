#!/usr/bin/env bash
# 수동 APK 빌드 + 검증. 사용: tools/build-apk.sh [출력.apk]
set -euo pipefail
AT=${ANDROID_TOOLS:-$HOME/workspace/android-tools}
SRC=$(cd "$(dirname "$0")/.." && pwd)
OUT=${1:-$SRC/build-manual/photo-organizer.apk}
export JAVA_HOME=$AT/jdk-17.0.21.1+2 PATH=$AT/jdk-17.0.21.1+2/bin:$PATH
BT=$AT/sdk/build-tools/34.0.0; AJ=$AT/sdk/platforms/android-34/android.jar
B=$(mktemp -d); trap 'rm -rf "$B"' EXIT
mkdir -p "$B/classes" "$B/dex" "$(dirname "$OUT")"
"$BT/aapt2" compile --dir "$SRC/app/src/main/res" -o "$B/res.zip"
"$BT/aapt2" link -o "$B/unsigned.apk" -I "$AJ" --manifest "$SRC/app/src/main/AndroidManifest.xml" \
  -A "$SRC/app/src/main/assets" --min-sdk-version 26 --target-sdk-version 34 "$B/res.zip"
"$AT/kotlinc/bin/kotlinc" -jvm-target 17 -cp "$AJ:$AT/exif/classes.jar" -d "$B/classes" \
  "$SRC/app/src/main/java/com/sojupapa/photoorganizer/MainActivity.kt"
jar cf "$B/app.jar" -C "$B/classes" .
"$BT/d8" --min-api 26 --lib "$AJ" --output "$B/dex" "$B/app.jar" "$AT/exif/classes.jar" "$AT/kotlinc/lib/kotlin-stdlib.jar"
(cd "$B/dex" && zip -q "$B/unsigned.apk" classes*.dex)
"$BT/zipalign" -f -p 4 "$B/unsigned.apk" "$B/aligned.apk"
"$BT/apksigner" sign --ks "$AT/debug.keystore" --ks-pass pass:android --key-pass pass:android --out "$B/signed.apk" "$B/aligned.apk"
"$BT/zipalign" -c -p 4 "$B/signed.apk" && echo ZIPALIGN_OK
"$BT/apksigner" verify --verbose --print-certs "$B/signed.apk" | grep -E '^Verif|v[23] scheme|SHA-256 digest' | head -5
"$BT/aapt2" dump badging "$B/signed.apk" | grep -E '^package|sdkVersion|targetSdk|uses-permission|launchable'
mv "$B/signed.apk" "$OUT"
if [ -f "$B/signed.apk.idsig" ]; then mv "$B/signed.apk.idsig" "$OUT.idsig"; fi
ls -l "$OUT"; echo BUILD_OK
