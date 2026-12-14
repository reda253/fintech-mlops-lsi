"""Opt-in allow/deny enforcement probe confined to the GitOps lab namespace."""
import argparse
import copy
import json
from pathlib import Path
import time
from uuid import uuid4

from d24_lab import kube, command, NODE


PROBE = ('if ! nslookup server >/dev/null 2>&1; then echo P4_NETWORK:DNS_ERROR; exit 0; fi; '
         'body=$(wget -T 3 -O- http://server:8080/healthz 2>&1); code=$?; '
         'if [ "$code" = 0 ]; then case "$body" in *UP*) echo P4_NETWORK:HTTP_OK;; '
         '*) echo P4_NETWORK:HTTP_ERROR;; esac; '
         'else case "$body" in *"timed out"*) echo P4_NETWORK:TIMEOUT;; '
         '*) echo P4_NETWORK:CLIENT_ERROR;; esac; fi')


def probe(namespace, client, read=kube):
    # Transport/RBAC/exec errors MUST propagate, never become a policy-denied pass.
    value = read('-n', namespace, 'exec', client, '--', '/bin/sh', '-c', PROBE).strip()
    if value == 'P4_NETWORK:HTTP_OK':
        return 'allowed'
    if value == 'P4_NETWORK:TIMEOUT':
        return 'timeout'
    raise RuntimeError('Network probe inconclusive: DNS, HTTP, client or transport error')


def enforcement(namespace, read=kube):
    observations = []
    for _ in range(3):
        denied = probe(namespace, 'client', read)
        control = probe(namespace, 'authorized', read)
        observations.append({'unauthorized': denied, 'authorized': control})
    return all(row == {'unauthorized': 'timeout', 'authorized': 'allowed'} for row in observations), observations


def execute_probe(name, report):
    identity = command(['docker','inspect',NODE,'--format','{{ index .Config.Labels "io.x-k8s.kind.cluster" }}'])
    if identity != 'fintech-gitops-lab':
        raise RuntimeError('Unexpected laboratory container identity')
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
    authorized = copy.deepcopy(client)
    authorized['metadata'] = {'name': 'authorized', 'namespace': name, 'labels': {'app': 'authorized'}}
    for obj in (server, client, authorized, {'apiVersion': 'v1', 'kind': 'Service',
                'metadata': {'name': 'server', 'namespace': name},
                'spec': {'selector': {'app': 'netpol-server'}, 'ports': [{'port': 8080, 'targetPort': 8080}]}}):
        kube('create', '-f', '-', obj=obj)
    kube('-n', name, 'wait', '--for=condition=Ready', 'pod/server', 'pod/client', 'pod/authorized', '--timeout=90s')
    report['baseline_dns_http'] = all(probe(name, client) == 'allowed' for client in ('client', 'authorized'))
    if not report['baseline_dns_http']:
        raise RuntimeError('Baseline failed; cannot interpret policy test')
    kube('create', '-f', '-', obj={'apiVersion': 'networking.k8s.io/v1', 'kind': 'NetworkPolicy',
         'metadata': {'name': 'deny-server', 'namespace': name}, 'spec': {
             'podSelector': {'matchLabels': {'app': 'netpol-server'}}, 'policyTypes': ['Ingress']}})
    kube('create', '-f', '-', obj={'apiVersion': 'networking.k8s.io/v1', 'kind': 'NetworkPolicy',
         'metadata': {'name': 'allow-authorized', 'namespace': name}, 'spec': {
             'podSelector': {'matchLabels': {'app': 'netpol-server'}}, 'policyTypes': ['Ingress'],
             'ingress': [{'from': [{'podSelector': {'matchLabels': {'app': 'authorized'}}}],
                          'ports': [{'protocol': 'TCP', 'port': 8080}]}]}})
    time.sleep(10)
    passed, report['observations'] = enforcement(name)
    report['result'] = 'passed' if passed else 'failed'


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--execute', action='store_true')
    p.add_argument('--output', type=Path, required=True)
    args = p.parse_args()
    if not args.execute:
        print('Plan: isolated HTTP/DNS baseline, unauthorized deny, explicit authorized allow')
        return
    if args.output.exists() or not args.output.parent.is_dir():
        p.error('A new evidence file in an existing private output directory is required')
    name = 'p4-netpol-' + uuid4().hex[:8]
    report = {'namespace': name, 'result': 'running'}
    try:
        execute_probe(name, report)
    except Exception as error:
        report['result'] = 'unverified'
        report['error_type'] = type(error).__name__
        raise
    finally:
        with args.output.open('x', encoding='utf-8') as stream:
            json.dump(report, stream, indent=2)
    print(json.dumps(report))
    if report['result'] != 'passed':
        raise SystemExit(1)


if __name__ == '__main__':
    main()
