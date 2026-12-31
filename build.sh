#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME}}
tools="$sdk/build-tools/36.0.0"
jar="$sdk/platforms/android-36/android.jar"
export PATH="${JAVA_HOME:?Set JAVA_HOME}/bin:$tools:$PATH"
mkdir -p build
tmp=$(mktemp -d build/compile.XXXXXXXX)
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/classes"
aapt2 compile --dir res -o "$tmp/res.zip"
aapt2 link -I "$jar" --manifest AndroidManifest.xml -o "$tmp/base.apk" "$tmp/res.zip"
javac --release 8 -encoding UTF-8 -cp "$jar" -d "$tmp/classes" src/net/wyfang/notificationmanager/*.java
d8 --lib "$jar" --min-api 30 --output "$tmp" "$tmp"/classes/net/wyfang/notificationmanager/*.class
(cd "$tmp" && zip -q base.apk classes.dex)
zipalign -f 4 "$tmp/base.apk" "$tmp/aligned.apk"
key=build/debug.keystore
if [[ ! -f $key ]]; then
    (umask 077; keytool -genkeypair -keystore "$key" -alias androiddebugkey -storepass android -keypass android \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US")
fi
apk=build/notification-manager.apk
apksigner sign --ks "$key" --ks-pass pass:android --out "$apk" "$tmp/aligned.apk"
apksigner verify --verbose "$apk"
echo "$apk"
