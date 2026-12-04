#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Configure ANDROID_HOME ou ANDROID_SDK_ROOT}}
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
jdk=${JAVA_HOME:+$JAVA_HOME/bin/}
out=${1:-"$PWD/Aurora.apk"}
[[ $out = /* ]] || out="$PWD/$out"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp"/{assets,classes,dex,package}
maven=https://repo.maven.apache.org/maven2
curl -fLsS "$maven/com/alphacephei/vosk-android/0.3.47/vosk-android-0.3.47.aar" -o "$tmp/vosk.aar"
curl -fLsS "$maven/net/java/dev/jna/jna/5.13.0/jna-5.13.0.aar" -o "$tmp/jna.aar"
curl -fLsS https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip -o "$tmp/assets/model.zip"
cp third-party/* "$tmp/assets/"
cp dashboard/*.jpg dashboard/*.wav "$tmp/assets/"
for lib in vosk jna; do
    unzip -p "$tmp/$lib.aar" classes.jar > "$tmp/$lib.jar"
done
"${jdk}javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
    -classpath "$platform:$tmp/vosk.jar:$tmp/jna.jar" -d "$tmp/classes" src/br/com/aurora/*.java
"${jdk}jar" cf "$tmp/app.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 26 --lib "$platform" --output "$tmp/dex" \
    "$tmp/app.jar" "$tmp/vosk.jar" "$tmp/jna.jar"
"$tools/aapt2" link -0 wav -I "$platform" --manifest AndroidManifest.xml -A "$tmp/assets" -o "$tmp/unsigned.apk"
cp "$tmp"/dex/classes*.dex "$tmp/package/"
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
    mkdir -p "$tmp/package/lib/$abi"
    unzip -p "$tmp/vosk.aar" "jni/$abi/libvosk.so" > "$tmp/package/lib/$abi/libvosk.so"
    unzip -p "$tmp/jna.aar" "jni/$abi/libjnidispatch.so" > "$tmp/package/lib/$abi/libjnidispatch.so"
done
(cd "$tmp/package" && zip -qr "$tmp/unsigned.apk" .)
"$tools/zipalign" -p 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
key=${AURORA_KEYSTORE:-"$PWD/aurora-debug.keystore"}
if [[ ! -f $key ]]; then
    "${jdk}keytool" -genkeypair -keystore "$key" -storepass android -keypass android \
        -alias aurora -dname "CN=Aurora Debug" -keyalg RSA -keysize 2048 -validity 3650
fi
"$tools/apksigner" sign --v4-signing-enabled false --ks "$key" --ks-key-alias aurora --ks-pass pass:android --out "$out" "$tmp/aligned.apk"
"$tools/apksigner" verify "$out"
