#!/usr/bin/env bash
# Gets the Node.js that the APK carries for GOD'S EYE (God's Eye View running on the phone itself, without a PC).
#
# Android runs only programs that come inside an app's APK, built for Android's own C library (bionic). Node.js
# publishes no Android build; Termux builds and signs one. The APK carries Termux's nodejs-lts package for aarch64 and
# the libraries it links (libc++, OpenSSL, c-ares, ICU, SQLite, zlib), unchanged, from Termux's main repository. They
# are checked the way apt checks them on a phone:
#   1. the repository index (InRelease) must carry a good signature of Termux's package-signing key: the key file
#      given (termux/termux-packages, packages/termux-keyring/termux-autobuilds.gpg) must hold the key with the
#      fingerprint KEY_FPR, and only that key verifies;
#   2. the aarch64 package list must have the SHA-256 the signed index names;
#   3. each package must be the version pinned below and have the SHA-256 the package list names.
# npm is the official npm package from the npm registry (its integrity below).
#
#   ./fetch-node-android.sh <termux-autobuilds.gpg> <output folder>
#
# Output (build.sh reads it as NODE_ANDROID): libnode.so (the program) and libgev_*.so (its libraries under names
# Android installs from an APK: lib*.so), runtime-libs.json (the library names the program asks for → those files),
# npm.zip, licenses/, version, npm-version and provenance.json (what came from where, with its SHA-256).
# Termux keeps only the newest version of a package: when a pinned one is gone, check the new versions (God's Eye
# View needs Node.js 24.14 or later in 24.x, or 26.x), pin them and run again.
# Needs curl, gpg and gpgv, ar, tar (with xz), readelf, npm, openssl, python3 and zip.
# The license of libc++ is the LLVM project's own file (a pinned commit, SHA-256 checked): Termux's names it only.
set -euo pipefail
KEY_FPR=CC72CF8BA7DBFA0182877D045A897D96E57CF20C   # Termux Releases (Termux automatic builds) <contact@termux.dev>
REPO=https://packages.termux.dev/apt/termux-main
PINS='nodejs-lts=24.22.3 libc++=30 openssl=1:3.6.5 c-ares=1.34.9 libicu=79.1 libsqlite=3.54.1-2 zlib=1.4 termux-licenses=2.2'
NPM_VERSION=11.21.3
NPM_SHA512=5Cf+jE+XctbhH/zjOOqXC+ity7eec/Tkk4Ql38tf6w+1htp2wYPHmE4c1R1Es3DY227Ac14+SLrlYJwkBicbTg==
# Termux's libc++ package names its license (NCSA) by an empty template; the LLVM project's own license file instead
LIBCXX_LICENSE=https://raw.githubusercontent.com/llvm/llvm-project/fe0eeabbeede4b634aa89a8df9c5cb87ff7903f0/libcxx/LICENSE.TXT
LIBCXX_LICENSE_SHA256=539dd7aed86e8a4f12cbdd0e6c50c189c7d74847e4fecc64ce2c6ee3a01da38b
here="$(cd "$(dirname "$0")" && pwd)"
key="$(realpath "$1")"; out="$(realpath -m "$2")"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
mkdir -p "$work/gnupg" "$work/debs" "$work/root" && chmod 700 "$work/gnupg"

# 1) the signed index: a good signature whose primary key is KEY_FPR; its hashes are read from the verified text only
if head -c 5 "$key" | grep -q -- '-----'; then gpg --dearmor < "$key" > "$work/key.gpg"; else cp "$key" "$work/key.gpg"; fi
gpg --homedir "$work/gnupg" --show-keys --with-colons "$work/key.gpg" 2>/dev/null | grep -q "^fpr:*$KEY_FPR:" \
  || { echo "the key file has no key $KEY_FPR" >&2; exit 1; }
curl -fsSL -o "$work/InRelease" "$REPO/dists/stable/InRelease"
gpgv --homedir "$work/gnupg" --keyring "$work/key.gpg" --status-fd 3 --output "$work/Release" "$work/InRelease" \
  3> "$work/status" 2>/dev/null || { echo "InRelease: no good signature of $KEY_FPR" >&2; exit 1; }
grep -Eq "^\[GNUPG:\] VALIDSIG .* $KEY_FPR\$" "$work/status" || { echo "InRelease: not signed by $KEY_FPR" >&2; exit 1; }

# 2) the package list, 3) the pinned packages: python3 -I reads the downloaded text as data
curl -fsSL -o "$work/Packages" "$REPO/dists/stable/main/binary-aarch64/Packages"
python3 -I "$here/termux_index.py" "$work/Release" "$work/Packages" $PINS > "$work/plan"
while read -r name version file sha256; do
  curl -fsSL -o "$work/debs/$name.deb" "$REPO/$file"
  echo "$sha256  $work/debs/$name.deb" | sha256sum -c --quiet - || { echo "checksum mismatch: $file" >&2; exit 1; }
  (cd "$work/debs" && rm -rf x && mkdir x && cd x && ar x "../$name.deb" && tar xf data.tar.* -C "$work/root")
done < "$work/plan"

# the program, its libraries (renamed lib*.so, as Android installs only those) and their licenses
curl -fsSL -o "$work/libcxx-LICENSE.txt" "$LIBCXX_LICENSE"
echo "$LIBCXX_LICENSE_SHA256  $work/libcxx-LICENSE.txt" | sha256sum -c --quiet - || { echo "checksum mismatch: libc++ license" >&2; exit 1; }
rm -rf "$out" && mkdir -p "$out/licenses"
python3 -I "$here/termux_collect.py" "$work/root/data/data/com.termux/files/usr" "$out" "$work/plan" \
  "libc++=$work/libcxx-LICENSE.txt"

# npm, the official package
(cd "$work" && npm pack "npm@$NPM_VERSION" --silent >/dev/null)
[ "$(openssl dgst -sha512 -binary "$work/npm-$NPM_VERSION.tgz" | base64 -w0)" = "$NPM_SHA512" ] \
  || { echo "npm integrity mismatch" >&2; exit 1; }
mkdir -p "$work/npm" && tar xzf "$work/npm-$NPM_VERSION.tgz" -C "$work/npm"
(cd "$work/npm/package" && zip -qrX "$out/npm.zip" .)
cp "$work/npm/package/LICENSE" "$out/licenses/npm-LICENSE.txt"
echo "$NPM_VERSION" > "$out/npm-version"

python3 -I - "$work/plan" "$out/provenance.json" "$REPO" "$KEY_FPR" "$NPM_VERSION" "$NPM_SHA512" <<'PY'
import json, sys
plan, target, repo, key, npm, npm_sha = sys.argv[1:]
packages = [dict(zip(('name', 'version', 'file', 'sha256'), line.split())) for line in open(plan) if line.strip()]
json.dump({'termux': {'repository': repo, 'signingKey': key, 'packages': packages},
           'npm': {'version': npm, 'integrity': 'sha512-' + npm_sha}}, open(target, 'w'), indent=1)
PY
echo "Node.js $(cat "$out/version") for Android arm64 (Termux) and npm $NPM_VERSION in $out"
