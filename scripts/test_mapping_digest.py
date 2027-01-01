import hashlib
import io
from pathlib import Path
import tempfile
import unittest
import zipfile
from check_release_artifact import check_mapping_digest

class MappingDigestTests(unittest.TestCase):
    def test_exact_archive_binding(self):
        with tempfile.TemporaryDirectory() as directory:
            mapping = Path(directory) / "mapping.txt"
            mapping.write_bytes(b"variant A\n" * 10000)
            digest = hashlib.sha256(mapping.read_bytes()).hexdigest()
            def check(value):
                buffer = io.BytesIO()
                with zipfile.ZipFile(buffer, "w") as archive:
                    if value is not None:
                        archive.writestr("assets/diag/mapping-sha256.txt", value)
                with zipfile.ZipFile(buffer) as archive:
                    return check_mapping_digest(archive, directory)
            self.assertEqual(check(digest + "\n")["sha256"], digest)
            for value in (None, digest.upper() + "\n", digest, "0" * 64 + "\n"):
                with self.assertRaises(ValueError): check(value)
            mapping.write_bytes(b"variant B\n")
            with self.assertRaises(ValueError): check(digest + "\n")

if __name__ == "__main__": unittest.main()
