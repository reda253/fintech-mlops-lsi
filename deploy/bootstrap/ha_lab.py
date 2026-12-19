"""Bounded CPU-HPA/PDB experiment in the existing single-node GitOps lab only.

No shared writes, node restarts or fixture deletions. Does not validate business
capacity, multi-worker placement or production graceful shutdown.
"""
import argparse
import copy
from datetime import datetime, timezone
import json
from pathlib import Path
import subprocess
import time
from uuid import uuid4

from d24_lab import ROOT, NODE, command, kube


def install_metrics(manifest):
    data = json.loads(manifest.read_text())
    allowed = {
        ('ServiceAccount', 'metrics-server'), ('Service', 'metrics-server'),
        ('Deployment', 'metrics-server'), ('APIService', 'v1beta1.metrics.k8s.io'),
        ('ClusterRole', 'system:aggregated-metrics-reader'), ('ClusterRole', 'system:metrics-server'),
        ('ClusterRoleBinding', 'metrics-server:system:auth-delegator'),
        ('ClusterRoleBinding', 'system:metrics-server'), ('RoleBinding', 'metrics-server-auth-reader')}
    if {(obj['kind'], obj['metadata']['name']) for obj in data['items']} != allowed:
        raise ValueError('Only the reviewed Metrics Server resources are accepted')
    if any(obj['metadata'].get('namespace') not in (None, 'kube-system') for obj in data['items']):
        raise ValueError('Unexpected Metrics Server namespace')
    # All mutations use d24_lab.kube, bound to the fixed laboratory container.
    kube('apply', '-f', '-', obj=data)
    kube('-n', 'kube-system', 'rollout', 'status', 'deployment/metrics-server', '--timeout=75s')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--execute', action='store_true')
    parser.add_argument('--install-metrics-server', action='store_true')
    parser.add_argument('--metrics-manifest', type=Path)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.install_metrics_server and (not args.metrics_manifest or not args.metrics_manifest.is_file()):
        parser.error('A reviewed public Metrics Server export is required; this script never reads a shared context')
    if not args.execute:
        print('Plan: lab-only CPU70 scale 1->2->1, production cooldown, PDB dry-run eviction')
        return
    cluster = command(['docker', 'inspect', NODE, '--format',
                       '{{ index .Config.Labels "io.x-k8s.kind.cluster" }}'])
    if cluster != 'fintech-gitops-lab':
        raise RuntimeError('Unexpected laboratory identity')
    out = args.output.resolve()
    out.mkdir(parents=True, exist_ok=False)
    report = {'namespace': 'p4-ha-' + uuid4().hex[:8], 'result': 'running', 'events': []}
    name = report['namespace']
    created = False
    def record(event, **values):
        report['events'].append({'utc': datetime.now(timezone.utc).isoformat(), 'event': event, **values})
        (out / 'report.json').write_text(json.dumps(report, indent=2))
        print(event, flush=True)
    def get(kind, item):
        return json.loads(kube('-n', name, 'get', kind, item, '-o', 'json'))
    def wait(predicate, seconds, label):
        deadline = time.monotonic() + seconds
        while time.monotonic() < deadline:
            if predicate():
                record(label)
                return
            time.sleep(10)
        raise TimeoutError(label)
    try:
        if args.install_metrics_server:
            existing = json.loads(kube('-n', 'kube-system', 'get', 'deploy', '-o', 'json'))
            if not any(d['metadata']['name'] == 'metrics-server' for d in existing['items']):
                install_metrics(args.metrics_manifest)
                record('metrics-server-copied-from-read-only-source-with-lab-memory-cap')
        wait(lambda: any(c.get('type') == 'Available' and c.get('status') == 'True'
                        for c in json.loads(kube('get', 'apiservice', 'v1beta1.metrics.k8s.io',
                                               '-o', 'json')).get('status', {}).get('conditions', [])),
             60, 'lab-metrics-api-available')
        kube('get', '--raw', '/apis/metrics.k8s.io/v1beta1/nodes')
        pilot = json.loads(kube('-n', 'fintech-gitops-pilot', 'get', 'deploy', 'pilot-frontend', '-o', 'json'))
        spec = copy.deepcopy(pilot['spec']['template']['spec'])
        spec['automountServiceAccountToken'] = False
        app = spec['containers'][0]
        app['resources'] = {'requests': {'cpu': '10m', 'memory': '16Mi'},
                            'limits': {'cpu': '100m', 'memory': '32Mi'}}
        spec['containers'].append({
            'name': 'bounded-cpu', 'image': app['image'],
            'command': ['/bin/sh', '-c', 'end=$(($(date +%s)+900)); '
                        'while [ "$(date +%s)" -lt "$end" ]; do if grep -q true /control/enabled; then '
                        'i=0; while [ "$i" -lt 100000 ]; do i=$((i+1)); done; else sleep 1; fi; done; '
                        'while true; do sleep 3600; done'],
            'resources': {'requests': {'cpu': '20m', 'memory': '8Mi'},
                          'limits': {'cpu': '100m', 'memory': '16Mi'}},
            'securityContext': {'allowPrivilegeEscalation': False, 'readOnlyRootFilesystem': True,
                                'capabilities': {'drop': ['ALL']}},
            'volumeMounts': [{'name': 'control', 'mountPath': '/control', 'readOnly': True}]})
        spec.setdefault('volumes', []).append({'name': 'control', 'configMap': {'name': name}})
        availability = json.loads((ROOT / 'deploy/overlays/ha/availability.json').read_text())['items']
        behavior = next(o['spec']['behavior'] for o in availability if o['kind'] == 'HorizontalPodAutoscaler')
        hpa = {'apiVersion': 'autoscaling/v2', 'kind': 'HorizontalPodAutoscaler',
               'metadata': {'name': name, 'namespace': name}, 'spec': {
                   'scaleTargetRef': {'apiVersion': 'apps/v1', 'kind': 'Deployment', 'name': name},
                   'minReplicas': 1, 'maxReplicas': 2, 'behavior': behavior,
                   'metrics': [{'type': 'Resource', 'resource': {'name': 'cpu', 'target': {
                       'type': 'Utilization', 'averageUtilization': 70}}}]}}
        objects = [
            {'apiVersion': 'v1', 'kind': 'Namespace', 'metadata': {'name': name}},
            {'apiVersion': 'v1', 'kind': 'ConfigMap', 'metadata': {'name': name, 'namespace': name},
             'data': {'enabled': 'true'}},
            {'apiVersion': 'apps/v1', 'kind': 'Deployment', 'metadata': {'name': name, 'namespace': name},
             'spec': {'replicas': 1, 'selector': {'matchLabels': {'app': name}},
                      'template': {'metadata': {'labels': {'app': name}}, 'spec': spec}}},
            {'apiVersion': 'policy/v1', 'kind': 'PodDisruptionBudget',
             'metadata': {'name': name, 'namespace': name},
             'spec': {'minAvailable': 1, 'selector': {'matchLabels': {'app': name}}}}, hpa]
        created = True
        kube('create', '-f', '-', obj={'apiVersion': 'v1', 'kind': 'List', 'items': objects})
        wait(lambda: get('deploy', name).get('status', {}).get('availableReplicas') == 2, 240,
             'cpu70-hpa-scaled-up-two-available')
        wait(lambda: get('pdb', name).get('status', {}).get('disruptionsAllowed') == 1, 60,
             'pdb-allows-one-of-two')
        (out / 'scaled-up.json').write_text(json.dumps({'deployment': get('deploy', name),
                  'hpa': get('hpa', name), 'pdb': get('pdb', name)}, indent=2))
        kube('-n', name, 'patch', 'configmap', name, '--type=merge', '-p', '{"data":{"enabled":"false"}}')
        record('cpu-load-disabled-awaiting-config-projection-and-production-cooldown')
        wait(lambda: get('deploy', name).get('status', {}).get('replicas') == 1
             and get('deploy', name).get('status', {}).get('availableReplicas') == 1, 600,
             'hpa-scaled-down-one-after-production-cooldown')
        wait(lambda: get('pdb', name).get('status', {}).get('disruptionsAllowed') == 0, 60,
             'pdb-protects-last-available-pod')
        pods = json.loads(kube('-n', name, 'get', 'pods', '-l', 'app=' + name, '-o', 'json'))['items']
        eviction = {'apiVersion': 'policy/v1', 'kind': 'Eviction', 'metadata': {
            'name': pods[0]['metadata']['name'], 'namespace': name}}
        result = subprocess.run(['docker', 'exec', '-i', NODE, 'kubectl', '--kubeconfig',
                                '/etc/kubernetes/admin.conf', 'create', '--raw',
                                f'/api/v1/namespaces/{name}/pods/{pods[0]["metadata"]["name"]}/eviction?dryRun=All',
                                '-f', '-'], input=json.dumps(eviction), capture_output=True, text=True)
        if result.returncode == 0 or 'disruption budget' not in result.stderr.lower():
            raise RuntimeError('Expected PDB denial for last pod dry-run eviction')
        record('last-pod-eviction-dry-run-denied-no-pod-deleted')
        report['result'] = 'passed'
        record('complete', limitation='Single-node synthetic CPU load; no business capacity or two-worker claim')
    except Exception as error:
        report['result'] = 'failed'
        record('failed', error_type=type(error).__name__)
        raise
    finally:
        if created:
            try:
                kube('-n', name, 'patch', 'configmap', name, '--type=merge', '-p', '{"data":{"enabled":"false"}}')
            except Exception:
                record('load-disable-unverified-self-expiry-remains-bounded')


if __name__ == '__main__':
    main()
