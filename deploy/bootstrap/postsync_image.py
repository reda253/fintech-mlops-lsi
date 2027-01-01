"""Build only allowlisted PostSync sources; no registry or Kubernetes operations."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import tarfile
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[2]
FILES = ('deploy/images/validation/Dockerfile', 'deploy/images/validation/packages.lock.json', 'deploy/bootstrap/postsync_e2e.py',
         'deploy/bootstrap/deployment_failure.py', 'deploy/bootstrap/failure_watch.py')


def identity():
    inputs = {name: hashlib.sha256((ROOT / name).read_bytes()).hexdigest() for name in FILES}
    digest = hashlib.sha256(json.dumps(inputs, sort_keys=True).encode()).hexdigest()
    return {'image': 'fintech-p4-validation:sha256-' + digest, 'inputs': inputs, 'source_sha256': digest}


def archive_config_digest(path):
    """Hash the image configuration bytes, never an index/manifest-list identifier."""
    with tarfile.open(path) as archive:
        manifests = json.load(archive.extractfile('manifest.json'))
        if len(manifests) != 1:
            raise ValueError('Exactly one exported image/platform required')
        config_path = manifests[0]['Config']
        if config_path.startswith('/') or '..' in Path(config_path).parts:
            raise ValueError('Unsafe config member')
        raw = archive.extractfile(config_path).read()
        config = json.loads(raw)
        if config.get('os') != 'linux' or config.get('architecture') != 'amd64':
            raise ValueError('Reviewed linux/amd64 image required')
        return 'sha256:' + hashlib.sha256(raw).hexdigest()


def image_config_digest(image):
    with tempfile.TemporaryDirectory(prefix='postsync-config-') as directory:
        path = Path(directory) / 'image.tar'
        subprocess.run(['docker', 'save', image, '-o', str(path)], check=True)
        return archive_config_digest(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--build', action='store_true')
    parser.add_argument('--receipt', type=Path)
    parser.add_argument('--package-cache', type=Path)
    args = parser.parse_args()
    result = identity()
    if args.build:
        with tempfile.TemporaryDirectory(prefix='p4-postsync-') as directory:
            context = Path(directory)
            for name in FILES:
                dest = context / name
                dest.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(ROOT / name, dest)
            packages = context / 'os-packages'
            packages.mkdir()
            lock = json.loads((ROOT / 'deploy/images/validation/packages.lock.json').read_text())
            if lock.get('schema') != 1 or not lock.get('packages'):
                raise ValueError('Nonempty reviewed package lock required')
            seen = set()
            for package in lock['packages']:
                name = package['filename']
                expected_url = 'https://dl-cdn.alpinelinux.org/alpine/v3.24/main/x86_64/' + name
                if Path(name).name != name or not name.endswith('.apk') or name in seen or package['url'] != expected_url:
                    raise ValueError('Invalid package identity/origin')
                seen.add(name)
                if args.package_cache:
                    data = (args.package_cache / name).read_bytes()
                else:
                    with urlopen(expected_url, timeout=60) as response:
                        if response.url != expected_url:
                            raise ValueError('Unexpected package redirect')
                        data = response.read()
                if len(data) != package['size'] or hashlib.sha256(data).hexdigest() != package['sha256']:
                    raise ValueError('Package checksum/size mismatch: ' + name)
                (packages / name).write_bytes(data)
            subprocess.run(['docker', 'build', '--platform', 'linux/amd64', '--network', 'none', '--build-arg', 'SOURCE_DATE_EPOCH=0',
                            '--build-arg', 'VCS_REF=' + result['source_sha256'], '-f',
                            str(context / FILES[0]), '-t', result['image'], str(context)], check=True)
        result['local_image_id'] = subprocess.check_output(
            ['docker', 'image', 'inspect', result['image'], '--format', '{{.Id}}'], text=True).strip()
        result['image_config_sha256'] = image_config_digest(result['image'])
    if args.receipt:
        with args.receipt.open('x', encoding='utf-8') as stream:
            json.dump(result, stream, indent=2)
    print(json.dumps(result))


if __name__ == '__main__':
    main()
