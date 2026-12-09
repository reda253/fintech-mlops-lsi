"""Opt-in allow/deny enforcement probe confined to the GitOps lab namespace."""
import argparse
import copy
import json
from pathlib import Path
import time
from uuid import uuid4

from d24_lab import kube


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--execute', action='store_true')
    p.add_argument('--output', type=Path, required=True)
    args = p.parse_args()
    if not args.execute:
        print('Plan: isolated HTTP/DNS baseline, unauthorized deny, explicit authorized allow')
        return
    name = 'p4-netpol-' + uuid4().hex[:8]
    report = {'namespace': name, 'result': 'running'}
    pilot = json.loads(kube('-n', 'fintech-gitops-pilot', 'get', 'deploy', 'pilot-frontend', '-o', 'json'))
    kube('create', '-f', '-', obj={'apiVersion': 'v1', 'kind': 'Namespace', 'metadata': {'name': name}})
    spec = copy.deepcopy(pilot['spec']['template']['spec'])
    spec['containers'][0]['name'] = 'server'
    spec['containers'][0]['resources'] = {'requests': {'cpu': '10m', 'memory': '16Mi'},
                                         'limits': {'cpu': '100m', 'memory': '128Mi'}}
    server = {'apiVersion': 'v1', 'kind': 'Pod', 'metadata': {'name': 'server', 'namespace': name,
              'labels': {'app': 'netpol-server'}}, 'spec': spec}
    client = copy.deepcopy(server)
    client['metadata'] = {'name': 'client', 'namespace': name, 'labels': {'app': 'unauthorized'}}
    app = client['spec']['containers'][0]
    app['name'] = 'client'
    app['command'] = ['/bin/sh', '-c', 'sleep 3600']
    for field in ('startupProbe', 'livenessProbe', 'readinessProbe'):
        app.pop(field, None)
    for obj in (server, client, {'apiVersion': 'v1', 'kind': 'Service',
                'metadata': {'name': 'server', 'namespace': name},
                'spec': {'selector': {'app': 'netpol-server'}, 'ports': [{'port': 8080, 'targetPort': 8080}]}}):
        kube('create', '-f', '-', obj=obj)
    kube('-n', name, 'wait', '--for=condition=Ready', 'pod/server', 'pod/client', '--timeout=90s')
    def reachable():
        try:
            return 'UP' in kube('-n', name, 'exec', 'client', '--', 'wget', '-T', '3', '-q', '-O-',
                                'http://server:8080/healthz')
        except Exception:
            return False
    report['baseline_dns_http'] = reachable()
    if not report['baseline_dns_http']:
        raise RuntimeError('Baseline failed; cannot interpret policy test')
    kube('create', '-f', '-', obj={'apiVersion': 'networking.k8s.io/v1', 'kind': 'NetworkPolicy',
         'metadata': {'name': 'deny-server', 'namespace': name}, 'spec': {
             'podSelector': {'matchLabels': {'app': 'netpol-server'}}, 'policyTypes': ['Ingress']}})
    time.sleep(10)
    report['unauthorized_blocked'] = not reachable()
    kube('create', '-f', '-', obj={'apiVersion': 'networking.k8s.io/v1', 'kind': 'NetworkPolicy',
         'metadata': {'name': 'allow-authorized', 'namespace': name}, 'spec': {
             'podSelector': {'matchLabels': {'app': 'netpol-server'}}, 'policyTypes': ['Ingress'],
             'ingress': [{'from': [{'podSelector': {'matchLabels': {'app': 'authorized'}}}],
                          'ports': [{'protocol': 'TCP', 'port': 8080}]}]}})
    kube('-n', name, 'label', 'pod', 'client', 'app=authorized', '--overwrite')
    time.sleep(5)
    report['authorized_allowed'] = reachable()
    report['result'] = 'passed' if report['unauthorized_blocked'] and report['authorized_allowed'] else 'failed'
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(report, stream, indent=2)
    print(json.dumps(report))
    if report['result'] != 'passed':
        raise SystemExit(1)


if __name__ == '__main__':
    main()
