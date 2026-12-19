"""Fetch only locked public source archives into a NEW local build directory."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tarfile
from urllib.request import urlopen

from package_lock import prepare, validate

COMPONENTS = ('git-lfs', 'kustomize', 'sealed-secrets', 'dex', 'gomplate')
HERE = Path(__file__).resolve().parent


def extract_checked(archive, destination, expected_hash):
    if hashlib.sha256(archive.read_bytes()).hexdigest() != expected_hash:
        raise ValueError('Upstream archive checksum mismatch')
    destination.mkdir()
    with tarfile.open(archive) as bundle:
        for member in bundle.getmembers():
            parts = member.name.split('/', 1)
            if len(parts) != 2 or not parts[1]:
                continue
            member.name = parts[1]
            bundle.extract(member, path=destination, filter='data')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--execute', action='store_true')
    args = parser.parse_args()
    lock = json.loads((HERE / 'sources.lock.json').read_text())
    dependencies = json.loads((HERE / 'dependencies.lock.json').read_text())
    validate(dependencies)
    if not args.execute:
        print(json.dumps({name: lock[name]['commit'] for name in COMPONENTS}))
        return
    work = args.output.resolve()
    work.mkdir(parents=True, exist_ok=False)
    sources = work / 'sources'
    sources.mkdir()
    for name in COMPONENTS:
        entry = lock[name]
        expected_url = 'https://codeload.github.com/' + entry['repository'] + '/tar.gz/' + entry['commit']
        if entry['source_url'] != expected_url:
            raise ValueError('Unexpected source origin')
        archive = sources / (name + '.tar.gz')
        with urlopen(expected_url, timeout=90) as response:
            archive.write_bytes(response.read())
        extract_checked(archive, sources / name, entry['archive_sha256'])
        module_root = sources/name/('kustomize' if name == 'kustomize' else '')
        for manifest in ('go.mod', 'go.sum'):
            shutil.copyfile(HERE/'modules'/name/manifest, module_root/manifest)
        print('Verified source and frozen modules: ' + name, flush=True)
    shutil.copyfile(HERE / 'sources.lock.json', work / 'source-lock.json')
    (work / 'rebuild.sh').write_bytes((HERE / 'rebuild.sh').read_bytes().replace(b'\r\n', b'\n'))
    (work / 'context').mkdir()
    prepare(work/'context', dependencies)
    shutil.copyfile(HERE/'dependencies.lock.json', work/'dependency-lock.json')


if __name__ == '__main__':
    main()
