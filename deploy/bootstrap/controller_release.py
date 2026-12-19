"""Prepare offline controller publication plans and verify post-pull evidence.

No command in this utility tags, pushes, publishes, logs in or applies resources.
"""
import argparse
from datetime import datetime, timedelta, timezone
import hashlib
import json
from pathlib import Path
import re
import tarfile

REPOSITORY = 'reda253/fintech-mlops-lsi'
COMPONENTS = {'argocd', 'redis', 'dex', 'sealed-secrets'}
DIGEST = re.compile(r'sha256:[0-9a-f]{64}')


def require(condition, message):
    if not condition:
        raise ValueError(message)


def checksum(path):
    with Path(path).open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def blob(bundle, digest):
    require(bool(DIGEST.fullmatch(digest)), 'Invalid OCI digest')
    stream = bundle.extractfile('blobs/sha256/' + digest.split(':')[1])
    require(stream is not None, 'Missing OCI blob')
    data = stream.read()
    require('sha256:' + hashlib.sha256(data).hexdigest() == digest, 'OCI blob checksum mismatch')
    return json.loads(data)


def archive_identity(path, expected_index):
    with tarfile.open(path) as bundle:
        index = json.load(bundle.extractfile('index.json'))
        require(len(index['manifests']) == 1, 'Export exactly one image per archive')
        require(index['manifests'][0]['digest'] == expected_index, 'Archive/index identity mismatch')
        manifest_index = blob(bundle, expected_index)
        platforms = [m for m in manifest_index.get('manifests', [])
                     if m.get('platform', {}).get('os') == 'linux'
                     and m.get('platform', {}).get('architecture') == 'amd64']
        require(len(platforms) == 1, 'Exactly one linux/amd64 manifest required')
        manifest_digest = platforms[0]['digest']
        manifest = blob(bundle, manifest_digest)
        config_digest = manifest['config']['digest']
        config = blob(bundle, config_digest)
        require(config['os'] == 'linux' and config['architecture'] == 'amd64', 'Platform mismatch')
        return manifest_digest, config_digest


def scan(report, config_digest, now, after=None):
    require(report.get('ArtifactType') == 'container_image' and report.get('Results'), 'Incomplete image scan')
    require(report.get('Metadata', {}).get('ImageID') == config_digest, 'Scan/config identity mismatch')
    created = datetime.fromisoformat(report['CreatedAt'].replace('Z', '+00:00'))
    require(created.tzinfo is not None and -timedelta(minutes=5) <= now-created <= timedelta(hours=24),
            'Scan is stale or future-dated; refresh before publication')
    require(after is None or created >= after, 'Post-publication scan predates the approved plan')
    for result in report['Results']:
        require(not result.get('Secrets'), 'Secret findings block publication')
        require(not any(v.get('Severity') not in ('LOW', 'MEDIUM')
                        for v in result.get('Vulnerabilities') or []), 'Blocking or unknown vulnerability severity')


def plan(spec, inspected, now):
    require(spec.get('repository') == REPOSITORY, 'Unexpected GHCR repository')
    require(bool(re.fullmatch(r'[0-9a-f]{40}', spec.get('recipe_commit', ''))), 'Full recipe commit required')
    require(set(spec.get('images', {})) == COMPONENTS, 'All four controllers are required')
    by_id = {item['Id']: item for item in inspected}
    images = {}
    for name, entry in spec['images'].items():
        image_id = entry['local_index_digest']
        require(image_id in by_id and entry['local_tag'] in by_id[image_id].get('RepoTags', []),
                'Inspected local image identity changed')
        manifest, config = archive_identity(entry['archive'], image_id)
        report = json.loads(Path(entry['scan']).read_text())
        scan(report, config, now)
        destination = f'ghcr.io/{REPOSITORY}/controllers/{name}'
        images[name] = {
            'local_tag': entry['local_tag'], 'local_index_digest': image_id,
            'platform_manifest_digest': manifest, 'image_config_digest': config,
            'archive_sha256': checksum(entry['archive']), 'scan_sha256': checksum(entry['scan']),
            'scan_created_at': report['CreatedAt'],
            'destination_tag': destination + ':gitops-' + spec['recipe_commit'] + '-' + image_id[7:19],
            'expected_published_ref': destination + '@' + image_id}
    return {'schema': 1, 'created_at': now.isoformat(), 'repository': REPOSITORY,
            'recipe_commit': spec['recipe_commit'], 'platform': 'linux/amd64',
            'publication_authorization': 'required', 'published': False, 'images': images}


def verify(publication_plan, evidence, now):
    require(publication_plan.get('schema') == 1 and publication_plan.get('repository') == REPOSITORY,
            'Unexpected publication plan')
    require(publication_plan.get('representation') != 'review_projection',
            'Use the original approved payload, not the review projection')
    require(set(publication_plan['images']) == COMPONENTS and set(evidence) == COMPONENTS,
            'All four publication receipts are required')
    created = datetime.fromisoformat(publication_plan['created_at'])
    receipts = {}
    for name, expected in publication_plan['images'].items():
        actual = evidence[name]
        require(actual.get('pull_exit_code') == 0, 'Remote digest pull was not successful')
        inspected = actual['inspection']
        ref = expected['expected_published_ref']
        require(ref == f'ghcr.io/{REPOSITORY}/controllers/{name}@' + expected['local_index_digest'],
                'Published reference is outside the approved controller scope')
        require(actual.get('pulled_ref') == ref and inspected['Id'] == expected['local_index_digest']
                and ref in inspected.get('RepoDigests', []), 'Published digest differs from approved image')
        pulled_at = datetime.fromisoformat(actual['pull_completed_at'])
        require(pulled_at.tzinfo is not None and created <= pulled_at <= now,
                'Remote pull timestamp is outside the publication window')
        report = json.loads(Path(actual['scan']).read_text())
        scan(report, expected['image_config_digest'], now, after=pulled_at)
        receipts[name] = {'image': ref, 'image_config_digest': expected['image_config_digest'],
                          'scan_sha256': checksum(actual['scan']), 'scan_created_at': report['CreatedAt']}
    return {'schema': 1, 'repository': REPOSITORY, 'verified_at': now.isoformat(), 'images': receipts}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['plan', 'verify'])
    parser.add_argument('--spec', type=Path, required=True)
    parser.add_argument('--evidence', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    spec = json.loads(args.spec.read_text())
    evidence = json.loads(args.evidence.read_text())
    now = datetime.now(timezone.utc)
    result = plan(spec, evidence, now) if args.command == 'plan' else verify(spec, evidence, now)
    if args.command == 'verify':
        result['publication_plan_sha256'] = checksum(args.spec)
    with args.output.open('x', encoding='utf-8', newline='\n') as stream:
        json.dump(result, stream, indent=2)
        stream.write('\n')
    print('Verified ' + args.command + '; no registry or Kubernetes mutation executed')


if __name__ == '__main__':
    main()
