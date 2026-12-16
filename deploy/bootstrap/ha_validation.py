"""Offline HA policy/evidence checks; planning never creates workloads or faults."""
import argparse
from decimal import Decimal
import json
from pathlib import Path
import re


def require(condition, message):
    if not condition:
        raise ValueError(message)


def quantity(value):
    match = re.fullmatch(r'([0-9]+(?:\.[0-9]+)?)(m|Ki|Mi|Gi|Ti|Pi|Ei|[kMGTPE])?',str(value))
    require(match is not None,'Unsupported resource quantity')
    scales={'m':Decimal('.001'),'k':1000,'M':1000**2,'G':1000**3,'T':1000**4,'P':1000**5,'E':1000**6}
    scales.update({suffix:1024**power for power,suffix in enumerate(('Ki','Mi','Gi','Ti','Pi','Ei'),1)})
    result=Decimal(match[1])*scales.get(match[2],1)
    require(result>0,'Unbounded/zero resource quantity')
    return result


def policy(deployment):
    spec = deployment['spec']; pod = spec['template']['spec']
    require(spec['strategy'].get('type','RollingUpdate') == 'RollingUpdate'
            and spec['strategy']['rollingUpdate'] == {'maxSurge': 1, 'maxUnavailable': 0}, 'Unsafe rolling update')
    require(pod.get('terminationGracePeriodSeconds', 0) >= 30, 'Graceful shutdown budget missing')
    failures = {'node.kubernetes.io/not-ready', 'node.kubernetes.io/unreachable'}
    tolerations = [t for t in pod.get('tolerations', []) if t.get('effect') in ('NoExecute', '', None)]
    for key in failures:
        matches = [t for t in tolerations if t.get('key', '') in ('', key)]
        require(matches and all(t.get('tolerationSeconds') == 30 for t in matches), 'Failure toleration must be 30 seconds')
    spread = pod.get('topologySpreadConstraints', [])
    require(any(c.get('topologyKey') == 'kubernetes.io/hostname' and c.get('maxSkew') == 1
                and c.get('whenUnsatisfiable') == 'DoNotSchedule' and c.get('minDomains', 1) == 1
                and c.get('nodeTaintsPolicy') == c.get('nodeAffinityPolicy') == 'Honor'
                and c.get('matchLabelKeys') == ['pod-template-hash']
                and c['labelSelector'].get('matchLabels') == deployment['spec']['selector']['matchLabels']
                for c in spread), 'Taint-aware worker spread missing')
    terms = pod['affinity']['nodeAffinity']['requiredDuringSchedulingIgnoredDuringExecution']['nodeSelectorTerms']
    require(terms and all(any(e['key'] == 'node-role.kubernetes.io/control-plane' and e['operator'] == 'DoesNotExist'
                             for e in term.get('matchExpressions', [])) for term in terms), 'Control-plane exclusion missing')
    for container in pod['containers']:
        require(all(container.get(p) for p in ('startupProbe', 'readinessProbe', 'livenessProbe')), 'Health probes missing')
        require(all(container.get('resources', {}).get(bound, {}).get(resource)
                    for bound in ('requests', 'limits') for resource in ('cpu', 'memory')), 'Resources missing')
        for resource in ('cpu','memory'):
            require(quantity(container['resources']['limits'][resource]) >= quantity(container['resources']['requests'][resource]),
                    'Resource limit is below its request')


def placement(deployment, nodes, pods):
    require(deployment['spec'].get('replicas', 0) >= 2, 'Single replica cannot demonstrate worker HA')
    workers = {n['metadata']['name'] for n in nodes if
               'node-role.kubernetes.io/control-plane' not in n['metadata'].get('labels', {})
               and any(c['type'] == 'Ready' and c['status'] == 'True' for c in n.get('status', {}).get('conditions', []))}
    require(len(workers) >= 2, 'Two Ready workers required')
    domains={n['metadata'].get('labels',{}).get('kubernetes.io/hostname') for n in nodes if n['metadata']['name'] in workers}
    require(None not in domains and len(domains)==len(workers),'Distinct worker topology domains required')
    counts = dict.fromkeys(workers, 0); seen = set()
    selector = deployment['spec']['selector']['matchLabels']
    for pod in pods:
        meta = pod['metadata']
        if meta.get('namespace') != deployment['metadata']['namespace'] or not all(meta.get('labels', {}).get(k) == v for k,v in selector.items()):
            continue
        if meta.get('deletionTimestamp') or not any(c['type'] == 'Ready' and c['status'] == 'True' for c in pod.get('status', {}).get('conditions', [])):
            continue
        require(meta['uid'] not in seen, 'Duplicate Pod evidence')
        seen.add(meta['uid'])
        require(pod['spec']['nodeName'] in workers, 'Replica is not on a Ready worker')
        counts[pod['spec']['nodeName']] += 1
    require(sum(counts.values()) == deployment['spec']['replicas'] and max(counts.values())-min(counts.values()) <= 1,
            'Available replicas are not evenly spread across workers')
    return counts


