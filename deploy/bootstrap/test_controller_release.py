from datetime import datetime, timedelta, timezone
import hashlib
import io
import json
from pathlib import Path
import tarfile
import tempfile
import unittest

from controller_release import COMPONENTS, REPOSITORY, plan, scan, verify


class PublicationTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.now = datetime(2026, 12, 12, 12, tzinfo=timezone.utc)
        blobs = {}
        def add(value):
            data = json.dumps(value).encode()
            digest = 'sha256:' + hashlib.sha256(data).hexdigest()
            blobs['blobs/sha256/' + digest[7:]] = data
            return digest
        self.config = add({'os': 'linux', 'architecture': 'amd64'})
        manifest = add({'config': {'digest': self.config}, 'layers': []})
        self.image_id = add({'manifests': [{'digest': manifest,
                                           'platform': {'os': 'linux', 'architecture': 'amd64'}}]})
        blobs['index.json'] = json.dumps({'manifests': [{'digest': self.image_id}]}).encode()
        self.archive = self.root / 'image.tar'
        with tarfile.open(self.archive, 'w') as bundle:
            for name, data in blobs.items():
                member = tarfile.TarInfo(name)
                member.size = len(data)
                bundle.addfile(member, io.BytesIO(data))
        self.report = {'ArtifactType': 'container_image', 'CreatedAt': self.now.isoformat(),
                       'Metadata': {'ImageID': self.config}, 'Results': [{'Target': 'fixture'}]}
        self.scan_path = self.root / 'scan.json'
        self.scan_path.write_text(json.dumps(self.report))
        self.spec = {'repository': REPOSITORY, 'recipe_commit': 'a'*40, 'images': {
            n: {'local_tag': 'fixture:'+n, 'local_index_digest': self.image_id,
                'archive': str(self.archive), 'scan': str(self.scan_path)} for n in COMPONENTS}}
        self.inspected = [{'Id': self.image_id, 'RepoTags': ['fixture:'+n for n in COMPONENTS]}]

    def make_plan(self):
        return plan(self.spec, self.inspected, self.now)

    def test_plan_has_no_published_digest_claim(self):
        result = self.make_plan()
        self.assertFalse(result['published'])
        self.assertEqual('required', result['publication_authorization'])
        for name, entry in result['images'].items():
            self.assertIn('/controllers/'+name+':', entry['destination_tag'])
            self.assertEqual(self.config, entry['image_config_digest'])

    def test_missing_controller_is_rejected(self):
        self.spec['images'].pop('dex')
        with self.assertRaises(ValueError):
            self.make_plan()

    def test_wrong_scan_image_is_rejected(self):
        self.report['Metadata']['ImageID'] = 'sha256:'+'f'*64
        with self.assertRaisesRegex(ValueError, 'identity'):
            scan(self.report, self.config, self.now)

    def test_stale_or_high_or_secret_scan_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'stale'):
            scan(self.report, self.config, self.now+timedelta(days=2))
        self.report['Results'][0]['Vulnerabilities'] = [{'Severity': 'HIGH'}]
        with self.assertRaises(ValueError):
            scan(self.report, self.config, self.now)
        self.report['Results'][0]['Vulnerabilities'] = []
        self.report['Results'][0]['Secrets'] = [{'RuleID': 'fixture'}]
        with self.assertRaises(ValueError):
            scan(self.report, self.config, self.now)

    def test_changed_index_is_rejected(self):
        self.spec['images']['dex']['local_index_digest'] = 'sha256:'+'b'*64
        self.inspected.append({'Id': 'sha256:'+'b'*64, 'RepoTags': ['fixture:dex']})
        with self.assertRaisesRegex(ValueError, 'identity'):
            self.make_plan()

    def test_corrupt_oci_blob_is_rejected(self):
        with tarfile.open(self.archive, 'a') as bundle:
            member = tarfile.TarInfo('blobs/sha256/'+self.config[7:])
            member.size = 2
            bundle.addfile(member, io.BytesIO(b'{}'))
        with self.assertRaisesRegex(ValueError, 'checksum'):
            self.make_plan()

    def test_complete_post_pull_receipts(self):
        result = self.make_plan()
        evidence = {n: {'pull_exit_code': 0, 'pulled_ref': e['expected_published_ref'],
                         'pull_completed_at': self.now.isoformat(),
                         'inspection': {'Id': self.image_id, 'RepoDigests': [e['expected_published_ref']]},
                         'scan': str(self.scan_path)} for n, e in result['images'].items()}
        self.assertEqual(COMPONENTS, set(verify(result, evidence, self.now)['images']))
        evidence['redis']['inspection']['RepoDigests'] = ['ghcr.io/other@'+self.image_id]
        with self.assertRaisesRegex(ValueError, 'differs'):
            verify(result, evidence, self.now)

    def test_review_projection_cannot_be_used_as_execution_payload(self):
        result = self.make_plan()
        result['representation'] = 'review_projection'
        with self.assertRaisesRegex(ValueError, 'original approved'):
            verify(result, {}, self.now)


if __name__ == '__main__':
    unittest.main()
