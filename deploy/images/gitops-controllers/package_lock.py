"""Verify frozen OS/module inputs; no resolver, upgrade or network occurs in validation."""
import hashlib
import json
from pathlib import Path
import re
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

HERE = Path(__file__).resolve().parent
COMPONENTS = {'argocd', 'redis', 'dex', 'builder'}
HOSTS = {'dl-cdn.alpinelinux.org', 'archive.ubuntu.com', 'security.ubuntu.com'}

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise ValueError('Dependency redirects require a reviewed lock update')

def digest(path):
    h = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024*1024), b''):
            h.update(block)
    return h.hexdigest()

def validate(lock, root=HERE):
    if lock.get('schema') != 1 or set(lock.get('os_packages', {})) != COMPONENTS:
        raise ValueError('Exactly four frozen OS dependency groups required')
    for component, entries in lock['os_packages'].items():
        if not entries:
            raise ValueError('Empty dependency group')
        names = set()
        for entry in entries:
            name = entry['filename']; url = urlsplit(entry['url'])
            if (not re.fullmatch(r'[A-Za-z0-9+_.-]+\.(?:apk|deb)', name) or name in names
                    or url.scheme != 'https' or url.hostname not in HOSTS
                    or url.username or url.password or url.port or url.query or url.fragment
                    or url.path.split('/')[-1] != name
                    or '..' in url.path.split('/')
                    or not re.fullmatch('[a-f0-9]{64}', entry['sha256'])
                    or not isinstance(entry['size'], int) or not 0 < entry['size'] <= 256*1024*1024):
                raise ValueError('Unreviewed dependency URL/name/hash/size')
            if (component == 'argocd') != name.endswith('.deb'):
                raise ValueError('Wrong package format')
            names.add(name)
    expected = {f'modules/{c}/{n}' for c in ('dex','git-lfs','gomplate','kustomize','sealed-secrets')
                for n in ('go.mod','go.sum')}
    if set(lock.get('go_manifests', {})) != expected:
        raise ValueError('Complete Go dependency manifests required')
    for name, expected_hash in lock['go_manifests'].items():
        if digest(root/name) != expected_hash:
            raise ValueError('Go dependency manifest changed without lock review')

def prepare(context, lock=None, root=HERE, opener=None):
    lock = lock or json.loads((root/'dependencies.lock.json').read_text())
    validate(lock, root)
    opener = opener or build_opener(NoRedirect())
    for component, entries in lock['os_packages'].items():
        directory = context/'os-packages'/component
        directory.mkdir(parents=True, exist_ok=False)
        for entry in entries:
            target = directory/entry['filename']
            with opener.open(Request(entry['url']), timeout=90) as response, target.open('xb') as stream:
                count = 0
                while block := response.read(1024*1024):
                    count += len(block)
                    if count > entry['size']:
                        raise ValueError('Dependency exceeds frozen size')
                    stream.write(block)
            if target.stat().st_size != entry['size'] or digest(target) != entry['sha256']:
                raise ValueError('Dependency checksum/size mismatch')
    return lock
