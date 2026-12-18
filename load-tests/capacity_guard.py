"""Read-only fixed-replica admission for an explicitly authorized capacity run."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
APPS = {'api-gateway', 'auth-service', 'customer-service', 'transaction-service',
        'risk-service', 'notification-service', 'audit-service', 'frontend'}


def counts(mode):
    if mode not in ('capacity-min', 'capacity-max'):
        raise ValueError('Capacity mode required')
    key = 'minReplicas' if mode == 'capacity-min' else 'maxReplicas'
    expected = {('fintech', 'audit-service'): 1, ('fintech', 'frontend'): 2}
    hpas = json.loads((ROOT/'deploy/overlays/ha/availability.json').read_text())['items']
    for item in hpas:
        if item['kind'] == 'HorizontalPodAutoscaler':
            expected[(item['metadata']['namespace'], item['spec']['scaleTargetRef']['name'])] = item['spec'][key]
    # The ML overlay patches behavior only; capacity bounds remain in the base.
    ml = (ROOT/'deploy/k8s/ml-service/hpa.yaml').read_text()
    bounds = re.findall(r'^  ' + key + r': ([1-9][0-9]*)\s*$', ml, re.MULTILINE)
    if len(bounds) != 1:
        raise ValueError('Review the ML HPA capacity bounds before calibration')
    expected[('ml', 'ml-service')] = int(bounds[0])
    return expected


def kubernetes(context, namespace, kind, name=None):
    command = ['kubectl', '--context', context, '--request-timeout=15s', '-n', namespace, 'get', kind]
    if name:
        command.append(name)
    return json.loads(subprocess.check_output(command + ['-o', 'json'], text=True, timeout=30))


def workload_identity(context, read=kubernetes):
    if context != 'kind-fintech':
        raise ValueError('Reviewed shared context required')
    workloads = []
    for namespace, names in (('fintech',APPS),('ml',{'ml-service'})):
        objects = {d['metadata']['name']:d for d in read(context,namespace,'deployments')['items']}
        for name in sorted(names):
            item = objects[name]
            images = [c['image'] for c in item['spec']['template']['spec']['containers']]
            if not images or any(not re.fullmatch(r'ghcr\.io/reda253/fintech-mlops-lsi/[a-z0-9/-]+@sha256:[a-f0-9]{64}', i) for i in images):
                raise ValueError('Comparable campaigns require reviewed immutable images')
            workloads.append({'namespace':namespace,'name':name,'uid':item['metadata']['uid'],'images':images,
                              'pod_template_sha256':hashlib.sha256(json.dumps(item['spec']['template'],sort_keys=True,
                                  separators=(',',':')).encode()).hexdigest()})
    config=read(context,'ml','configmap','ml-service-config')['data']
    if config.get('MODEL_MODE') != 'real' or not re.fullmatch(r'models:/fraud-detector/[1-9][0-9]*',config['MODEL_URI']):
        raise ValueError('Exact real model version required')
    return {'context':context,'cluster_uid':read(context,'kube-system','namespace','kube-system')['metadata']['uid'],
            'model_uri':config['MODEL_URI'],'workloads':workloads}


def capture(context, mode, steps, read=kubernetes):
    if context != 'kind-fintech' or type(steps) is not int or not 1 <= steps <= 50:
        raise ValueError('Reviewed context and bounded 1..50 capacity steps required')
    expected = counts(mode)
    if set(expected) != {('fintech', app) for app in APPS} | {('ml', 'ml-service')}:
        raise ValueError('Unexpected capacity workload inventory')
    deployments, hpas = [], []
    for namespace in ('fintech', 'ml'):
        items = read(context, namespace, 'deployments')['items']
        by_name = {item['metadata']['name']: item for item in items}
        for (ns, name), replicas in sorted(expected.items()):
            if ns != namespace:
                continue
            item = by_name[name]
            status = item.get('status', {})
            if (item['spec'].get('replicas') != replicas
                    or status.get('observedGeneration', 0) < item['metadata']['generation']
                    or any(status.get(k, 0) != replicas for k in
                           ('replicas', 'updatedReplicas', 'availableReplicas', 'readyReplicas'))):
                raise ValueError(name + ': fixed replica state is not fully available')
            images = [c['image'] for c in item['spec']['template']['spec']['containers']]
            if not images or any(not re.fullmatch(r'ghcr\.io/reda253/fintech-mlops-lsi/[a-z0-9/-]+@sha256:[a-f0-9]{64}', i) for i in images):
                raise ValueError(name + ': reviewed immutable GHCR images required')
            deployments.append({'namespace': ns, 'name': name, 'uid': item['metadata']['uid'],
                                'replicas': replicas, 'images': images,
                                'pod_template_sha256': hashlib.sha256(json.dumps(item['spec']['template'],
                                    sort_keys=True, separators=(',', ':')).encode()).hexdigest()})
        targets = set()
        for item in read(context, namespace, 'hpa')['items']:
            name = item['spec']['scaleTargetRef']['name']
            if (namespace, name) not in expected:
                continue
            if (name in targets or item['spec']['minReplicas'] != expected[(namespace, name)]
                    or item['spec']['maxReplicas'] != expected[(namespace, name)]):
                raise ValueError(name + ': HPA must be pinned through reviewed Git before calibration')
            targets.add(name)
            hpas.append({'namespace': namespace, 'name': item['metadata']['name'],
                         'uid': item['metadata']['uid'], 'target': name, 'replicas': expected[(namespace, name)]})
    config = read(context, 'ml', 'configmap', 'ml-service-config')['data']
    model = config['MODEL_URI']
    if config.get('MODEL_MODE') != 'real' or not re.fullmatch(r'models:/fraud-detector/[1-9][0-9]*', model):
        raise ValueError('Exact model version required by D20')
    cluster_uid = read(context, 'kube-system', 'namespace', 'kube-system')['metadata']['uid']
    return {'schema': 1, 'context': context, 'mode': mode, 'steps': steps, 'cluster_uid': cluster_uid,
            'model_uri': model, 'deployments': deployments,
            'hpas': sorted(hpas, key=lambda h: (h['namespace'], h['name']))}


def verify(path, approved_sha256, live):
    data = path.read_bytes()
    if not re.fullmatch('[a-f0-9]{64}', approved_sha256 or '') or hashlib.sha256(data).hexdigest() != approved_sha256:
        raise ValueError('Explicit approved capacity snapshot checksum required')
    if json.loads(data) != live:
        raise ValueError('Capacity configuration changed: reject this measurement')


def wait_stable(process, check, timeout, clock=time.monotonic, sleep=time.sleep):
    deadline = clock() + timeout
    while process.poll() is None:
        if clock() >= deadline:
            raise TimeoutError('Capacity load exceeded its approved duration')
        check()
        sleep(5)
    check()
    return process.returncode


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--context', required=True)
    parser.add_argument('--mode', choices=['capacity-min', 'capacity-max'], required=True)
    parser.add_argument('--steps', type=int, default=10)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    result = capture(args.context, args.mode, args.steps)
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(result, stream, indent=2)
    print('Read-only snapshot captured; operator/team approval is still required')
