"""Verify that source preparation rejects corruption and archive escapes."""
import hashlib
import io
from pathlib import Path
import tarfile
import tempfile
import unittest

from prepare_sources import extract_checked


class SourceArchiveTest(unittest.TestCase):
    def archive(self, root, member_name):
        archive = root / 'source.tar.gz'
        with tarfile.open(archive, 'w:gz') as bundle:
            member = tarfile.TarInfo(member_name)
            member.size = 2
            bundle.addfile(member, io.BytesIO(b'ok'))
        return archive, hashlib.sha256(archive.read_bytes()).hexdigest()

    def test_verified_source(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            archive, digest = self.archive(root, 'upstream/file.txt')
            extract_checked(archive, root / 'result', digest)
            self.assertEqual((root / 'result/file.txt').read_bytes(), b'ok')

    def test_corrupt_archive(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            archive, _ = self.archive(root, 'upstream/file.txt')
            with self.assertRaises(ValueError):
                extract_checked(archive, root / 'result', '0' * 64)
            self.assertFalse((root / 'result').exists())

    def test_path_escape(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            archive, digest = self.archive(root, 'upstream/../../escape')
            with self.assertRaises(tarfile.FilterError):
                extract_checked(archive, root / 'result', digest)
            self.assertFalse((root / 'escape').exists())


if __name__ == '__main__':
    unittest.main()
