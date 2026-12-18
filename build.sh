#!/usr/bin/env bash
# 手工构建（不依赖 Gradle）：aapt2 + javac + d8 + zipalign + apksigner
# 需要环境变量 JAVA_HOME（JDK 17）和 ANDROID_SDK_ROOT（含 build-tools 34、platform android-34）
set -euo pipefail
cd "$(dirname "$0")"

: "${JAVA_HOME:?请设置 JAVA_HOME 指向 JDK 17}"
: "${ANDROID_SDK_ROOT:?请设置 ANDROID_SDK_ROOT 指向 Android SDK}"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--Xmx768m}"
export PATH="$JAVA_HOME/bin:$PATH"

BT="$ANDROID_SDK_ROOT/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/android-34/android.jar"
SRC="app/src/main"
BUILD="build"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "[1/6] 编译资源"
"$BT/aapt2" compile --dir "$SRC/res" -o "$BUILD/res.zip"

echo "[2/6] 链接资源生成 APK 骨架"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$SRC/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  "$BUILD/res.zip"

echo "[3/6] 编译 Java"
find "$SRC/java" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "[4/6] 转 DEX"
"$BT/d8" --min-api 21 --lib "$ANDROID_JAR" --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class')
(cd "$BUILD/dex" && zip -q -j ../unsigned.apk classes.dex)

echo "[5/6] 对齐"
"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

echo "[6/6] debug 签名"
# keystore 放在仓库外层固定位置，保证每次构建签名一致、可覆盖安装升级
KEYSTORE="${KEYSTORE:-../debug.keystore}"
if [ ! -f "$KEYSTORE" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$BUILD/tvhome-debug.apk" "$BUILD/aligned.apk"

echo "完成: $BUILD/tvhome-debug.apk"
ls -lh "$BUILD/tvhome-debug.apk"
