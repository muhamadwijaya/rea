#!/usr/bin/env bash
# Rebuilds the patched SHARX INVEST Android APK from the original APK (SHARX-INVEST-AI-Fix9.apk).
#
#   APKTOOL=apktool_2.10.0.jar BUILD_TOOLS=build-tools/36 ANDROID_JAR=android-35/android.jar NODE_ANDROID=node-out \
#     ./build.sh SHARX-INVEST-AI-Fix9.apk release.jks store-pass.txt SHARX-INVEST-AI-Fix24.apk
#
# Needs Java 17+, python3 (with pip), npm, openssl, unzip, zip and patch. The keystore signs the result: keep it
# private and reuse it for later versions, otherwise Android asks to uninstall the app before installing an update.
#
# JARVIS on the phone bundles the websockets wheel (BSD-3-Clause) from PyPI; its SHA-256 is checked.
# GOD'S EYE on the phone runs God's Eye View with the Node.js of NODE_ANDROID (the output folder of
# node/fetch-node-android.sh: Termux's signed nodejs-lts and its libraries) and the official esbuild Android binary from
# npm (its npm integrity is checked).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
orig="$(realpath "$1")"; ks="$(realpath "$2")"; pass="$(realpath "$3")"; out="$(realpath -m "$4")"
: "${APKTOOL:?path of apktool jar}" "${BUILD_TOOLS:?Android build-tools dir}" "${ANDROID_JAR:?android.jar of API 35}"
: "${NODE_ANDROID:?output folder of node/fetch-node-android.sh}"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
check() { echo "$1  $2" | sha256sum -c --quiet - || { echo "checksum mismatch: $2" >&2; exit 1; }; }

# 1) decode code and assets; resources stay as they are. The compiled manifest gains MODIFY_AUDIO_SETTINGS (a normal
#    permission): without it Android's WebView never opens the microphone (getUserMedia → NotReadableError), and God's
#    Eye View's GEV MIC records in a WebView.
java -jar "$APKTOOL" d -r -f "$orig" -o "$work/raw"
python3 "$here/smali_patch.py" "$work/raw/smali/com/sharx/invest/MainActivity.smali"
python3 "$here/manifest_patch.py" "$work/raw/AndroidManifest.xml" android.permission.MODIFY_AUDIO_SETTINGS

