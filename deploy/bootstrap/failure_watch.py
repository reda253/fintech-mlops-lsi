"""One-shot in-cluster watcher: PostSync failure or rollout deadline -> guarded Git dispatch."""
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import ssl
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from deployment_failure import dispatch, failed_revision


def main():
    token = Path('/var/run/secrets/kubernetes.io/serviceaccount/token').read_text().strip()
    context = ssl.create_default_context(cafile='/var/run/secrets/kubernetes.io/serviceaccount/ca.crt')
    base = 'https://kubernetes.default.svc'
    def api(path, method='GET', body=None):
        req = Request(base + path, method=method,
                      headers={'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'},
                      data=None if body is None else json.dumps(body).encode())
        with urlopen(req, context=context, timeout=15) as response:
            return json.load(response)

    app = api('/apis/argoproj.io/v1alpha1/namespaces/argocd/applications/fintech-team')
    resources = {r['name'] for r in app.get('status', {}).get('resources', [])
                 if r.get('kind') == 'Deployment' and r.get('namespace') == 'fintech'}
    allowed = {'api-gateway', 'auth-service', 'customer-service', 'transaction-service',
               'risk-service', 'notification-service', 'audit-service', 'frontend'}
    deployments = [api('/apis/apps/v1/namespaces/fintech/deployments/' + name)
                   for name in sorted(resources & allowed)]
    revision = failed_revision(app, deployments)
    if not revision:
        print('No eligible deployment failure')
        return
    if os.environ.get('DISPATCH_ENABLED') != 'true':
        print(json.dumps({'eligible_revision': revision, 'dispatch': 'disabled'}))
        return
    lease_path = '/apis/coordination.k8s.io/v1/namespaces/argocd/leases/p4-failure-dispatch'
    lease = api(lease_path)
    spec = lease.get('spec', {})
    if spec.get('holderIdentity') == revision + ':sent':
        print('Failure already dispatched')
        return
    now = datetime.now(timezone.utc)
    renewed = spec.get('renewTime')
    if renewed and spec.get('holderIdentity', '').endswith(':pending'):
        age = (now - datetime.fromisoformat(renewed.replace('Z', '+00:00'))).total_seconds()
        if age < spec.get('leaseDurationSeconds', 300):
            print('Another watcher owns failure dispatch')
            return
    lease['spec'] = {'holderIdentity': revision + ':pending', 'leaseDurationSeconds': 300,
                     'renewTime': now.isoformat().replace('+00:00', 'Z')}
    try:
        lease = api(lease_path, 'PUT', lease)
    except HTTPError as error:
        if error.code == 409:
            print('Concurrent watcher acquired dispatch')
            return
        raise
    # A crash after HTTP acceptance can produce a retry; Git HEAD and title
    # guards make the resulting revert idempotent. Lease is not exactly-once delivery.
    github_token = Path('/credentials/token').read_text().strip()
    dispatch('reda253/fintech-mlops-lsi', revision, github_token)
    lease['spec']['holderIdentity'] = revision + ':sent'
    api(lease_path, 'PUT', lease)
    print(json.dumps({'dispatched_revision': revision}))


if __name__ == '__main__':
    try:
        main()
    except Exception:
        print('Failure watcher failed; inspect private operator evidence')
        raise SystemExit(1)