def rolling(samples):
    require(len(samples) >= 3, 'Continuous rollout observations required')
    replicas = samples[0]['deployment']['spec']['replicas']
    previous = None
    uid = samples[0]['deployment']['metadata']['uid']
    for sample in samples:
        deployment = sample['deployment']
        elapsed = sample['elapsed_seconds']
        require((previous is None and 0 <= elapsed <= 2)
                or (previous is not None and previous < elapsed <= previous+2),
                'Rollout observation gap')
        previous = sample['elapsed_seconds']
        require(deployment['metadata']['uid'] == uid and deployment['spec']['replicas'] == replicas, 'Deployment identity/replicas changed')
        require(sample.get('http_status') == 200 and sample.get('http_up') is True, 'Availability probe failed')
        require(deployment['status'].get('availableReplicas', 0) >= replicas, 'Rollout lost availability')
    first, last = samples[0]['deployment'], samples[-1]['deployment']
    require(last['metadata']['generation'] > first['metadata']['generation'], 'No real rollout observed')
    require(last['status'].get('observedGeneration', 0) >= last['metadata']['generation']
            and last['status'].get('updatedReplicas') == replicas, 'Rollout did not finish')
    require(samples[-1]['elapsed_seconds']-samples[0]['elapsed_seconds'] >= last['spec'].get('minReadySeconds', 0),
            'Observation window shorter than minReadySeconds')
    require(set(samples[0]['ready_pod_uids']).isdisjoint(samples[-1]['ready_pod_uids'])
            and len(set(samples[-1]['ready_pod_uids'])) == replicas, 'Pod replacement not demonstrated')


def plan():
    return {'execute': False, 'authorization_required': True,
            'environment': 'isolated cluster, two Ready workers, enforcing CNI, no existing PVCs on fault target',
            'reuse': ['previous CPU70/PDB proof where resource versions match; no automatic rerun'],
            'prerequisites': ['sufficient host/Docker memory including surge and single-worker failover',
                              'approved read-only Sparkov files on both eligible Customer workers',
                              'current application/controller images and secrets; no shared deployment authorized'],
            'cases': ['rendered policy/probes/resources/tolerations', 'two-worker Ready replica spread',
                      'rolling update with >=1Hz HTTP and deployment samples',
                      'three paired unauthorized-deny/authorized-allow DNS+HTTP probes',
                      'authorized isolated-worker loss, taint/eviction timestamps, >=30s NoExecute budget, recovery readiness'],
            'limitations': 'Offline validators do not prove a real rollout, CNI enforcement or node recovery without actual observations.'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--plan', action='store_true')
    parser.add_argument('--deployment', type=Path)
    parser.add_argument('--nodes', type=Path)
    parser.add_argument('--pods', type=Path)
    parser.add_argument('--rollout', type=Path)
    args = parser.parse_args()
    if args.plan:
        print(json.dumps(plan(), indent=2))
    elif all((args.deployment, args.nodes, args.pods, args.rollout)):
        workload = json.loads(args.deployment.read_text())
        policy(workload)
        counts = placement(workload, json.loads(args.nodes.read_text())['items'], json.loads(args.pods.read_text())['items'])
        rolling(json.loads(args.rollout.read_text()))
        print(json.dumps({'policy': 'passed', 'spread': counts, 'rollout_observations': 'passed',
                          'network_and_node_failure': 'require separate runtime evidence'}))
    else:
        parser.error('Use --plan or provide all four existing evidence files')
