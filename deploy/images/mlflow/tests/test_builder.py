"""Fail-closed and wheel-integrity checks; standard library only, no network."""
import base64
import copy
import csv
import difflib
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import unittest
import zipfile

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("mlflow_candidate_builder", ROOT / "build_candidate.py")
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)


class BuilderTests(unittest.TestCase):
    def setUp(self):
        self.source = b"def probe():\n    return 'original'\n"
        self.patched = b"def probe():\n    return 'patched'\n"
        self.patch = ''.join(difflib.unified_diff(
            self.source.decode().splitlines(True), self.patched.decode().splitlines(True),
            fromfile=f"a/{builder.MODULE}", tofile=f"b/{builder.MODULE}",
        )).encode()
        entries = {
            builder.MODULE: self.source,
            f"{builder.DIST_INFO}/METADATA": b"Name: mlflow-skinny\nVersion: 3.17.2\n\n",
            f"{builder.DIST_INFO}/WHEEL": b"Wheel-Version: 1.0\nRoot-Is-Purelib: true\nTag: py3-none-any\n\n",
            f"{builder.DIST_INFO}/licenses/LICENSE.txt": b"synthetic-license-preservation-control\n",
            f"{builder.DIST_INFO}/RECORD": b"",
        }
        self.entries = entries
        self.official = self.archive(entries)
        self.manifest = {
            "schema": 1, "upstream_version": "3.17.2", "internal_version": builder.CANDIDATE_VERSION,
            "official_wheel": {"sha256": builder.sha256(self.official)},
            "source_sha256": builder.sha256(self.source),
            "patched_source_sha256": builder.sha256(self.patched),
            "patch_sha256": builder.sha256(self.patch),
        }

    @staticmethod
    def archive(entries):
        result = io.BytesIO()
        with zipfile.ZipFile(result, 'w') as archive:
            for name, data in entries.items():
                archive.writestr(name, data)
        return result.getvalue()

    def build(self, official=None, patch=None, manifest=None):
        return builder.candidate_bytes(
            self.official if official is None else official,
            self.patch if patch is None else patch,
            self.manifest if manifest is None else manifest,
        )

    def test_modified_official_wheel_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'Official wheel: SHA256'):
            self.build(official=self.official + b'modified')

    def test_modified_patch_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'Patch: SHA256'):
            self.build(patch=self.patch + b'\n')

    def test_unexpected_original_source_is_rejected(self):
        manifest = copy.deepcopy(self.manifest)
        manifest['source_sha256'] = '0' * 64
        with self.assertRaisesRegex(ValueError, 'Original FileStore: SHA256'):
            self.build(manifest=manifest)

    def test_unexpected_patched_source_is_rejected(self):
        manifest = copy.deepcopy(self.manifest)
        manifest['patched_source_sha256'] = '0' * 64
        with self.assertRaisesRegex(ValueError, 'Patched FileStore: SHA256'):
            self.build(manifest=manifest)

    def test_patch_context_drift_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'context does not match'):
            builder.apply_patch(self.source.decode().replace('original', 'drift'), self.patch.decode())

    def test_patch_cannot_target_another_file(self):
        with self.assertRaisesRegex(ValueError, 'Unexpected patch target'):
            builder.apply_patch(self.source.decode(), self.patch.decode().replace(builder.MODULE, '../other.py'))

    def test_bad_hunk_counts_are_rejected(self):
        with self.assertRaisesRegex(ValueError, 'hunk line counts'):
            builder.apply_patch(self.source.decode(), self.patch.decode().replace('@@ -1,2 +1,2 @@', '@@ -1,3 +1,2 @@'))

    def test_signed_wheel_is_not_silently_repackaged(self):
        entries = {**self.entries, f'{builder.DIST_INFO}/RECORD.jws': b'synthetic-signature'}
        official = self.archive(entries)
        manifest = copy.deepcopy(self.manifest)
        manifest['official_wheel']['sha256'] = builder.sha256(official)
        with self.assertRaisesRegex(ValueError, 'signing review'):
            self.build(official=official, manifest=manifest)

    def test_deterministic_build_preserves_metadata_and_licenses(self):
        first = self.build()
        self.assertEqual(first, self.build())
        with zipfile.ZipFile(io.BytesIO(first)) as archive:
            self.assertEqual(archive.read(builder.MODULE), self.patched)
            license_path = 'licenses/LICENSE.txt'
            self.assertEqual(archive.read(f'{builder.CANDIDATE_DIST_INFO}/{license_path}'), self.entries[f'{builder.DIST_INFO}/{license_path}'])
            self.assertIn(b'Version: 3.17.2+fintech.security.1', archive.read(f'{builder.CANDIDATE_DIST_INFO}/METADATA'))
            self.assertNotIn(f'{builder.DIST_INFO}/METADATA', archive.namelist())
            provenance = json.loads(archive.read(f'{builder.CANDIDATE_DIST_INFO}/fintech-security-provenance.json'))
            self.assertTrue(provenance['not_upstream_release'])

    def test_every_candidate_record_hash_and_size_is_correct(self):
        with zipfile.ZipFile(io.BytesIO(self.build())) as archive:
            record_path = f'{builder.CANDIDATE_DIST_INFO}/RECORD'
            rows = list(csv.reader(io.StringIO(archive.read(record_path).decode())))
            self.assertEqual({row[0] for row in rows}, set(archive.namelist()))
            for name, digest, size in rows:
                if name == record_path:
                    self.assertEqual((digest, size), ('', ''))
                    continue
                data = archive.read(name)
                expected = base64.urlsafe_b64encode(hashlib.sha256(data).digest()).rstrip(b'=').decode()
                self.assertEqual(digest, 'sha256=' + expected)
                self.assertEqual(int(size), len(data))


if __name__ == '__main__':
    unittest.main()
