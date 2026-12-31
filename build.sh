#!/bin/bash
# Filey — build script (zero Gradle, pure Java)
# Needs: JDK 17, Android SDK build-tools 34.0.0 + platform android-34, R8/D8 jar.
set -e

# ---- Configure (env vars override the defaults) ----
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
BT="${BUILD_TOOLS:-$SDK/build-tools/34.0.0}"
AJ="${ANDROID_JAR:-$SDK/platforms/android-34/android.jar}"
D8_JAR="${D8_JAR:-$HOME/r8.jar}"
KEYSTORE="${KEYSTORE:-keystore/signing.keystore}"
KS_PASS="${KS_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-filey}"
KEY_PASS="${KEY_PASS:-$KS_PASS}"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1}"
OUT="${OUT:-Filey-${VERSION_NAME}.apk}"
# -----------------------------------------------------

cd "$(dirname "$0")"
case "$OUT" in /*) ;; *) OUT="$PWD/$OUT" ;; esac
rm -rf build; mkdir -p build/gen build/classes build/dex
echo "== resources"
"$BT/aapt2" compile --dir res -o build/app_res.zip 2>&1 | head -5
"$BT/aapt2" link -o build/base.apk -I "$AJ" --manifest AndroidManifest.xml -R build/app_res.zip \
  --java build/gen --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" --auto-add-overlay 2>&1 | head -8
echo "   R.java: $(find build/gen -name R.java | wc -l)"
echo "== javac"
find src build/gen -name "*.java" > build/srcs.txt
javac -J-Xmx900m -nowarn -source 17 -target 17 -encoding UTF-8 -cp "$AJ" -d build/classes @build/srcs.txt > build/javac.log 2>&1 || true
grep -vE "^Picked up|^Note" build/javac.log | head -15
if grep -q "error:" build/javac.log; then echo "JAVAC ERRORS — build stopped"; exit 1; fi
COUNT=$(find build/classes -name '*.class' | wc -l); echo "   classes: $COUNT"
echo "== dex"
java -Xmx850m -cp "$D8_JAR" com.android.tools.r8.D8 --release --min-api 26 --lib "$AJ" \
  --output build/dex $(find build/classes -name '*.class') > build/dex.log 2>&1 || { grep -vE "Picked up" build/dex.log | head -6; exit 1; }
echo "== package"
cd build && cp base.apk final.apk && cp dex/classes*.dex . && zip -q -9 final.apk classes*.dex
"$BT/zipalign" -f -p 4 final.apk aligned.apk
"$BT/apksigner" -JXmx700M sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KEY_PASS" --ks-key-alias "$KEY_ALIAS" --out "$OUT" aligned.apk
cd ..
echo "== verify"
"$BT/apksigner" verify "$OUT" && echo "SIGNATURE OK"
"$BT/aapt" dump badging "$OUT" | grep -E "package:|launchable-activity|sdkVersion"
ls -lh "$OUT"
echo "DONE"
