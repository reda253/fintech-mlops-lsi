import io
import hashlib
import tarfile
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

import postsync_image


class PostSyncImageTests(unittest.TestCase):
    def test_only_frozen_inputs_and_matching_job(self):
        identity = postsync_image.identity()
        job = json.loads((postsync_image.ROOT / 'deploy/gitops/validation/postsync.json').read_text())
        spec = job['spec']['template']['spec']
        self.assertEqual(identity['image'], spec['containers'][0]['image'])
        self.assertEqual('Never', spec['containers'][0]['imagePullPolicy'])
        self.assertNotIn('apk upgrade', (postsync_image.ROOT / postsync_image.FILES[0]).read_text())
        self.assertNotIn('output/', '\n'.join(identity['inputs']))

    def test_corrupt_cached_package_blocks_before_docker(self):
        lock = json.loads((postsync_image.ROOT / 'deploy/images/validation/packages.lock.json').read_text())
        with tempfile.TemporaryDirectory() as directory:
            (Path(directory) / lock['packages'][0]['filename']).write_bytes(b'corrupt')
            with patch.object(sys, 'argv', ['postsync_image', '--build', '--package-cache', directory]), \
                    patch.object(postsync_image.subprocess, 'run') as docker:
                with self.assertRaisesRegex(ValueError, 'checksum/size mismatch'):
                    postsync_image.main()
                docker.assert_not_called()

    def test_export_config_identity_is_storage_independent_and_tampering_fails(self):
        from postsync_publish import verify_receipt
        config = json.dumps({'os': 'linux', 'architecture': 'amd64',
                             'rootfs': {'type': 'layers', 'diff_ids': ['sha256:' + 'a' * 64]}}).encode()
        digest = 'sha256:' + hashlib.sha256(config).hexdigest()
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'export.tar'
            with tarfile.open(path, 'w') as archive:
                for name, data in [('manifest.json', b'[{"Config":"config.json","Layers":[]}]'),
                                   ('config.json', config)]:
                    info = tarfile.TarInfo(name)
                    info.size = len(data)
                    archive.addfile(info, io.BytesIO(data))
            exported = postsync_image.archive_config_digest(path)
            self.assertEqual(digest, exported)
            receipt = dict(postsync_image.identity(), local_image_id='sha256:' + 'b' * 64,
                           image_config_sha256=digest)
            verify_receipt(receipt, exported)  # Different index ID is diagnostic, not the content identity.
            with self.assertRaises(ValueError):
                verify_receipt(receipt, 'sha256:' + 'c' * 64)
            with self.assertRaises(ValueError):
                verify_receipt({k: v for k, v in receipt.items() if k != 'image_config_sha256'}, exported)


if __name__ == '__main__':
    unittest.main()
