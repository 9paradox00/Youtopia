#!/bin/bash
# Builds the APK for a phone: optimized, arm64 only, under 20 MB, signed with the permanent key.
#   tools/release/release.sh [out.apk]
# The key is kept out of the repository, in the folder SMARTTUBE_KEY, by default SmartTubeMobile-key beside the project:
#   release.p12   the key
#   password.txt  its password
#   lineage       proof that it follows the key of the first builds, so that they can be updated
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
out=$(realpath -m "${1:-SmartTubeMobile.apk}")
cd "$here/../.."
key=${SMARTTUBE_KEY:-$PWD/../SmartTubeMobile-key}
for file in release.p12 password.txt lineage; do
    [ -f "$key/$file" ] || { echo "No $file in $key" >&2; exit 1; }
done
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' local.properties)}
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT

./gradlew -q -I "$here/phone.init.gradle" :app:assembleRelease
python3 -I "$here/repack.py" app/build/outputs/apk/release/app-release-unsigned.apk "$work/app.apk"
"$tools/zipalign" -f 4 "$work/app.apk" "$out"
# Android 13, the oldest supported, knows about changed keys, so the first one isn't needed any more.
"$tools/apksigner" sign --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false \
    --min-sdk-version 33 --lineage "$key/lineage" \
    --ks "$key/release.p12" --ks-pass "file:$key/password.txt" "$out"
"$tools/apksigner" verify --min-sdk-version 33 --print-certs "$out" | grep "SHA-256"
ls -l "$out"
