"""Offline mirror boundaries, dependency integrity and registry failure semantics."""
import copy
import hashlib
import io
import json
from pathlib import Path
import re
import sys
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'deploy/images/gitops-controllers'))
import package_lock
from mirror_images import identity, public, absent, main_current, NoRedirect

class Response(io.BytesIO):
    def __init__(self, value):super().__init__(json.dumps(value).encode())

class Opener:
    def __init__(self,*results):self.results=iter(results)
    def open(self,*args,**kwargs):
        value=next(self.results)
        if isinstance(value,Exception):raise value
        return Response(value)

def http(code):return HTTPError('https://ghcr.io/test',code,'fixture',{},None)

class MirrorPolicyTests(unittest.TestCase):
    def setUp(self):
        self.env=dict(GITHUB_EVENT_NAME='workflow_dispatch',GITHUB_REPOSITORY='reda253/fintech-mlops-lsi',
                      GITHUB_REF='refs/heads/main',GITHUB_ACTOR='reda253',GITHUB_TRIGGERING_ACTOR='reda253',
                      GITHUB_SHA='a'*40,CONFIRM_PUBLISH='true',GH_TOKEN='synthetic-only')
    def test_exact_main_owner_confirm_required(self):
        self.assertEqual(identity(self.env),'mirror-'+'a'*40)
        for key,value in dict(GITHUB_EVENT_NAME='pull_request',GITHUB_REPOSITORY='outside/fork',
                              GITHUB_REF='refs/heads/feature',GITHUB_ACTOR='another-user',
                              GITHUB_TRIGGERING_ACTOR='another-user',GITHUB_SHA='short',CONFIRM_PUBLISH='false').items():
            with self.assertRaises(ValueError):identity(dict(self.env,**{key:value}))
    def test_advanced_main_cannot_publish(self):
        main_current(self.env,Opener({'object':{'sha':'a'*40}}))
        with self.assertRaises(ValueError):main_current(self.env,Opener({'object':{'sha':'b'*40}}))
    def test_public_visibility_requires_existing_approved_package(self):
        public('argocd','synthetic-only',Opener({'visibility':'public'}))
        for response in ({'visibility':'private'},http(404),http(401),http(403),http(429)):
            with self.assertRaises(ValueError):public('argocd','synthetic-only',Opener(response))
        with self.assertRaises(ValueError):public('unapproved','synthetic-only',Opener({'visibility':'public'}))
    def test_duplicate_and_auth_failure_are_never_absence(self):
        absent('argocd','mirror-'+'a'*40,'reda253','synthetic-only',Opener({'token':'fixture'},http(404)))
        for response in ({},http(401),http(403),http(429),http(500)):
            with self.assertRaises(ValueError):absent('argocd','mirror-'+'a'*40,'reda253','synthetic-only',Opener({'token':'fixture'},response))
    def test_redistribution_requires_complete_exact_scope_receipt(self):
        from mirror_images import redistribution_ready
        with self.assertRaises(ValueError):
            redistribution_ready()  # Committed unresolved source obligations block publication.
        ready = {'packages': ['validation/postsync', 'controllers/argocd', 'controllers/redis',
                              'controllers/dex', 'controllers/sealed-secrets'],
                 'status': 'reviewed-ready', 'reviewed_commit': 'a' * 40,
                 'corresponding_source_url': 'https://example.org/source.tar',
                 'corresponding_source_sha256': 'b' * 64}
        with patch('mirror_images.json.loads', return_value=ready):
            redistribution_ready()
        for changed in [dict(ready, packages=ready['packages'] + ['api-gateway']),
                        dict(ready, corresponding_source_sha256=''),
                        dict(ready, status='pending')]:
            with patch('mirror_images.json.loads', return_value=changed), self.assertRaises(ValueError):
                redistribution_ready()

    def test_retained_upstream_license_bytes_match_receipts(self):
        receipts = json.loads((ROOT / 'third_party/licenses/sources.json').read_text())
        self.assertTrue({'redis', 'pebble', 'argocd', 'dex', 'sealed-secrets'} <=
                        {r['component'] for r in receipts})
        for receipt in receipts:
            self.assertRegex(receipt['source_ref'], r'^[a-f0-9]{40}$')
            self.assertEqual(receipt['license_sha256'],
                             hashlib.sha256((ROOT / receipt['license_file']).read_bytes()).hexdigest())

    def test_authenticated_redirect_refused(self):
        with self.assertRaises(ValueError):NoRedirect().redirect_request(None,None,None,None,None,None)
    def test_workflow_manual_minimal_permissions_and_pre_post_scans(self):
        text=(ROOT/'.github/workflows/mirror-images.yml').read_text()
        self.assertIn('  workflow_dispatch:',text)
        for forbidden in ('pull_request:', 'push:', 'pull_request_target', 'actions: write', 'contents: write', 'ignore-unfixed', 'continue-on-error'):
            self.assertNotIn(forbidden,text)
        self.assertIn('      packages: write',text)
        self.assertIn('cancel-in-progress: false',text)
        self.assertEqual(text.count('--severity HIGH,CRITICAL --exit-code 1'),2)
        self.assertLess(text.index('Require all four pre-publication'),text.index('docker push'))
        self.assertLess(text.index('mirror_images.py preflight'),text.index('docker push'))
        self.assertIn('mirror-$GITHUB_SHA',text)
        self.assertIn('docker --config "$RUNNER_TEMP/anonymous-pull" pull "$ref"',text)
        for reference in re.findall(r'uses: ([^ #\n]+)',text):
            if not reference.startswith('./'):self.assertRegex(reference,r'^[\w-]+/[\w-]+@[a-f0-9]{40}$')

