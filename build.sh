#!/usr/bin/env bash
# 无 Android Studio 构建：javac + d8 + aapt2 + apksigner
# 可用环境变量覆盖：ANDROID_JAR / D8_JAR / AAPT2_BIN / ZIPALIGN_BIN / APKSIGNER_BIN
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
B="$ROOT/build"
APK_NAME="${APK_NAME:-FuckQQLogin-v1.3.apk}"

pick() { for c in "$@"; do [ -n "${c:-}" ] && [ -e "$c" ] && { printf '%s' "$c"; return 0; }; done; return 1; }
need() { command -v "$1" >/dev/null 2>&1 || { echo "缺少命令: $1" >&2; exit 1; }; }

ANDROID_JAR="${ANDROID_JAR:-$(pick \
  "${ANDROID_SDK_ROOT:-}/platforms/android-35/android.jar" \
  "$HOME/Android/Sdk/platforms/android-35/android.jar" \
  /opt/android-sdk/platforms/android-35/android.jar \
  /usr/lib/android-sdk/platforms/android-35/android.jar \
  "$ROOT/../apkbuild/platform/android-35/android.jar" || true)}"
[ -n "$ANDROID_JAR" ] || { echo "找不到 android.jar，请设置 ANDROID_JAR" >&2; exit 1; }

D8_JAR="${D8_JAR:-$(pick \
  "${ANDROID_SDK_ROOT:-}/build-tools/r8.jar" \
  "$HOME/Android/Sdk/build-tools/r8.jar" \
  "$ROOT/../apkbuild/r8.jar" || true)}"
# aapt2 对高版本 android.jar 的 resources.arsc 可能不兼容，链接时单独用一份
AAPT_JAR="${AAPT_JAR:-$(pick \
  "$ROOT/../apkbuild/platform29/android-10/android.jar" \
  "${ANDROID_SDK_ROOT:-}/platforms/android-29/android.jar" \
  "$HOME/Android/Sdk/platforms/android-29/android.jar" || true)}"
[ -n "$AAPT_JAR" ] || AAPT_JAR="$ANDROID_JAR"

AAPT2_BIN="${AAPT2_BIN:-$(command -v aapt2 || true)}"
ZIPALIGN_BIN="${ZIPALIGN_BIN:-$(command -v zipalign || true)}"
APKSIGNER_BIN="${APKSIGNER_BIN:-$(command -v apksigner || true)}"
[ -n "$AAPT2_BIN" ] || { echo "找不到 aapt2" >&2; exit 1; }
[ -n "$ZIPALIGN_BIN" ] || { echo "找不到 zipalign" >&2; exit 1; }
[ -n "$APKSIGNER_BIN" ] || { echo "找不到 apksigner" >&2; exit 1; }
need javac
need java

rm -rf "$B"
mkdir -p "$B/stubs" "$B/classes" "$B/dex" "$B/res"

echo "== 1/5 编译 xposed API 桩 =="
javac -cp "$ANDROID_JAR" -d "$B/stubs" $(find "$ROOT/stubs" -name '*.java')

echo "== 2/5 编译模块源码 =="
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -cp "$ANDROID_JAR:$B/stubs" -d "$B/classes" \
  $(find "$ROOT/src" -name '*.java')

echo "== 3/5 dex =="
jar cf "$B/stubs.jar" -C "$B/stubs" .
jar cf "$B/classes.jar" -C "$B/classes" .
if [ -n "$D8_JAR" ]; then
  java -cp "$D8_JAR" com.android.tools.r8.D8 --release --min-api 26 \
    --lib "$ANDROID_JAR" --lib "$B/stubs.jar" \
    --output "$B/dex" "$B/classes.jar"
else
  need d8
  d8 --release --min-api 26 --lib "$ANDROID_JAR" --lib "$B/stubs.jar" \
    --output "$B/dex" "$B/classes.jar"
fi

echo "== 4/5 资源 + 打包 =="
"$AAPT2_BIN" compile --dir "$ROOT/res" -o "$B/res"
"$AAPT2_BIN" link -o "$B/app-res.apk" -I "$AAPT_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" -A "$ROOT/assets" \
  -R "$B"/res/*.flat --auto-add-overlay \
  --min-sdk-version 23 --target-sdk-version 29
( cd "$B/dex" && zip -q -X "$B/app-res.apk" classes.dex )
"$ZIPALIGN_BIN" -f 4 "$B/app-res.apk" "$B/app-aligned.apk"

echo "== 5/5 签名 =="
if [ ! -f "$ROOT/signing.keystore" ]; then
  keytool -genkeypair -keystore "$ROOT/signing.keystore" \
    -storepass fuckqqlogin -keypass fuckqqlogin -alias fuckqqlogin \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=FuckQQLogin, O=DSH, C=CN" -storetype PKCS12
fi
"$APKSIGNER_BIN" sign --ks "$ROOT/signing.keystore" \
  --ks-pass pass:fuckqqlogin --key-pass pass:fuckqqlogin \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$ROOT/$APK_NAME" "$B/app-aligned.apk"

echo "== 完成 =="
ls -l "$ROOT/$APK_NAME"
