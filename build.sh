#!/bin/sh
# Build n4dash.apk with the plain Android SDK tools (no Gradle).
#   ANDROID_BUILD_TOOLS  path to an SDK build-tools dir (aapt2, d8, zipalign, apksigner)
#   ANDROID_JAR          path to platforms/android-34/android.jar (or similar)
#   KEYSTORE / KS_PASS   signing keystore and its password (defaults: ./debug.keystore / android)
set -e
D=$(cd "$(dirname "$0")" && pwd)
: "${ANDROID_HOME:=$HOME/Android/Sdk}"
BT=${ANDROID_BUILD_TOOLS:-$ANDROID_HOME/build-tools/34.0.0}
JAR=${ANDROID_JAR:-$ANDROID_HOME/platforms/android-34/android.jar}
KEYSTORE=${KEYSTORE:-$D/debug.keystore}
KS_PASS=${KS_PASS:-android}
if [ ! -f "$D/res/values/config.xml" ]; then
  echo "missing res/values/config.xml: cp config.example.xml res/values/config.xml and edit it" >&2; exit 1
fi
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" -alias androiddebugkey \
    -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -validity 10000 >/dev/null
fi
cd "$D" && rm -rf pkg && mkdir -p pkg/classes pkg/gen
"$BT/aapt2" compile --dir res -o pkg/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o pkg/base.apk pkg/res.zip --java pkg/gen
javac -nowarn -source 11 -target 11 -cp "$JAR" -d pkg/classes $(find src pkg/gen -name '*.java') 2>&1 | grep -v -E "^Note|warning" || true
"$BT/d8" --lib "$JAR" --min-api 26 --output pkg $(find pkg/classes -name '*.class')
(cd pkg && zip -q -0 base.apk classes.dex)
"$BT/zipalign" -f -p 4 pkg/base.apk pkg/aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" --out n4dash.apk pkg/aligned.apk
echo built "$D/n4dash.apk"
