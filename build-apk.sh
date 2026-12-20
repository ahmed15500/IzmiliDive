#!/bin/bash
# Manual APK build (no Gradle): aapt2 + javac + d8 + zipalign + apksigner.
# Needs JDK 17 and Android SDK platform 34 + build-tools 34.
set -euo pipefail
cd "$(dirname "$0")"
# CI has no signing/ (excluded from the public repo): fall back to a throwaway
# password so the workflow still verifies the code compiles. Locally the real
# keystore.pass is used, keeping release signatures unchanged.
KEY_PASS="${IZMILIDIVE_KEY_PASS:-$(cat signing/keystore.pass 2>/dev/null || echo izmili-ci-build)}"
JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
BT="$ANDROID_HOME/build-tools/android-14"
AJAR="$ANDROID_HOME/platforms/android-34/android.jar"
export PATH="$JAVA_HOME/bin:$PATH"
chmod +x "$BT"/* 2>/dev/null || true
rm -rf build && mkdir -p build/{compiled,classes,dex}
"$BT/aapt2" compile --dir app/src/main/res -o build/compiled/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$AJAR" --manifest app/src/main/AndroidManifest.xml \
  --min-sdk-version 30 --target-sdk-version 34 --version-code 14 --version-name 14.0 \
  --java build/gen build/compiled/res.zip
find app/src/main/java build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 17 -target 17 -cp "$AJAR" -d build/classes @build/sources.txt
"$BT/d8" --lib "$AJAR" --min-api 30 --output build/dex $(find build/classes -name '*.class')
cd build && zip -q unsigned.apk -j dex/classes.dex && cd ..
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ ! -f signing/debug.keystore ]; then
  mkdir -p signing
  keytool -genkeypair -keystore signing/debug.keystore -alias izmili -keyalg RSA -keysize 2048 \
    -validity 3650 -storepass $KEY_PASS -keypass $KEY_PASS -dname "CN=IzmiliDive, O=Ahmed Bahrawy, C=EG" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks signing/debug.keystore --ks-pass pass:$KEY_PASS --key-pass pass:$KEY_PASS \
  --out IzmiliDive.apk build/aligned.apk
"$BT/apksigner" verify --print-certs IzmiliDive.apk | head -3
ls -lh IzmiliDive.apk
