#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
export JAVA_HOME='C:/BuildTools/jdk-17.0.13+11'
export ANDROID_HOME='C:/BuildTools/android-sdk'

abi=arm64-v8a
if (( $# == 1 )) && [[ $1 == --all ]]; then
    abi=''
elif (( $# != 0 )); then
    printf 'Usage: %s [--all]\n' "$0" >&2
    exit 2
fi

# An empty abiOnly selects both ABIs, even with a user-level Gradle override.
./gradlew.bat :app:assembleRelease "-PabiOnly=$abi" -x verifyOffline

out=app/build/outputs/tv
apk="$out/app-${abi:-all}-release-unsigned.apk"
mkdir -p "$out"
cp app/build/outputs/apk/release/app-release-unsigned.apk "$apk"
printf '%s (%s bytes)\n' "$apk" "$(wc -c < "$apk")"
