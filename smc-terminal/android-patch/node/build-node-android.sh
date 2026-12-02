#!/usr/bin/env bash
# Builds the Node.js that the APK carries for GOD'S EYE (God's Eye View running on the phone itself): the official
# Node.js source from nodejs.org (checksum below), built with Google's Android NDK the way Node.js documents it
# (BUILDING.md, "Android": android-configure, which also applies Node's own patch for V8's trap handler on Android),
# for arm64-v8a and the app's minSdk (26). NDK r28 aligns the program for 16 KB memory pages.
#
#   ./build-node-android.sh <android-ndk-r28c folder> <output folder>
#
# Output: node (the stripped program; build.sh puts it into the APK as lib/arm64-v8a/libnode.so), npm.zip (the npm in
# the same source tree), LICENSE (Node.js and its bundled dependencies), version, npm-version.
# Needs Linux x86_64, python3, make, a host C/C++ compiler (for V8's build tools), zip, curl, ±10 GB of disk and
# 1–3 hours on 4 cores.
set -euo pipefail
VERSION=24.23.0
SHA256=762120ef4b869f99a4225f6b5c469a6f62e103569b4888ae0f56da82e14b404e  # nodejs.org/dist/v24.23.0/SHASUMS256.txt
API=26
ndk="$(realpath "$1")"; out="$(realpath -m "$2")"
[ -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ] || { echo "not an Android NDK: $ndk" >&2; exit 1; }
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT

curl -fsSL -o "$work/node.tar.xz" "https://nodejs.org/dist/v$VERSION/node-v$VERSION.tar.xz"
echo "$SHA256  $work/node.tar.xz" | sha256sum -c --quiet -
tar xJf "$work/node.tar.xz" -C "$work"
cd "$work/node-v$VERSION"
./android-configure patch
./android-configure "$ndk" "$API" arm64
make -j"$(nproc)"

mkdir -p "$out"
"$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" -o "$out/node" out/Release/node
rm -f "$out/npm.zip" && (cd deps/npm && zip -qr "$out/npm.zip" .)
cp LICENSE "$out/LICENSE"
echo "$VERSION" > "$out/version"
python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["version"])' deps/npm/package.json > "$out/npm-version"
echo "built Node.js $VERSION for Android arm64 (API $API) in $out"
