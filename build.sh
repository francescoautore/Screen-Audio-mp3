#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
android_jar="${SCREEN_AUDIO_ANDROID_JAR:-${sdk:?Imposta ANDROID_SDK_ROOT}/platforms/android-35/android.jar}"
build_tools="${SCREEN_AUDIO_BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
build="$PWD/build"
mkdir -p "$build"/{classes,generated,dex,deps,assets/licenses}
mp3_url="https://repo.maven.apache.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5"
mp3_jar="${SCREEN_AUDIO_MP3_JAR:-$build/deps/jump3r.jar}"
mp3_sources="${SCREEN_AUDIO_MP3_SOURCES:-$build/deps/jump3r-sources.jar}"
test -f "$mp3_jar" || curl -fLsS "$mp3_url.jar" -o "$mp3_jar"
test -f "$mp3_sources" || curl -fLsS "$mp3_url-sources.jar" -o "$mp3_sources"

# The command-line and Java Sound wrappers are not used on Android.
python3 - "$mp3_jar" "$build/deps/jump3r-core.jar" <<'PY'
import sys
import zipfile
with zipfile.ZipFile(sys.argv[1]) as source, zipfile.ZipFile(sys.argv[2], "w") as core:
    for name in source.namelist():
        if name.endswith(".class") and name.startswith(("de/sciss/jump3r/mp3/", "de/sciss/jump3r/mpg/")):
            core.writestr(name, source.read(name))
PY

cp "$mp3_sources" "$build/assets/licenses/jump3r-sources.jar"
cp app/assets/licenses/LGPL-2.1.txt "$build/assets/licenses/"
"$build_tools/aapt2" compile --dir app/res -o "$build/resources.zip"
"$build_tools/aapt2" link -I "$android_jar" --manifest app/AndroidManifest.xml \
    --java "$build/generated" -A "$build/assets" -o "$build/resources.apk" "$build/resources.zip"

mapfile -d '' -t sources < <(find app/src "$build/generated" -name '*.java' -print0)
compiler=(javac)
if [[ -n "${SCREEN_AUDIO_ECJ_JAR:-}" ]]; then compiler=(java -jar "$SCREEN_AUDIO_ECJ_JAR" -proc:none); fi
"${compiler[@]}" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$android_jar:$build_tools/core-lambda-stubs.jar" \
    -classpath "$build/deps/jump3r-core.jar" -d "$build/classes" "${sources[@]}"
(cd "$build/classes" && zip -q -r "$build/app-classes.jar" .)
"$build_tools/d8" --release --min-api 29 --lib "$android_jar" --output "$build/dex" \
    "$build/app-classes.jar" "$build/deps/jump3r-core.jar"

cp "$build/resources.apk" "$build/unaligned.apk"
zip -q -j "$build/unaligned.apk" "$build/dex/classes.dex"
"$build_tools/zipalign" -f 4 "$build/unaligned.apk" "$build/aligned.apk"
if [[ -z "${SCREEN_AUDIO_KEYSTORE:-}" ]]; then
    export SCREEN_AUDIO_KEYSTORE="$build/development.p12"
    export SCREEN_AUDIO_KEY_ALIAS="screen-audio-development"
    export SCREEN_AUDIO_KEY_PASSWORD="android"
    if [[ ! -f "$SCREEN_AUDIO_KEYSTORE" ]]; then
        keytool -genkeypair -storetype PKCS12 -keystore "$SCREEN_AUDIO_KEYSTORE" \
            -storepass:env SCREEN_AUDIO_KEY_PASSWORD -alias "$SCREEN_AUDIO_KEY_ALIAS" \
            -dname "CN=Screen Audio MP3 Development" -keyalg RSA -keysize 2048 -validity 10000
    fi
fi
"$build_tools/apksigner" sign --ks "$SCREEN_AUDIO_KEYSTORE" \
    --ks-key-alias "${SCREEN_AUDIO_KEY_ALIAS:?}" --ks-pass env:SCREEN_AUDIO_KEY_PASSWORD \
    --v4-signing-enabled false --out Screen-Audio-MP3.apk "$build/aligned.apk"
"$build_tools/apksigner" verify --verbose Screen-Audio-MP3.apk
