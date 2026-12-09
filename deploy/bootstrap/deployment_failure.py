"""Identify a failed immutable Argo revision, including failures before PostSync."""
import argparse
import json
from pathlib import Path
import re
from urllib.request import Request, urlopen


def failed_revision(application, deployments):
    status = application.get('status', {})
    sync = status.get('sync', {})
    revision = sync.get('revision', '')
    if not re.fullmatch('[0-9a-f]{40}', revision):
        return None
    operation = status.get('operationState', {})
    attempted = operation.get('syncResult', {}).get('revision')
    if attempted != revision:
        return None
    if operation.get('phase') in ('Failed', 'Error'):
        return revision
    if sync.get('status') != 'Synced':
        return None
    for deployment in deployments:
        spec, observed = deployment.get('spec', {}), deployment.get('status', {})
        if observed.get('observedGeneration', 0) < deployment['metadata'].get('generation', 1):
            continue
        if spec.get('replicas', 1) == 0:
            continue
        if any(c.get('type') == 'Progressing' and c.get('status') == 'False'
               and c.get('reason') == 'ProgressDeadlineExceeded'
               for c in observed.get('conditions', [])):
            return revision
    return None


def dispatch(repository, revision, token):
    if not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', repository):
        raise ValueError('Invalid repository')
    if not re.fullmatch('[0-9a-f]{40}', revision):
        raise ValueError('Invalid revision')
    req = Request('https://api.github.com/repos/' + repository + '/dispatches',
                  data=json.dumps({'event_type': 'deployment-failed',
                                   'client_payload': {'promotion_sha': revision}}).encode(),
                  headers={'Authorization': 'Bearer ' + token, 'Accept': 'application/vnd.github+json',
                           'Content-Type': 'application/json'}, method='POST')
    with urlopen(req, timeout=15) as response:
        if response.status != 204:
            raise RuntimeError('Failure dispatch was not accepted')


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--application', required=True, type=Path)
    p.add_argument('--deployments', required=True, type=Path)
    args = p.parse_args()
    revision = failed_revision(json.loads(args.application.read_text()),
                               json.loads(args.deployments.read_text())['items'])
    print(json.dumps({'failed_revision': revision}))


if __name__ == '__main__':
    main()
