#!/usr/bin/env bash
# Gradle 없이 aapt2 + javac + d8 + zipalign + apksigner 로 APK 빌드
set -euo pipefail
cd "$(dirname "$0")"

TOOLCHAINS="$(cd ../toolchains && pwd)"
export JAVA_HOME="$TOOLCHAINS/jdk17"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$TOOLCHAINS/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
OUT="$PWD/build"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res-compiled"

echo "== aapt2 compile"
"$BT/aapt2" compile --dir res -o "$OUT/res-compiled/res.zip"

echo "== aapt2 link"
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  "$OUT/res-compiled/res.zip"

echo "== javac"
find src -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 \
  -cp "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "== d8"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 \
  --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "== add classes.dex"
cp "$OUT/app-unsigned.apk" "$OUT/app-with-dex.apk"
(cd "$OUT/dex" && zip -q "$OUT/app-with-dex.apk" classes.dex)

echo "== zipalign"
"$BT/zipalign" -f -p 4 "$OUT/app-with-dex.apk" "$OUT/app-aligned.apk"

KEYSTORE="$PWD/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
  echo "== generate debug keystore"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MW KeyMapper Debug,O=Hatch,C=KR"
fi

FINAL="$HOME/workspace/your_files/ModernWarships-KeyMapper-v0.18.apk"
mkdir -p "$(dirname "$FINAL")"
echo "== apksigner sign"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$FINAL" "$OUT/app-aligned.apk"

echo "== apksigner verify"
"$BT/apksigner" verify --verbose "$FINAL"
echo "== aapt2 dump badging"
"$BT/aapt2" dump badging "$FINAL"
ls -lh "$FINAL"
sha256sum "$FINAL"