class PackageLockTests(unittest.TestCase):
    def test_validated_argo_locks_and_publication_use_same_recipe(self):
        root = ROOT / 'deploy/images/gitops-controllers'
        lock = json.loads((root / 'validation/inputs.json').read_text())
        for name, digest in lock['modules'].items():
            self.assertEqual(digest, hashlib.sha256((root / 'validation' / name).read_bytes()).hexdigest())
        mirror = (ROOT / '.github/workflows/mirror-images.yml').read_text()
        self.assertIn('bash deploy/images/gitops-controllers/validation/run.sh', mirror)
        self.assertIn('bash deploy/images/gitops-controllers/validation/test-ui.sh', mirror)
        self.assertIn('docker tag argocd-validation:local "$image"', mirror)
        recipe = (root / 'argocd.Dockerfile').read_text()
        for binary in ('bin/argocd', 'bin/helm', 'bin/pebble'):
            self.assertIn(binary, recipe)

    def setUp(self):
        self.root=ROOT/'deploy/images/gitops-controllers'
        self.lock=json.loads((self.root/'dependencies.lock.json').read_text())
    def test_real_lock_and_source_image_pins(self):
        package_lock.validate(self.lock,self.root)
        self.assertEqual(sum(len(v) for v in self.lock['os_packages'].values()),84)
        for path in self.root.glob('*.Dockerfile'):
            self.assertRegex(path.read_text().splitlines()[0],r'@sha256:[a-f0-9]{64}$')
            self.assertNotIn('apt-get update',path.read_text())
            self.assertNotIn('apk upgrade',path.read_text())
        script=(self.root/'rebuild.sh').read_text()
        self.assertNotIn('go get ',script)
        self.assertIn('go mod verify',script)
        self.assertEqual(script.count('sha256sum -c -'),2)
        self.assertIn('./cmd/docker-entrypoint',script)
        self.assertIn('bin/docker-entrypoint /usr/local/bin/docker-entrypoint',(self.root/'dex.Dockerfile').read_text())
        self.assertIn('go test -p 1 -mod=readonly',script)
    def test_bad_origin_path_duplicate_and_go_manifest_rejected(self):
        for field,value in [('url','https://outside.invalid/file.deb'),('filename','../escape.deb'),('sha256','short')]:
            lock=copy.deepcopy(self.lock);lock['os_packages']['argocd'][0][field]=value
            with self.assertRaises(ValueError):package_lock.validate(lock,self.root)
        lock=copy.deepcopy(self.lock);lock['os_packages']['argocd'].append(lock['os_packages']['argocd'][0])
        with self.assertRaises(ValueError):package_lock.validate(lock,self.root)
        lock=copy.deepcopy(self.lock);lock['go_manifests']['modules/dex/go.mod']='0'*64
        with self.assertRaises(ValueError):package_lock.validate(lock,self.root)
    def test_corrupt_download_fails_before_build(self):
        lock=copy.deepcopy(self.lock)
        for component in lock['os_packages']:
            suffix='deb' if component=='argocd' else 'apk'
            lock['os_packages'][component]=[{'filename':'fixture.'+suffix,'url':'https://archive.ubuntu.com/fixture.'+suffix,
              'sha256':hashlib.sha256(b'ok').hexdigest(),'size':2}]
        class Download:
            def open(self,*args,**kwargs):return io.BytesIO(b'no')
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(ValueError):package_lock.prepare(Path(directory),lock,self.root,Download())

if __name__=='__main__':unittest.main()
