"""Offline five-image delivery rendering and read-only kind config verification.

Never builds, tags, loads, publishes, starts nodes or applies Kubernetes objects.
"""
import argparse
from datetime import datetime, timedelta, timezone
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tarfile

from controller_release import checksum, require, scan
from postsync_image import archive_config_digest

ROOT = Path(__file__).resolve().parents[2]
COMPONENTS = ('argocd', 'redis', 'dex', 'sealed-secrets', 'postsync')
NODES = ('fintech-control-plane', 'fintech-worker', 'fintech-worker2')
DIGEST = re.compile(r'sha256:[a-f0-9]{64}')


def local_ref(component, config):
    require(component in COMPONENTS and bool(DIGEST.fullmatch(config)), 'Unapproved image identity')
    return f'fintech-local/{component}:config-sha256-{config[7:]}'


def secret_scan(report, config, now):
    require(report.get('ArtifactType') == 'container_image'
            and report.get('Metadata', {}).get('ImageID') == config, 'Secret scan/config mismatch')
    created = datetime.fromisoformat(report['CreatedAt'].replace('Z', '+00:00'))
    require(created.tzinfo is not None and -timedelta(minutes=5) <= now-created <= timedelta(hours=24),
            'Secret scan is stale or future-dated')
    results = report.get('Results', [])
    require(isinstance(results, list), 'Invalid secret report')
    require(not any(result.get('Secrets') for result in results), 'Secret findings block local loading')


def prepare(spec, now):
    require(spec.get('schema') == 1 and spec.get('cluster') == 'fintech'
            and spec.get('context') == 'kind-fintech', 'Only the reviewed local kind target is allowed')
    require(set(spec.get('nodes', [])) == set(NODES) and len(spec['nodes']) == len(NODES),
            'All three required nodes must be inventoried')
    require(set(spec.get('images', {})) == set(COMPONENTS), 'Exactly the five approved images required')
    images = {}
    for name in COMPONENTS:
        entry = spec['images'][name]
        require(bool(re.fullmatch(r'[a-f0-9]{40}', entry.get('recipe_commit', ''))),
                'Full reviewed recipe commit required')
        archive = Path(entry['archive'])
        require(checksum(archive) == entry['archive_sha256'], 'Archive checksum mismatch')
        config = archive_config_digest(archive)
        require(config == entry['image_config_digest'], 'Archive/config receipt mismatch')
        ref = local_ref(name, config)
        with tarfile.open(archive) as bundle:
            manifests = json.load(bundle.extractfile('manifest.json'))
            require(manifests[0].get('RepoTags') == [ref], 'Export only the immutable approved local tag')
        vulnerability = json.loads(Path(entry['vulnerability_scan']).read_text())
        secrets = json.loads(Path(entry['secret_scan']).read_text())
        scan(vulnerability, config, now)
        secret_scan(secrets, config, now)
        images[name] = {'image': ref, 'image_config_digest': config,
                        'archive': str(archive.resolve()), 'archive_sha256': checksum(archive),
                        'recipe_commit': entry['recipe_commit'],
                        'vulnerability_scan_created_at': vulnerability['CreatedAt'],
                        'secret_scan_created_at': secrets['CreatedAt'],
                        'vulnerability_scan_sha256': checksum(entry['vulnerability_scan']),
                        'secret_scan_sha256': checksum(entry['secret_scan'])}
    return {'schema': 1, 'cluster': 'fintech', 'context': 'kind-fintech', 'nodes': list(NODES),
            'images': images, 'prepared_at': now.isoformat(),
            'node_verification': 'PENDING', 'shared_adoption_authorized': False}


def rendered(plan):
    images = plan['images']

    def helm_image(name):
        repository, tag = images[name]['image'].rsplit(':', 1)
        return {'repository': repository, 'tag': tag, 'imagePullPolicy': 'Never'}

    job = json.loads((ROOT / 'deploy/gitops/validation/postsync.json').read_text())
    controls = json.loads((ROOT / 'deploy/gitops/validation/control/watcher.json').read_text())
    watcher = next(x for x in controls['items'] if x['kind'] == 'CronJob')
    image = images['postsync']['image']
    container = {'name': job['spec']['template']['spec']['containers'][0]['name'],
                 'image': image, 'imagePullPolicy': 'Never'}
    hook_patch = {'apiVersion': job['apiVersion'], 'kind': 'Job',
                  'metadata': {'name': job['metadata']['name']},
                  'spec': {'template': {'spec': {'containers': [container]}}}}
    watcher_container = dict(container, name=watcher['spec']['jobTemplate']['spec']['template']['spec']['containers'][0]['name'])
    watcher_patch = {'apiVersion': watcher['apiVersion'], 'kind': 'CronJob',
                     'metadata': {'name': watcher['metadata']['name']},
                     'spec': {'suspend': True, 'jobTemplate': {'spec': {'template': {
                         'spec': {'containers': [watcher_container]}}}}}}
    sealed = helm_image('sealed-secrets')
    return {'argocd-values.json': {'global': {'image': helm_image('argocd')},
                                   'dex': {'image': helm_image('dex')},
                                   'redis': {'image': helm_image('redis')}},
            'sealed-secrets-values.json': {'image': {'registry': 'docker.io',
                'repository': sealed['repository'], 'tag': sealed['tag'], 'pullPolicy': 'Never'}},
            'postsync-image-patch.json': hook_patch, 'watcher-image-patch.json': watcher_patch}