# 2) web UI: in-app reader, TradingView symbol route, reader flow of the voice assistant, JARVIS tab (jarvis.js and
#    jarvis.css shared with the desktop app, like strategy.js: the strategy setting and the new strategy's plan, and strategy-compare.js: old vs new strategy in AI TRAINING; JARVIS on the phone: jarvis-phone.js/.css, jarvis-worklet.js, and
#    jarvis-plan.js, JARVIS's own plan in the analysis PLAN tab)
for d in "$here"/web/*.diff; do patch -p1 -d "$work/raw" < "$d"; done
cp "$here/web/reader.js" "$work/raw/assets/wwwroot/js/reader.js"
cp "$here/../gateway/wwwroot/js/jarvis.js" "$work/raw/assets/wwwroot/js/jarvis.js"
cp "$here/../gateway/wwwroot/js/strategy.js" "$work/raw/assets/wwwroot/js/strategy.js"  # ⚙ PENGATURAN + new strategy plan
cp "$here/../gateway/wwwroot/js/strategy-compare.js" "$work/raw/assets/wwwroot/js/strategy-compare.js"  # AI TRAINING › PERBANDINGAN STRATEGI
cp "$here/../gateway/wwwroot/js/ai-strategy.js" "$work/raw/assets/wwwroot/js/ai-strategy.js"  # AI TRAINING › STRATEGI AI
cp "$here/../gateway/wwwroot/css/jarvis.css" "$work/raw/assets/wwwroot/css/jarvis.css"
# GOD'S EYE tab (shared with the desktop app): God's Eye View run on the phone itself, shown over the tab by GodsEyeHooks
cp "$here/../gateway/wwwroot/js/godseye.js" "$work/raw/assets/wwwroot/js/godseye.js"
cp "$here/../gateway/wwwroot/css/godseye.css" "$work/raw/assets/wwwroot/css/godseye.css"
cp "$here/web/jarvis-phone.js" "$here/web/jarvis-worklet.js" "$here/web/jarvis-plan.js" "$work/raw/assets/wwwroot/js/"
cp "$here/web/jarvis-phone.css" "$work/raw/assets/wwwroot/css/"

# 3) page text extractor: Mozilla Readability (Apache-2.0) + extract.js
(cd "$work" && npm pack @mozilla/readability@0.5.0 --silent >/dev/null && tar xzf mozilla-readability-0.5.0.tgz)
mkdir -p "$work/raw/assets/reader"
cp "$work/package/Readability.js" "$work/raw/assets/reader/Readability.js"
cp "$work/package/LICENSE.md" "$work/raw/assets/reader/Readability-LICENSE.md"
cp "$here/assets/reader/extract.js" "$work/raw/assets/reader/extract.js"

# 4) engine (Chaquopy app.imy): the files named by the diffs (+++ b/<path>) are patched and repacked. New modules:
#    python/add (JARVIS on the phone), engine/app/institutional.py + strategy.py and websockets (JARVIS's Gemini Live
#    client)
mkdir -p "$work/add" "$work/wheels"
cp -r "$here/python/add/." "$work/add/"
find "$work/add" -name __pycache__ -prune -exec rm -rf {} +  # bytecode of a local Python run is not part of the APK
# STRATEGI BARU (institutional strategy, karidasd/forex-institutional-scalper) and the strategy setting: the desktop
# engine's own modules, unchanged
cp "$here/../engine/app/institutional.py" "$here/../engine/app/strategy.py" "$here/../engine/app/spoken.py" \
  "$here/../engine/app/ai_strategy.py" "$work/add/app/"
python3 -m pip download "websockets==15.0.1" --no-deps --only-binary=:all: --platform any --python-version 3.13 -q -d "$work/wheels"
check f7a866fbc1e97b5c617ee4116daaa09b722101d4a3c170c787450ba409f9736f "$work/wheels/websockets-15.0.1-py3-none-any.whl"
unzip -q "$work/wheels/websockets-15.0.1-py3-none-any.whl" 'websockets/*' -x '*.c' '*.pyi' -d "$work/add"
unzip -q -p "$work/wheels/websockets-15.0.1-py3-none-any.whl" 'websockets-15.0.1.dist-info/LICENSE' > "$work/add/websockets/LICENSE"
files=$(sed -n 's|^+++ b/||p' "$here"/python/*.diff)
mkdir -p "$work/py" "$work/patched"
unzip -q "$work/raw/assets/chaquopy/app.imy" $files -d "$work/py"
for d in "$here"/python/*.diff; do patch -p1 -d "$work/py" < "$d"; done
for f in $files; do mkdir -p "$work/patched/$(dirname "$f")"; cp "$work/py/$f" "$work/patched/$f"; done
python3 "$here/repack_app.py" "$work/raw/assets/chaquopy/app.imy" "$work/patched" "$work/app.imy" "$work/raw/assets/chaquopy/build.json" "$work/add"
cp "$work/app.imy" "$work/raw/assets/chaquopy/app.imy"

# 5) GOD'S EYE on the phone. Android runs only programs that come inside the APK (W^X for apps that target Android 10
#    and later; the manifest keeps extractNativeLibs=true), so God's Eye View's two programs are native libraries of
#    arm64-v8a: Node.js (libnode.so, with the libraries it links as libgev_*.so) and esbuild (libesbuild.so, the version
#    God's Eye View's lockfile pins; app/godseye_phone.py refuses other versions). npm, the versions, the names the
#    program asks for its libraries by (runtime.json "libs"), where they came from and their licenses are assets.
ESBUILD_VERSION=0.25.12
ESBUILD_SHA512=6AAmLG7zwD1Z159jCKPvAxZd4y/VTO0VkprYy+3N2FtJ8+BQWFXU+OxARIwA46c5tdD9SsKGZ/1ocqBS/gAKHg==
for f in libnode.so runtime-libs.json npm.zip version npm-version provenance.json licenses/node-LICENSE.txt; do
  [ -f "$NODE_ANDROID/$f" ] || { echo "missing $NODE_ANDROID/$f: run node/fetch-node-android.sh first" >&2; exit 1; }
done
mkdir -p "$work/raw/lib/arm64-v8a" "$work/raw/assets/godseye/licenses" "$work/esbuild"
cp "$NODE_ANDROID/libnode.so" "$NODE_ANDROID"/libgev_*.so "$work/raw/lib/arm64-v8a/"
(cd "$work/esbuild" && npm pack "@esbuild/android-arm64@$ESBUILD_VERSION" "esbuild@$ESBUILD_VERSION" --silent >/dev/null)
[ "$(openssl dgst -sha512 -binary "$work/esbuild/esbuild-android-arm64-$ESBUILD_VERSION.tgz" | base64 -w0)" = "$ESBUILD_SHA512" ] \
  || { echo "esbuild integrity mismatch" >&2; exit 1; }
tar xzf "$work/esbuild/esbuild-android-arm64-$ESBUILD_VERSION.tgz" -C "$work/esbuild" package/bin/esbuild
cp "$work/esbuild/package/bin/esbuild" "$work/raw/lib/arm64-v8a/libesbuild.so"
tar xzf "$work/esbuild/esbuild-$ESBUILD_VERSION.tgz" -C "$work/esbuild" package/LICENSE.md
cp "$work/esbuild/package/LICENSE.md" "$work/raw/assets/godseye/licenses/esbuild-LICENSE.md"
cp "$NODE_ANDROID"/licenses/* "$work/raw/assets/godseye/licenses/"
cp "$NODE_ANDROID/npm.zip" "$NODE_ANDROID/provenance.json" "$work/raw/assets/godseye/"
python3 -I - "$NODE_ANDROID" "$ESBUILD_VERSION" "$work/raw/assets/godseye/runtime.json" <<'PY'
import json, sys
from pathlib import Path
source, esbuild, target = Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3])
libs = json.loads((source / 'runtime-libs.json').read_text())
missing = [name for name in libs.values() if not (target.parents[2] / 'lib' / 'arm64-v8a' / name).is_file()]
if missing:
    sys.exit(f'libraries missing from the APK: {missing}')
target.write_text(json.dumps({'node': (source / 'version').read_text().strip(), 'npm': (source / 'npm-version').read_text().strip(),
                              'esbuild': esbuild, 'abi': 'arm64-v8a', 'libs': libs}, separators=(',', ':')) + '\n')
PY

# 6) ReaderHooks + JarvisHooks + GodsEyeHooks → classes2.dex
mkdir -p "$work/classes" "$work/dex"
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$ANDROID_JAR" -d "$work/classes" \
  "$here/java/com/sharx/invest/ReaderHooks.java" "$here/java/com/sharx/invest/JarvisHooks.java" \
  "$here/java/com/sharx/invest/GodsEyeHooks.java"
"$BUILD_TOOLS/d8" --min-api 26 --release --lib "$ANDROID_JAR" --output "$work/dex" $(find "$work/classes" -name '*.class')

# 7) build, add the dex, align, sign
java -jar "$APKTOOL" b "$work/raw" -o "$work/unsigned.apk"
cp "$work/dex/classes.dex" "$work/classes2.dex"
(cd "$work" && zip -q -0 unsigned.apk classes2.dex)
"$BUILD_TOOLS/zipalign" -p -f 4 "$work/unsigned.apk" "$work/aligned.apk"
"$BUILD_TOOLS/apksigner" sign --ks "$ks" --ks-pass "file:$pass" --out "$out" "$work/aligned.apk"
"$BUILD_TOOLS/apksigner" verify "$out"
echo "built $out"
