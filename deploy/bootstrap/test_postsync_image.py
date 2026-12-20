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


if __name__ == '__main__':
    unittest.main()
