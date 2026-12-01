#!/usr/bin/env bash
# Builds a signed APK for Android 5.0.1 (API 21) devices such as the Galaxy S4.
# No Gradle needed: ECJ compiles against android.jar, d8 dexes, aapt packages, apksigner signs.
#
# Required env (defaults match the sandbox setup):
#   JAVA_HOME    - any JRE 11+ (javac is NOT required; ECJ does the compiling)
#   ANDROID_SDK  - dir containing platforms/android-21/android.jar and build-tools/<rev>/
#   ECJ_JAR      - path to ecj.jar (org.eclipse.jdt:ecj)
set -euo pipefail
cd "$(dirname "$0")/.."

JAVA_HOME="${JAVA_HOME:?set JAVA_HOME}"
ANDROID_SDK="${ANDROID_SDK:-/tmp/android-sdk}"
ECJ_JAR="${ECJ_JAR:?set ECJ_JAR}"
JAVA="$JAVA_HOME/bin/java"

BT=$(ls -d "$ANDROID_SDK"/build-tools/* | sort -V | tail -1)
export PATH="$JAVA_HOME/bin:$BT:$PATH"

PLATFORM=$(ls -d "$ANDROID_SDK"/platforms/android-* | sort -V | tail -1)
ANDROID_JAR="$PLATFORM/android.jar"

echo "== toolchain =="
echo "java:    $JAVA"
echo "aapt:    $BT/aapt"
echo "android: $ANDROID_JAR"

BUILD=build
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex" releases

echo "== compile (ECJ, -source 8 -target 8) =="
find src -name '*.java' | sort > "$BUILD/sources.txt"
"$JAVA" -jar "$ECJ_JAR" -source 8 -target 8 -nowarn -proc:none -encoding UTF-8 \
    -bootclasspath "$ANDROID_JAR" -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== dex (d8, min-api 19) =="
find "$BUILD/classes" -name '*.class' | sort > "$BUILD/classes.txt"
"$JAVA" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
    --release --min-api 19 --lib "$ANDROID_JAR" \
    --output "$BUILD/dex" @"$BUILD/classes.txt"

echo "== package resources + manifest (aapt) =="
"$BT/aapt" package -f -M AndroidManifest.xml -S res -I "$ANDROID_JAR" -F "$BUILD/base.apk"
(cd "$BUILD/dex" && "$BT/aapt" add ../base.apk classes.dex)

echo "== align =="
"$BT/zipalign" -f 4 "$BUILD/base.apk" "$BUILD/aligned.apk"

echo "== keystore =="
KS="$BUILD/debug.keystore"
if [ ! -f "$KS" ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -storetype PKCS12 \
        -alias ipwebcam -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass android -keypass android -dname "CN=IP Webcam,O=zalimberk,C=US"
fi

echo "== sign =="
OUT=releases/IP-Webcam.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
    --out "$OUT" "$BUILD/aligned.apk"

echo "== verify =="
"$BT/apksigner" verify --print-certs "$OUT"
"$BT/aapt" dump badging "$OUT" | head -8
ls -la "$OUT"
echo "OK: $OUT"
