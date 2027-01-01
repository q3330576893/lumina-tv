import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from check_release_artifact import expected_abis, ABIS


class LocalTvBuildTests(unittest.TestCase):
    def test_release_abi_contract(self):
        self.assertEqual(expected_abis("signed", "v1"), set(ABIS))
        self.assertEqual(expected_abis("unsigned", "", "arm64-v8a"), {"arm64-v8a"})
        for mode, tag in (("signed", ""), ("unsigned", "v1")):
            with self.assertRaises(ValueError): expected_abis(mode, tag, "arm64-v8a")

    def test_environment_args_and_visible_status(self):
        windows_bash = Path("C:/Program Files/Git/bin/bash.exe")
        bash = str(windows_bash) if windows_bash.is_file() else shutil.which("bash")
        self.assertTrue(bash, "Bash is needed to validate the local TV build script")
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            scripts = root / "scripts"
            scripts.mkdir()
            shutil.copyfile(Path(__file__).with_name("build-tv.sh"), scripts / "build-tv.sh")
            outputs = root / "app/build/outputs/apk/release"
            outputs.mkdir(parents=True)
            (outputs / "app-release-unsigned.apk").write_bytes(b"fixture")
            wrapper = root / "fake-gradle"
            wrapper.write_text('#!/usr/bin/env bash\nprintf "%s\\n" "$@" > "$CAPTURE_ARGS"\nprintf "%s\\n%s\\n" "$JAVA_HOME" "$ANDROID_HOME" > "$CAPTURE_ENV"\n', encoding="utf-8", newline="\n")
            wrapper.chmod(0o755)
            args_file, env_file = root / "args.txt", root / "env.txt"
            env = dict(os.environ, GRADLE_CMD=wrapper.as_posix(), PYTHON_CMD=sys.executable,
                       JAVA_HOME="/provided/jdk with spaces", ANDROID_HOME="/provided/sdk with spaces",
                       CAPTURE_ARGS=args_file.as_posix(), CAPTURE_ENV=env_file.as_posix())
            for options, abi, suffix in (([], "arm64-v8a", "UNVERIFIED"),
                                         (["--all", "--verify"], "all", "offline-verified")):
                result = subprocess.run([bash, str(scripts / "build-tv.sh"), *options], env=env,
                                        capture_output=True, text=True)
                self.assertEqual(result.returncode, 0, result.stderr)
                args = args_file.read_text().splitlines()
                self.assertIn("--offline", args)
                self.assertEqual("-x" in args, suffix == "UNVERIFIED")
                self.assertIn("-PabiOnly=" + ("" if abi == "all" else abi), args)
                self.assertEqual(env_file.read_text().splitlines(), [env["JAVA_HOME"], env["ANDROID_HOME"]])
                manifest = root / f"app/build/outputs/tv/app-{abi}-release-{suffix}.apk.json"
                report = json.loads(manifest.read_text())
                self.assertFalse(report["releaseEligible"])
                self.assertEqual(report["verification"], suffix)
                self.assertEqual(report["deviceValidation"], "NOT_RUN")
                if suffix == "UNVERIFIED": self.assertIn("UNVERIFIED", result.stderr)

if __name__ == "__main__": unittest.main()
