#!/usr/bin/env python3
"""Independent, opt-in device smoke validation. Never joins verifyOffline or release jobs."""
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET

REQUIRED = {("androidx.test", "runner"), ("androidx.test.ext", "junit"), ("junit", "junit")}
CASES = ["tvLauncherResolvesToExportedLandscapeMainActivity",
         "launchReachesVisibleResumedActivityAndRegistersRemoteCallbacks",
         "recreationDestroysOldActivityAndResumesReplacement",
         "finishDestroysActivityAndClearsRuntimeCallbacks"]
MANUAL = ["remote_focus_return", "preview_to_full_playback", "background_foreground", "decoder_count_after_exit"]


def preflight(root, cache):
    root, cache = Path(root), Path(cache)
    gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
    metadata = ET.parse(root / "gradle/verification-metadata.xml").getroot()
    ns = {"v": "https://schema.gradle.org/dependency-verification"}
    approved = {(x.get("group"), x.get("name")) for x in metadata.findall("v:components/v:component", ns)}
    blockers = []
    if metadata.findtext("v:configuration/v:verify-metadata", namespaces=ns) != "true":
        blockers.append("Dependency metadata verification is disabled")
    for group, module in sorted(REQUIRED):
        directory = cache / "caches/modules-2/files-2.1" / group / module
        if not directory.is_dir() or not any(directory.glob("*/*/*")):
            blockers.append(f"Offline cache missing {group}:{module}")
        if (group, module) not in approved:
            blockers.append(f"Verification metadata missing {group}:{module}")
        if not any("androidTestImplementation" in line and f'"{group}:{module}:' in line for line in gradle.splitlines()):
            blockers.append(f"androidTest dependency not configured: {group}:{module}")
    return blockers


def record(blockers):
    return {"status": "blocked" if blockers else "ready_not_run", "blockers": blockers,
            "startedUtc": datetime.now(timezone.utc).isoformat(), "device": None,
            "cases": {abi: {name: "BLOCKED" if blockers else "NOT_RUN" for name in CASES + MANUAL}
                      for abi in ("armeabi-v7a", "arm64-v8a")},
            "deviceValidationPassed": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, default=os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    parser.add_argument("--report", type=Path, default=Path("app/build/reports/device/verification.json"))
    parser.add_argument("--run", action="store_true")
    parser.add_argument("--serial")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    report = record(preflight(root, args.cache))
    if args.run and not report["blockers"]:
        if not args.serial:
            parser.error("--run requires --serial to select the disposable test device")
        sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
        if not sdk:
            parser.error("ANDROID_HOME or ANDROID_SDK_ROOT is required")
        adb = Path(sdk) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")
        def property(name):
            return subprocess.check_output([str(adb), "-s", args.serial, "shell", "getprop", name], text=True).strip()
        report["device"] = {"serial": args.serial, "abi": property("ro.product.cpu.abi"),
                            "android": property("ro.build.version.release"), "sdk": property("ro.build.version.sdk")}
        wrapper = root / ("gradlew.bat" if os.name == "nt" else "gradlew")
        env = dict(os.environ, ANDROID_SERIAL=args.serial)
        command = [str(wrapper), "--offline", "--no-daemon", "--console=plain",
                   ":app:connectedDebugAndroidTest", "-Pandroid.testInstrumentationRunnerArguments.class=com.lumina.tv.acceptance.DeviceSmokeTest"]
        if os.name == "nt": command = ["cmd.exe", "/d", "/c", *command]
        result = subprocess.run(command, cwd=root, env=env, check=False)
        report["gradleExitCode"] = result.returncode
        xmls = list((root / "app/build/outputs/androidTest-results/connected").rglob("*.xml"))
        observed = {}
        for file in xmls:
            if file.stat().st_mtime < datetime.fromisoformat(report["startedUtc"]).timestamp(): continue
            for case in ET.parse(file).getroot().iter("testcase"):
                if case.get("name") in CASES and case.get("classname") == "com.lumina.tv.acceptance.DeviceSmokeTest":
                    observed[case.get("name")] = "FAIL" if case.find("failure") is not None or case.find("error") is not None else "SKIP" if case.find("skipped") is not None else "PASS"
        abi = report["device"]["abi"]
        if abi in report["cases"]: report["cases"][abi].update(observed)
        report["status"] = "smoke_pass_manual_pending" if result.returncode == 0 and all(observed.get(name) == "PASS" for name in CASES) else "fail"
        # Manual focus/media/decoder evidence and both ABIs are still required.
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))
    return 2 if report["blockers"] else 1 if report["status"] == "fail" else 0

if __name__ == "__main__": sys.exit(main())
