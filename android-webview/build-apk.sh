#!/usr/bin/env bash
# 不依赖 Gradle / Android Studio 的最小 APK 构建脚本
# 需要：JDK 11+、Android SDK 的 build-tools 与 platform、zip、unzip
# 用法：ANDROID_SDK=~/android-sdk ./build-apk.sh
set -euo pipefail

# 优先使用 JAVA_HOME 里的 JDK（本机默认只有 JRE，没有 javac）
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  PATH="$JAVA_HOME/bin:$PATH"
fi

SDK="${ANDROID_SDK:-$HOME/android-sdk}"
BT="$SDK/android-14"          # build-tools 34.0.0 解压后的目录名
PLATFORM="$SDK/android-34"
ANDROID_JAR="$PLATFORM/android.jar"

HERE="$(cd "$(dirname "$0")" && pwd)"
PROJ="$(cd "$HERE/.." && pwd)"
OUT="$PROJ/dist-apk"
WORK="$HERE/.build"

for f in "$BT/aapt2" "$BT/d8" "$BT/apksigner" "$BT/zipalign" "$ANDROID_JAR"; do
  [ -e "$f" ] || { echo "缺少 $f，请检查 ANDROID_SDK"; exit 1; }
done

rm -rf "$WORK"; mkdir -p "$WORK/compiled" "$WORK/classes" "$WORK/dex" "$OUT"

# 0. 前端产物（单文件）必须存在
[ -f "$PROJ/dist/index.html" ] || (cd "$PROJ" && node tools/build.mjs)

echo "[1/7] 编译资源"
"$BT/aapt2" compile --dir "$HERE/res" -o "$WORK/compiled/res.zip"

echo "[2/7] 链接资源与清单"
"$BT/aapt2" link \
  -o "$WORK/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$HERE/AndroidManifest.xml" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --auto-add-overlay \
  "$WORK/compiled/res.zip"

echo "[3/7] 编译 Java"
javac -nowarn -source 8 -target 8 \
  -classpath "$ANDROID_JAR" \
  -d "$WORK/classes" \
  "$HERE/src/com/sanguo/card/MainActivity.java" 2>&1 | grep -v "bootstrap class path" || true

echo "[4/7] 生成 dex"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 23 --release \
  --output "$WORK/dex" \
  $(find "$WORK/classes" -name '*.class')

echo "[5/7] 打包 assets 与 dex"
cp "$WORK/dex/classes.dex" "$WORK/classes.dex"
mkdir -p "$WORK/assets"
cp "$PROJ/dist/index.html" "$WORK/assets/index.html"
cd "$WORK"
zip -q -X base.apk classes.dex
zip -q -X base.apk assets/index.html

echo "[6/7] 对齐"
"$BT/zipalign" -f -p 4 base.apk aligned.apk

echo "[7/7] 签名"
if [ ! -f "$HERE/debug.keystore" ]; then
  keytool -genkeypair -v \
    -keystore "$HERE/debug.keystore" \
    -storepass android -keypass android \
    -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign \
  --ks "$HERE/debug.keystore" \
  --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$OUT/sanguo-card-v0.1.0.apk" \
  aligned.apk

"$BT/apksigner" verify --print-certs "$OUT/sanguo-card-v0.1.0.apk" | head -3
echo
echo "构建完成：$OUT/sanguo-card-v0.1.0.apk"
ls -lh "$OUT/sanguo-card-v0.1.0.apk"