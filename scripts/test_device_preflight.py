import importlib.util
from pathlib import Path
import tempfile
import unittest
from verify_device import preflight, record, REQUIRED, CASES, MANUAL


class DevicePreflightTests(unittest.TestCase):
    def test_blocked_and_ready_never_claim_pass(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "app").mkdir()
            (root / "gradle").mkdir()
            gradle = root / "app/build.gradle.kts"
            metadata = root / "gradle/verification-metadata.xml"
            gradle.write_text('dependencies {}')
            def xml(coords):
                return '<verification-metadata xmlns="https://schema.gradle.org/dependency-verification"><configuration><verify-metadata>true</verify-metadata></configuration><components>' + ''.join(
                    f'<component group="{g}" name="{m}" version="1"/>' for g, m in coords) + '</components></verification-metadata>'
            metadata.write_text(xml([]))
            blocked = record(preflight(root, root / "cache"))
            self.assertEqual(blocked["status"], "blocked")
            self.assertFalse(blocked["deviceValidationPassed"])
            self.assertEqual(len(blocked["blockers"]), len(REQUIRED) * 3)
            gradle.write_text('\n'.join(f'androidTestImplementation("{g}:{m}:1")' for g, m in REQUIRED))
            metadata.write_text(xml(REQUIRED))
            for group, module in REQUIRED:
                file = root / f"cache/caches/modules-2/files-2.1/{group}/{module}/1/hash/{module}.jar"
                file.parent.mkdir(parents=True)
                file.write_bytes(b"fixture")
            ready = record(preflight(root, root / "cache"))
            self.assertEqual(ready["status"], "ready_not_run")
            self.assertFalse(ready["deviceValidationPassed"])
            self.assertEqual(set(ready["cases"]), {"armeabi-v7a", "arm64-v8a"})
            self.assertEqual(set(ready["cases"]["arm64-v8a"]), set(CASES + MANUAL))
            self.assertEqual(set(ready["cases"]["arm64-v8a"].values()), {"NOT_RUN"})

if __name__ == "__main__": unittest.main()
