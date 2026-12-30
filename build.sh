#!/usr/bin/env bash
# Build the Sealion 7 remote APK with bare Android build-tools (no Gradle).
set -euo pipefail
cd "$(dirname "$0")"

BT="${BT:-/tmp/opencode/android/build-tools}"
ANDROID_JAR="${ANDROID_JAR:-/tmp/opencode/android/platforms/android-30.jar}"
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME=$(java -XshowSettings:properties -version 2>&1 | awk '/java.home/ {print $3}')
fi
export JAVA_HOME
JAVAC="$JAVA_HOME/bin/javac"
KEYSTORE="keys/sealionremote.keystore"

if [ ! -f "$ANDROID_JAR" ] || [ ! -x "$BT/aapt2" ]; then
  echo "build tools missing: set BT and ANDROID_JAR" >&2
  exit 1
fi

rm -rf build && mkdir -p build/classes build/dex build/gen
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  -A assets --java build/gen build/res.zip
# libs/ is optional: without "|| true" a missing folder silently aborts the build (pipefail).
LIBS=$( { find libs -name '*.jar' 2>/dev/null || true; } | tr '\n' ':')
# shellcheck disable=SC2046
"$JAVAC" --release 8 -XDstringConcat=inline -nowarn -classpath "$ANDROID_JAR:$LIBS" -d build/classes \
  $(find src build/gen -name '*.java')
# shellcheck disable=SC2046
"$BT/d8" --min-api 26 --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name '*.class') \
  $(find libs -name '*.jar' 2>/dev/null)
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" -storepass remote -keypass remote \
    -alias remote -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SealionRemote" >/dev/null
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:remote --key-pass pass:remote \
  --out build/SealionRemote.apk build/aligned.apk
"$BT/apksigner" verify build/SealionRemote.apk
echo "built $(pwd)/build/SealionRemote.apk"
