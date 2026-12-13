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
DX="${DX:-}"   # 留空则自动探测：优先 dx，其次 d8（新版 build-tools 只有 d8）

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

echo "==> 0/7 生成图标（tools/MakeIcon.java，纯 JDK）"
if command -v java >/dev/null 2>&1; then
  java -Djava.awt.headless=true tools/MakeIcon.java "$ROOT" >/dev/null && echo "图标已生成"
else
  echo "无 java，跳过图标生成，使用 res/ 现有图标"
fi

echo "==> 1/7 写版本号 $VER ($VCODE)"
sed -i -E "s/android:versionCode=\"[0-9]+\"/android:versionCode=\"$VCODE\"/" AndroidManifest.xml
sed -i -E "s/android:versionName=\"[^\"]+\"/android:versionName=\"$VER\"/" AndroidManifest.xml
grep -E 'versionCode|versionName' AndroidManifest.xml | head -2

echo "==> 2/7 编译 java"
javac -source 8 -target 8 -nowarn \
  -cp "$ANDROID_JAR:libs/libxposed-api.jar" \
  -d "$WORK/classes" $(find src -name '*.java')

echo "==> 3/7 转 dex"
if [ -n "$DX" ]; then
  "$DX" --dex --output="$WORK/dex/classes.dex" "$WORK/classes"
elif command -v dx >/dev/null 2>&1; then
  dx --dex --output="$WORK/dex/classes.dex" "$WORK/classes"
elif command -v d8 >/dev/null 2>&1; then
  # 新版 build-tools 移除了 dx，用 d8 直接吃 .class 文件
  d8 --lib "$ANDROID_JAR" --lib libs/libxposed-api.jar \
     --output "$WORK/dex" $(find "$WORK/classes" -name '*.class')
else
  echo "找不到 dx 或 d8（需要 android build-tools）"; exit 1
fi

echo "==> 4/7 打包资源 + assets"
cp -r res "$WORK/stage/res"
cp -r assets "$WORK/stage/assets"
rm -f "$WORK/stage/assets/xposed_init"   # 旧版入口声明，现代 API 不再使用
cp AndroidManifest.xml "$WORK/stage/AndroidManifest.xml"
"$AAPT" package -f \
  -M "$WORK/stage/AndroidManifest.xml" \
  -S "$WORK/stage/res" \
  -A "$WORK/stage/assets" \
  -I "$ANDROID_JAR" \
  -F "$WORK/unsigned.apk"

echo "==> 5/7 补 classes.dex（aapt package 不会自动打入，漏了就是空壳）"
cp "$WORK/dex/classes.dex" "$WORK/classes.dex"
( cd "$WORK" && "$AAPT" add -f unsigned.apk classes.dex )
echo "==> 5.5/7 补 META-INF/xposed 现代模块元数据"
mkdir -p "$WORK/META-INF/xposed"
cp "$ROOT/META-INF/xposed/java_init.list" "$ROOT/META-INF/xposed/module.prop" \
   "$ROOT/META-INF/xposed/scope.list" "$WORK/META-INF/xposed/"
( cd "$WORK" && "$AAPT" add -f unsigned.apk \
    META-INF/xposed/java_init.list META-INF/xposed/module.prop META-INF/xposed/scope.list )

echo "==> 6/7 zipalign 对齐（resources.arsc 未对齐时 Android 11+ 拒绝安装）"
zipalign -p -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
zipalign -c 4 "$WORK/aligned.apk"

echo "==> 7/7 签名"
OUT="$ROOT/dist/luoyu-adclear-$VER.apk"
apksigner sign \
  --ks ks.jks --ks-pass pass:android --key-pass pass:android --ks-key-alias key \
  --out "$OUT" "$WORK/aligned.apk"
apksigner verify --print-certs "$OUT" | head -4

echo
echo "完成: $OUT"
ls -l "$OUT"
