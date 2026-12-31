import io
import unittest
import zipfile

from check_release_artifact import size_report


def apk(entries):
    data = io.BytesIO()
    with zipfile.ZipFile(data, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, length in entries.items():
            archive.writestr(name, b"x" * length)
    return data


class ReleaseSizes(unittest.TestCase):
    def test_split_and_delta(self):
        old = apk({"classes.dex": 100, "assets/old": 20, "lib/armeabi-v7a/a.so": 1000})
        new = apk({"classes.dex": 90, "classes2.dex": 40, "assets/anime4k/a": 5,
                   "lib/arm64-v8a/a.so": 1024, "lib/arm64-v8a/b.so": 512, "res/drawable/a": 9})
        with zipfile.ZipFile(new) as archive:
            self.assertIsNone(size_report(archive)["deltaBytes"])
            report = size_report(archive, old)
        native = report["bytes"]["native/arm64-v8a"]
        self.assertEqual(native["uncompressed"], 1536)
        self.assertLess(native["compressed"], 1536)
        self.assertEqual(report["anime4kAssets"], ["assets/anime4k/a"])
        self.assertEqual({k: v["uncompressed"] for k, v in report["deltaBytes"].items()},
                         {"dex": 30, "assets": -15, "native/arm64-v8a": 1536,
                          "native/armeabi-v7a": -1000, "resources": 9})


if __name__ == "__main__":
    unittest.main()
