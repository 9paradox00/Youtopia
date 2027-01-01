#!/bin/bash
# Builds the APK for a phone: optimized, arm64 only, under 20 MB, signed with the permanent key. Beside it goes its
# profile, out.dm, which tells Android what to compile while installing it.
#   tools/release/release.sh [out.apk]
# The key is kept out of the repository, in the folder YOUTOPIA_KEY, by default Youtopia-key beside the project:
#   release.p12   the key
#   password.txt  its password
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
out=$(python3 -I -c 'import os, sys; print(os.path.realpath(sys.argv[1]))' "${1:-Youtopia.apk}")
cd "$here/../.."
key=${YOUTOPIA_KEY:-$PWD/../Youtopia-key}
for file in release.p12 password.txt; do
    [ -f "$key/$file" ] || { echo "No $file in $key" >&2; exit 1; }
done
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk\.dir=//p' local.properties)}
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
oldest=$(sed -n 's/^minSdk = "\(.*\)"/\1/p' gradle/libs.versions.toml)
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT

./gradlew -q -I "$here/phone.init.gradle" :app:assembleRelease
python3 -I "$here/repack.py" app/build/outputs/apk/release/app-release-unsigned.apk "$work/app.apk"
"$tools/zipalign" -f 4 "$work/app.apk" "$out"
"$tools/apksigner" sign --v4-signing-enabled false --min-sdk-version $oldest \
    --ks "$key/release.p12" --ks-pass "file:$key/password.txt" "$out"
"$tools/apksigner" verify --min-sdk-version $oldest --print-certs "$out" | grep "SHA-256"
python3 -I "$here/profile.py" app/build/outputs/apk/release "${out%.apk}.dm"
ls -l "$out" "${out%.apk}.dm"
