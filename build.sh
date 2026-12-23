#!/bin/zsh
set -euo pipefail
cd "$(dirname "$0")"

SDK="$HOME/Library/Android/sdk"
BT="$SDK/build-tools/36.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
KS="$HOME/.android/debug.keystore"
OUT="$PWD/deliverables/qoder-voice-call-1.1.0.apk"
WORK="$PWD/build/app"

# 1) 先跑纯 Java 决策状态机测试
TEST_CLASSES="$PWD/build/test-classes"
rm -rf "$TEST_CLASSES"
mkdir -p "$TEST_CLASSES"
javac -encoding UTF-8 -d "$TEST_CLASSES" \
  src/com/hugh/qodercall/AutomationDecider.java \
  tests/com/hugh/qodercall/AutomationDeciderTest.java
java -cp "$TEST_CLASSES" com.hugh.qodercall.AutomationDeciderTest

# 2) 编译资源
rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex"
"$BT/aapt2" compile --dir res -o "$WORK/res.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest src/AndroidManifest.xml --min-sdk-version 28 --target-sdk-version 34 \
  "$WORK/res.zip"

# 3) 编译并 DEX
sources=()
while IFS= read -r f; do sources+=("$f"); done < <(find src -name '*.java' | sort)
javac -encoding UTF-8 --release 8 -Xlint:-options -cp "$ANDROID_JAR" -d "$WORK/classes" "${sources[@]}"
classes=()
while IFS= read -r f; do classes+=("$f"); done < <(find "$WORK/classes" -name '*.class' | sort)
"$BT/d8" --lib "$ANDROID_JAR" --min-api 28 --output "$WORK/dex" "${classes[@]}"

python3 - "$WORK/unsigned.apk" "$WORK/dex/classes.dex" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], 'a', compression=zipfile.ZIP_STORED) as z:
    z.write(sys.argv[2], 'classes.dex')
PY

"$BT/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias androiddebugkey \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --ks-pass pass:android --key-pass pass:android --out "$OUT" "$WORK/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT"
"$BT/zipalign" -c 4 "$OUT"
"$BT/aapt" dump badging "$OUT" | head -6
echo "APK permissions:"
"$BT/aapt" dump permissions "$OUT"
ls -lh "$OUT"
