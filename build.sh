#!/usr/bin/env bash
# 顶栏胶囊独立构建脚本（不使用 Gradle，直接调用 Android SDK 工具链）
# 依赖：JDK 17、Android SDK platform android-37.0、build-tools 36.0.0、Python 3
# 用法：bash build.sh [--clean] [--check]
#   可用环境变量覆盖：JDK_HOME、ANDROID_SDK_ROOT、KEYSTORE_PASS
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
if [ -z "${JDK_HOME:-}" ]; then
    for d in "$ROOT/.tools"/jdk-* "$ROOT/tools"/jdk-* "$ROOT/../tools"/jdk-*; do
        [ -x "$d/bin/javac" ] && JDK_HOME="$d" && break
    done
fi
JDK_HOME="${JDK_HOME:-$ROOT/.tools/jdk-17.0.21.1+2}"
if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    ANDROID_SDK_ROOT="$(cygpath -u "${LOCALAPPDATA:-$HOME/AppData/Local}" 2>/dev/null || echo "$HOME/Android/Sdk")/Android/Sdk"
fi
BT="$ANDROID_SDK_ROOT/build-tools/36.0.0"
ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/android-37.0/android.jar"

OUT="$ROOT/build"
GEN="$OUT/gen"
CLS="$OUT/classes"
DEX="$OUT/dex"
VERSION_NAME="1.5.6"
VERSION_CODE="23"
NAME="TopCapsule-$VERSION_NAME"
APK="$OUT/$NAME.apk"
JKS="$OUT/keys/topcapsule.jks"
STORE_PASS="${KEYSTORE_PASS:-topcapsule}"

CLEAN=0
CHECK=0
for arg in "$@"; do
    case "$arg" in
        --clean) CLEAN=1 ;;
        --check) CHECK=1 ;;
        *) echo "未知参数：$arg" >&2; exit 2 ;;
    esac
done

for need in "$JDK_HOME/bin/javac" "$JDK_HOME/bin/java" "$BT/aapt2" "$BT/lib/d8.jar" "$BT/lib/apksigner.jar" "$BT/zipalign" "$ANDROID_JAR" "$JDK_HOME/bin/keytool"; do
    [ -e "$need" ] || { echo "缺少依赖：$need" >&2; exit 1; }
done
command -v python >/dev/null || { echo "缺少 Python 3" >&2; exit 1; }

if [ "$CLEAN" = "1" ]; then
    rm -rf "$GEN" "$CLS" "$DEX" "$OUT/res.zip" "$OUT/classes.jar" \
           "$OUT/base.apk" "$OUT/unsigned.apk" "$OUT/aligned.apk" "$APK"
fi
mkdir -p "$GEN" "$CLS" "$DEX"

if [ "$CLEAN" = "1" ]; then
    echo "==> [1/6] aapt2 编译资源"
    "$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT/res.zip"

    echo "==> [2/6] aapt2 链接资源与清单"
    "$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
        --manifest "$ROOT/AndroidManifest.xml" "$OUT/res.zip" \
        --java "$GEN" --min-sdk-version 26 --target-sdk-version 32 \
        --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"

    echo "==> [3/6] javac 编译 Java 源码"
    mapfile -t SOURCES < <(find "$ROOT/src" "$GEN" -name '*.java' | sort)
    "$JDK_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -nowarn \
        -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR" \
        -d "$CLS" "${SOURCES[@]}"

    echo "==> [4/6] 打包 class 并用 d8 转为 dex"
    python - "$CLS" "$OUT/classes.jar" <<'PY'
import os, sys, zipfile
cls, jar = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as z:
    for base, _, files in os.walk(cls):
        for f in files:
            if f.endswith(".class"):
                p = os.path.join(base, f)
                z.write(p, os.path.relpath(p, cls).replace(os.sep, "/"))
PY
    "$JDK_HOME/bin/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
        --release --lib "$ANDROID_JAR" --min-api 26 --output "$DEX" "$OUT/classes.jar"

    echo "==> [5/6] 合成 APK 并 zipalign"
    python - "$OUT/base.apk" "$DEX/classes.dex" "$OUT/unsigned.apk" <<'PY'
import shutil, sys, zipfile
base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
shutil.copyfile(base, out)
with zipfile.ZipFile(out, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
PY
    "$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

    echo "==> [6/6] 独立签名"
    if [ ! -f "$JKS" ]; then
        mkdir -p "$(dirname "$JKS")"
        "$JDK_HOME/bin/keytool" -genkeypair -v -keystore "$JKS" -alias topcapsule \
            -keyalg RSA -keysize 2048 -validity 10000 \
            -storepass "$STORE_PASS" -keypass "$STORE_PASS" \
            -dname "CN=TopCapsule, OU=szy, O=TopCapsule, L=Beijing, C=CN" >/dev/null 2>&1
        echo "    已生成独立密钥库：$JKS"
    fi
    rm -f "$APK" "$APK.idsig"
    "$JDK_HOME/bin/java" -jar "$BT/lib/apksigner.jar" sign \
        --ks "$JKS" --ks-key-alias topcapsule --ks-pass "pass:$STORE_PASS" \
        --key-pass "pass:$STORE_PASS" \
        --v1-signing-enabled true --v2-signing-enabled true \
        --v3-signing-enabled true --v4-signing-enabled false \
        --out "$APK" "$OUT/aligned.apk"
    rm -f "$OUT/aligned.apk" "$OUT/unsigned.apk" "$OUT/base.apk"
    echo "==> 产物：$APK"
else
    echo "==> 已跳过编译（增量）。如需完整重建请加 --clean"
fi

if [ "$CHECK" = "1" ]; then
    echo "==> 校验"
    "$BT/aapt2" dump badging "$APK" | grep -E "^(package|application-label|uses-permission|sdkVersion|targetSdkVersion)" || true
    "$JDK_HOME/bin/java" -jar "$BT/lib/apksigner.jar" verify --verbose --print-certs "$APK" | grep -E "Verified|Signer #1 certificate DN|SHA-256" || true
fi
