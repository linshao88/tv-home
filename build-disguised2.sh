#!/usr/bin/env bash
# 深度伪装版构建：复制主源码 -> 改包名 com.linshao.tvassistant ->
# 覆盖 variants/disguised2 的 manifest/strings/图标 -> 同 build.sh 流水线。
# 产物 ../tvhome-disguised2.apk，不覆盖普通版与 1.8 伪装版。
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$PWD/../toolchain/jdk17}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$PWD/../toolchain/sdk}"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--Xmx768m}"
export PATH="$JAVA_HOME/bin:$PATH"

BT="$ANDROID_SDK_ROOT/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/android-34/android.jar"
BUILD="build-disguised2"
SRC="$BUILD/src"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "[0/6] 复制源码并改包名/覆盖变体文件"
cp -r app/src/main "$SRC"
mv "$SRC/java/com/linshao/tvhome" "$SRC/java/com/linshao/tvassistant"
sed -i 's/^package com\.linshao\.tvhome;/package com.linshao.tvassistant;/' \
  "$SRC"/java/com/linshao/tvassistant/*.java
cp variants/disguised2/AndroidManifest.xml "$SRC/AndroidManifest.xml"
cp variants/disguised2/strings.xml "$SRC/res/values/strings.xml"
cp variants/disguised2/ic_launcher.png "$SRC/res/mipmap-xxxhdpi/ic_launcher.png"
rm -f "$SRC/res/drawable-nodpi/banner.png"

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

echo "[6/6] 固定 keystore 签名"
KEYSTORE="${KEYSTORE:-../debug.keystore}"
"$BT/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android --key-pass pass:android \
  --out ../tvhome-disguised2.apk "$BUILD/aligned.apk"

"$BT/apksigner" verify --verbose ../tvhome-disguised2.apk | head -5
ls -lh ../tvhome-disguised2.apk
