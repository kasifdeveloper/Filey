#!/bin/bash
set -e
export JAVA_HOME=/scratch/work/jdk; export PATH=$JAVA_HOME/bin:$PATH
BT=/scratch/work/sdk/build-tools/34.0.0; AJ=/scratch/work/sdk/platforms/android-34/android.jar; R8=/scratch/work/dl/r8.jar
cd /scratch/work/filey60-proj
rm -rf build; mkdir -p build/gen build/classes build/dex
echo "== resources"
$BT/aapt2 compile --dir app/res -o build/app_res.zip 2>&1 | head -5
$BT/aapt2 link -o build/base.apk -I "$AJ" --manifest app/AndroidManifest.xml -R build/app_res.zip \
  --java build/gen --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 55 --version-name 7.6 --auto-add-overlay 2>&1 | head -8
echo "   R.java: $(find build/gen -name R.java | wc -l)"
echo "== javac"
find app/src build/gen -name "*.java" > build/srcs.txt
javac -J-Xmx900m -nowarn -source 17 -target 17 -encoding UTF-8 -cp "$AJ" -d build/classes @build/srcs.txt > build/javac.log 2>&1 || true
grep -vE "^Picked up|^Note" build/javac.log | head -15
if grep -q "error:" build/javac.log; then echo "JAVAC ERRORS — build rok diya"; exit 1; fi
COUNT=$(find build/classes -name '*.class' | wc -l); echo "   classes: $COUNT"
[ "$COUNT" -ge 30 ] || { echo "JAVAC FAILED"; exit 1; }
echo "== dex"
java -Xmx850m -cp "$R8" com.android.tools.r8.D8 --release --min-api 26 --lib "$AJ" \
  --output build/dex $(find build/classes -name '*.class') > build/dex.log 2>&1 || { grep -vE "Picked up" build/dex.log|head -6; exit 1; }
echo "== package"
cd build && cp base.apk final.apk && cp dex/classes*.dex . && zip -q -9 final.apk classes*.dex
$BT/zipalign -f -p 4 final.apk aligned.apk
$BT/apksigner -JXmx700M sign --ks ${KEYSTORE_PATH} --ks-pass env:KEYSTORE_PASS \
  --key-pass env:KEY_PASS --ks-key-alias ${KEY_ALIAS} --out /scratch/output/Filey-7.6.apk aligned.apk
echo "== verify"
$BT/apksigner verify /scratch/output/Filey-7.6.apk && echo "SIGNATURE OK"
$BT/aapt dump badging /scratch/output/Filey-7.6.apk | grep -E "package:|launchable-activity|sdkVersion"
ls -lh /scratch/output/Filey-7.6.apk
echo "FILEY 2.0 DONE"
