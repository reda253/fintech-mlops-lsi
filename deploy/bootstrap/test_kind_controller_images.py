import copy
from datetime import datetime, timedelta, timezone
import hashlib
import io
import json
from pathlib import Path
import tarfile
import tempfile
import unittest

from kind_controller_images import COMPONENTS, NODES, local_ref, node_config, prepare, rendered, verify_nodes


class LocalKindImagesTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.now = datetime.now(timezone.utc)
        self.config = b'{"os":"linux","architecture":"amd64","rootfs":{"type":"layers","diff_ids":[]}}'
        self.digest = 'sha256:' + hashlib.sha256(self.config).hexdigest()
        self.spec = {'schema': 1, 'cluster': 'fintech', 'context': 'kind-fintech', 'nodes': list(NODES), 'images': {}}
        for name in COMPONENTS:
            archive = self.root / (name + '.tar')
            manifest = json.dumps([{'Config': 'config.json', 'RepoTags': [local_ref(name, self.digest)], 'Layers': []}]).encode()
            with tarfile.open(archive, 'w') as bundle:
                for path, data in [('manifest.json', manifest), ('config.json', self.config)]:
                    entry = tarfile.TarInfo(path)
                    entry.size = len(data)
                    bundle.addfile(entry, io.BytesIO(data))
            report = {'ArtifactType': 'container_image', 'CreatedAt': self.now.isoformat(),
                      'Metadata': {'ImageID': self.digest}, 'Results': [{'Vulnerabilities': [], 'Secrets': []}]}
            for kind in ('vulnerability', 'secret'):
                (self.root / (name + '-' + kind + '.json')).write_text(json.dumps(report))
            self.spec['images'][name] = {'archive': str(archive), 'archive_sha256': hashlib.sha256(archive.read_bytes()).hexdigest(),
                'image_config_digest': self.digest, 'recipe_commit': 'a' * 40,
                'vulnerability_scan': str(self.root / (name + '-vulnerability.json')),
                'secret_scan': str(self.root / (name + '-secret.json'))}

    def mutate_report(self, kind, **changes):
        path = Path(self.spec['images']['argocd'][kind + '_scan'])
        report = json.loads(path.read_text())
        report.update(changes)
        path.write_text(json.dumps(report))

    def test_five_image_plan_and_never_patches_keep_watcher_disabled(self):
        plan = prepare(self.spec, self.now)
        self.assertFalse(plan['shared_adoption_authorized'])
        self.assertEqual('PENDING', plan['node_verification'])
        values = rendered(plan)
        argo = values['argocd-values.json']
        for image in (argo['global']['image'], argo['dex']['image'], argo['redis']['image']):
            self.assertEqual('Never', image['imagePullPolicy'])
            self.assertTrue(image['tag'].endswith(self.digest[7:]))
        self.assertEqual('Never', values['sealed-secrets-values.json']['image']['pullPolicy'])
        self.assertEqual('Never', values['postsync-image-patch.json']['spec']['template']['spec']['containers'][0]['imagePullPolicy'])
        self.assertTrue(values['watcher-image-patch.json']['spec']['suspend'])

    def test_other_images_context_nodes_or_corrupt_archive_are_rejected(self):
        for change in ('application', 'context', 'nodes', 'archive'):
            spec = copy.deepcopy(self.spec)
            if change == 'application':
                spec['images']['frontend'] = spec['images']['redis']
            elif change == 'context':
                spec['context'] = 'production'
            elif change == 'nodes':
                spec['nodes'] = list(NODES[:-1])
            else:
                spec['images']['argocd']['archive_sha256'] = '0' * 64
            with self.subTest(change=change), self.assertRaises(ValueError):
                prepare(spec, self.now)

    def test_high_critical_unknown_secret_and_stale_reports_block(self):
        clean = Path(self.spec['images']['argocd']['vulnerability_scan']).read_text()
        for severity in ('HIGH', 'CRITICAL', 'UNKNOWN'):
            self.mutate_report('vulnerability', Results=[{'Vulnerabilities': [{'Severity': severity}]}])
            with self.subTest(severity=severity), self.assertRaises(ValueError):
                prepare(self.spec, self.now)
        Path(self.spec['images']['argocd']['vulnerability_scan']).write_text(clean)
        self.mutate_report('secret', Results=[{'Secrets': [{'Severity': 'LOW'}]}])
        with self.assertRaises(ValueError):
            prepare(self.spec, self.now)
        self.mutate_report('secret', Results=[], CreatedAt=(self.now - timedelta(days=2)).isoformat())
        with self.assertRaises(ValueError):
            prepare(self.spec, self.now)

    def test_scan_identity_is_config_not_manifest_index(self):
        self.mutate_report('vulnerability', Metadata={'ImageID': 'sha256:' + 'b' * 64})
        with self.assertRaises(ValueError):
            prepare(self.spec, self.now)

    def test_archive_tag_must_be_exact_even_with_matching_config_and_archive_hash(self):
        path = Path(self.spec['images']['argocd']['archive'])
        with tarfile.open(path, 'w') as bundle:
            manifest = json.dumps([{'Config': 'config.json', 'RepoTags': ['fintech-local/argocd:latest'], 'Layers': []}]).encode()
            for name, data in [('manifest.json', manifest), ('config.json', self.config)]:
                info = tarfile.TarInfo(name)
                info.size = len(data)
                bundle.addfile(info, io.BytesIO(data))
        self.spec['images']['argocd']['archive_sha256'] = hashlib.sha256(path.read_bytes()).hexdigest()
        with self.assertRaises(ValueError):
            prepare(self.spec, self.now)

    def test_all_fifteen_node_image_pairs_are_checked_and_mismatch_blocks(self):
        plan = prepare(self.spec, self.now)
        seen = []

        def lookup(node, ref):
            seen.append((node, ref))
            return self.digest

        result = verify_nodes(plan, list(NODES), lookup)
        self.assertEqual(15, len(set(seen)))
        self.assertEqual('VERIFIED', result['node_verification'])
        self.assertFalse(result['shared_adoption_authorized'])
        with self.assertRaises(ValueError):
            verify_nodes(plan, list(NODES[:-1]), lookup)
        with self.assertRaises(ValueError):
            verify_nodes(plan, list(NODES), lambda node, ref: 'sha256:' + '0' * 64)
        with self.assertRaises(ValueError):
            verify_nodes(plan, list(NODES), lookup, now=self.now + timedelta(days=2))
        plan['images']['argocd']['image'] = 'fintech-local/argocd:latest'
        with self.assertRaises(ValueError):
            verify_nodes(plan, list(NODES), lookup)

    def test_raw_node_index_manifest_and_config_are_distinct_verified_blobs(self):
        blobs = {self.digest: self.config}

        def blob(data):
            raw = json.dumps(data).encode()
            digest = 'sha256:' + hashlib.sha256(raw).hexdigest()
            blobs[digest] = raw
            return digest

        manifest = blob({'config': {'digest': self.digest}})
        index = blob({'manifests': [{'digest': manifest, 'platform': {'os': 'linux', 'architecture': 'amd64'}}]})
        self.assertNotEqual(index, self.digest)
        self.assertEqual(self.digest, node_config(index, blobs.__getitem__))
        with self.assertRaises(ValueError):
            node_config(index, lambda digest: b'{}')


if __name__ == '__main__':
    unittest.main()
