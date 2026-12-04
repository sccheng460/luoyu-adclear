#!/usr/bin/env bash
# 落雨去广告 —— 一键构建脚本
# 用法: ./build.sh [版本号] [versionCode]
#   例: ./build.sh 4.19 31
# 产物: dist/luoyu-adclear-<版本号>.apk
set -euo pipefail

VER="${1:-4.18}"
VCODE="${2:-30}"

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-arm64}"
export PATH="$JAVA_HOME/bin:/usr/lib/android-sdk/build-tools/debian:$PATH"
AAPT="${AAPT:-aapt}"
DX="${DX:-dx}"

# android.jar 自动探测：优先环境变量，其次本机 libs/，最后 Android SDK platforms
if [ -z "${ANDROID_JAR:-}" ]; then
  if [ -f "$ROOT/libs/android.jar" ]; then
    ANDROID_JAR="$ROOT/libs/android.jar"
  else
    ANDROID_JAR="$(ls -d /usr/lib/android-sdk/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)"
  fi
fi
[ -f "$ANDROID_JAR" ] || { echo "找不到 android.jar，请设置 ANDROID_JAR 环境变量"; exit 1; }

WORK="$ROOT/build"
rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/stage" "$ROOT/dist"

echo "==> 1/6 写版本号 $VER ($VCODE)"
sed -i -E "s/android:versionCode=\"[0-9]+\"/android:versionCode=\"$VCODE\"/" AndroidManifest.xml
sed -i -E "s/android:versionName=\"[^\"]+\"/android:versionName=\"$VER\"/" AndroidManifest.xml
grep -E 'versionCode|versionName' AndroidManifest.xml | head -2

echo "==> 2/6 编译 java"
javac -source 8 -target 8 -nowarn \
  -cp "$ANDROID_JAR:libs/api-82.jar:libs/libxposed-api.jar" \
  -d "$WORK/classes" $(find src -name '*.java')

echo "==> 3/6 转 dex"
"$DX" --dex --output="$WORK/dex/classes.dex" "$WORK/classes"

echo "==> 4/6 打包资源 + assets"
cp -r res "$WORK/stage/res"
cp -r assets "$WORK/stage/assets"
cp AndroidManifest.xml "$WORK/stage/AndroidManifest.xml"
"$AAPT" package -f \
  -M "$WORK/stage/AndroidManifest.xml" \
  -S "$WORK/stage/res" \
  -A "$WORK/stage/assets" \
  -I "$ANDROID_JAR" \
  -F "$WORK/unsigned.apk"

echo "==> 5/6 补 classes.dex（aapt package 不会自动打入，漏了就是空壳）"
cp "$WORK/dex/classes.dex" "$WORK/classes.dex"
( cd "$WORK" && "$AAPT" add -f unsigned.apk classes.dex )

echo "==> 6/6 签名"
OUT="$ROOT/dist/luoyu-adclear-$VER.apk"
apksigner sign \
  --ks ks.jks --ks-pass pass:android --key-pass pass:android --ks-key-alias key \
  --out "$OUT" "$WORK/unsigned.apk"
apksigner verify --print-certs "$OUT" | head -4

echo
echo "完成: $OUT"
ls -l "$OUT"
