import hashlib
from pathlib import Path
import tempfile
import unittest
from dependency_diff import compare


def xml(rows):
    return '<verification-metadata xmlns="https://schema.gradle.org/dependency-verification"><configuration><verify-metadata>true</verify-metadata></configuration><components>' + ''.join(
        f'<component group="g" name="{name}" version="1"><artifact name="{name}.jar"><sha256 value="{digest}" origin="local-review"/></artifact></component>'
        for name, digest in rows) + '</components></verification-metadata>'


class DependencyDiffTests(unittest.TestCase):
    def test_add_change_remove_and_local_source(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            old, new = root / "old.xml", root / "new.xml"
            digest = hashlib.sha256(b"cached bytes").hexdigest()
            old.write_text(xml([("changed", "0" * 64), ("removed", "1" * 64)]))
            new.write_text(xml([("changed", "2" * 64), ("added", digest)]))
            cached = root / "caches/modules-2/files-2.1/g/added/1/local/added.jar"
            cached.parent.mkdir(parents=True)
            cached.write_bytes(b"cached bytes")
            report = compare(old, new, root)
            self.assertFalse(report["automaticTrust"])
            self.assertEqual(report["newCoordinates"], ["g:added:1"])
            rows = {row["coordinate"]: row for row in report["changes"]}
            self.assertEqual(rows["g:changed:1"]["change"], "changed")
            self.assertEqual(rows["g:removed:1"]["change"], "removed")
            self.assertTrue(rows["g:added:1"]["localSources"][0]["matchesProposed"])
            cached.write_bytes(b"other")
            self.assertFalse(compare(old, new, root)["changes"][0]["localSources"][0]["matchesProposed"])
            self.assertEqual(compare(old, old)["changes"], [])
            new.write_text(new.read_text().replace("<verify-metadata>true", "<verify-metadata>false"))
            with self.assertRaises(ValueError): compare(old, new)

if __name__ == "__main__": unittest.main()
