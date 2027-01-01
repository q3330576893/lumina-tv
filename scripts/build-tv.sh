#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

# Caller-provided paths win. The wrapper selects the configured Gradle version.
if [[ -z ${JAVA_HOME:-} && -d C:/BuildTools/jdk-17 ]]; then export JAVA_HOME=C:/BuildTools/jdk-17; fi
if [[ -z ${ANDROID_HOME:-} ]]; then
    if [[ -n ${ANDROID_SDK_ROOT:-} ]]; then export ANDROID_HOME="$ANDROID_SDK_ROOT"
    elif [[ -d C:/Android/Sdk ]]; then export ANDROID_HOME=C:/Android/Sdk; fi
fi
if [[ -n ${GRADLE_CMD:-} ]]; then gradle=("$GRADLE_CMD")
elif [[ $(uname -s) == MINGW* || $(uname -s) == MSYS* || $(uname -s) == CYGWIN* ]]; then gradle=(./gradlew.bat)
else gradle=(./gradlew); fi

abi=arm64-v8a
verify=false
structure=false
while (( $# )); do
    case "$1" in
        --all) abi='' ;;
        --abi) shift; abi=${1:?--abi requires arm64-v8a or armeabi-v7a}; [[ $abi == arm64-v8a || $abi == armeabi-v7a ]] || exit 2 ;;
        --verify) verify=true ;;
        --check) structure=true ;;
        --help) printf 'Usage: %s [--all|--abi ABI] [--verify] [--check]\nFast default: ??? / UNVERIFIED; --verify runs verifyOffline. Release requires both ABIs.\n' "$0"; exit 0 ;;
        *) printf 'Unknown argument: %s\n' "$1" >&2; exit 2 ;;
    esac
    shift
done
args=(--offline --no-daemon --console=plain :app:assembleRelease "-PabiOnly=$abi")
if $verify; then status=offline-verified
else
    status=UNVERIFIED
    args+=(-x verifyOffline)
    printf '\n*** ??? / UNVERIFIED: verifyOffline is skipped; local debugging only ***\n' >&2
fi
"${gradle[@]}" "${args[@]}"

out=app/build/outputs/tv
apk="$out/app-${abi:-all}-release-$status.apk"
mkdir -p "$out"
cp app/build/outputs/apk/release/app-release-unsigned.apk "$apk"
if [[ -n ${PYTHON_CMD:-} ]]; then python_cmd=$PYTHON_CMD
elif command -v python3 >/dev/null 2>&1; then python_cmd=python3
else python_cmd=python; fi
structure_report=''
if $structure; then
    structure_report="$out/structure-${abi:-all}-$status.json"
    read -r version_name version_code < <("$python_cmd" -c 'import pathlib,re; s=pathlib.Path("app/build.gradle.kts").read_text(encoding="utf-8"); print(re.search(r"versionName\s*=\s*\"([^\"]+)\"",s)[1],re.search(r"versionCode\s*=\s*(\d+)",s)[1])')
    check_args=(--mode unsigned --apk app/build/outputs/apk/release/app-release-unsigned.apk
        --expected-version-name "$version_name" --expected-version-code "$version_code" --report "$structure_report")
    if [[ -n $abi ]]; then check_args+=(--local-abi "$abi"); fi
    "$python_cmd" scripts/check_release_artifact.py "${check_args[@]}"
fi
"$python_cmd" - "$apk" "$status" "${abi:-all}" "$structure_report" <<'PY'
import json, pathlib, sys
apk, status, abi, structure = sys.argv[1:]
pathlib.Path(apk + ".json").write_text(json.dumps({"apk": apk, "verification": status,
    "abi": abi, "structureReport": structure or None, "releaseEligible": False,
    "deviceValidation": "NOT_RUN"}, indent=2) + "\n", encoding="utf-8")
PY
printf '%s (%s bytes), %s; device validation NOT_RUN\n' "$apk" "$(wc -c < "$apk")" "$status"