def node_config(target, read):
    """Resolve raw containerd content; never confuse index/manifest IDs with config."""
    def content(digest):
        require(bool(DIGEST.fullmatch(digest)), 'Invalid node content digest')
        raw = read(digest)
        require('sha256:' + hashlib.sha256(raw).hexdigest() == digest, 'Node content checksum mismatch')
        return json.loads(raw)

    manifest = content(target)
    if 'manifests' in manifest:
        selected = [m for m in manifest['manifests'] if m.get('platform', {}).get('os') == 'linux'
                    and m.get('platform', {}).get('architecture') == 'amd64']
        require(len(selected) == 1, 'Exactly one linux/amd64 node manifest required')
        manifest = content(selected[0]['digest'])
    digest = manifest['config']['digest']
    config = content(digest)
    require(config.get('os') == 'linux' and config.get('architecture') == 'amd64', 'Node platform mismatch')
    return digest


def verify_nodes(plan, nodes, lookup, now=None):
    now = now or datetime.now(timezone.utc)
    require(plan.get('cluster') == 'fintech' and plan.get('context') == 'kind-fintech'
            and set(plan.get('nodes', [])) == set(NODES), 'Unapproved plan target')
    require(set(nodes) == set(NODES) and len(nodes) == len(NODES), 'Required node missing or extra node found')
    require(set(plan.get('images', {})) == set(COMPONENTS), 'Five image receipts required')
    result = {}
    for node in NODES:
        result[node] = {}
        for name in COMPONENTS:
            entry = plan['images'][name]
            for field in ('vulnerability_scan_created_at', 'secret_scan_created_at'):
                created = datetime.fromisoformat(entry[field].replace('Z', '+00:00'))
                require(created.tzinfo is not None and -timedelta(minutes=5) <= now-created <= timedelta(hours=24),
                        'Scan expired before node verification')
            require(entry['image'] == local_ref(name, entry['image_config_digest']), 'Mutable or wrong image reference')
            actual = lookup(node, entry['image'])
            require(actual == entry['image_config_digest'], 'Node/config mismatch: ' + node + '/' + name)
            result[node][name] = actual
    return {'nodes': result, 'node_verification': 'VERIFIED', 'shared_adoption_authorized': False}


def lookup(node, ref):
    prefix = ['docker', 'exec', node, 'ctr', '--namespace', 'k8s.io']
    listing = subprocess.check_output(prefix + ['images', 'list'], text=True)
    canonical = 'docker.io/' + ref
    matches = [line.split()[2] for line in listing.splitlines()[1:]
               if line.split() and line.split()[0] == canonical]
    require(len(matches) == 1, 'Immutable local tag missing from node: ' + node)
    return node_config(matches[0], lambda digest: subprocess.check_output(prefix + ['content', 'get', digest]))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['prepare', 'verify-nodes'])
    parser.add_argument('--spec', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    spec = json.loads(args.spec.read_text())
    now = datetime.now(timezone.utc)
    if args.command == 'prepare':
        result = prepare(spec, now)
        args.output.mkdir(exist_ok=False, parents=True)
        for name, document in dict(rendered(result), **{'plan.json': result}).items():
            (args.output / name).write_text(json.dumps(document, indent=2) + '\n')
    else:
        nodes = subprocess.check_output(['kind', 'get', 'nodes', '--name', 'fintech'], text=True).split()
        result = verify_nodes(spec, nodes, lookup)
        result['verified_at'] = now.isoformat()
        with args.output.open('x', encoding='utf-8') as stream:
            json.dump(result, stream, indent=2)
    print('Verified ' + args.command + '; no build, image load, registry write or Kubernetes apply executed')


if __name__ == '__main__':
    main()
