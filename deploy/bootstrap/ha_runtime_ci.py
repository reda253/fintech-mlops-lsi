"""Real HA mechanics on a fresh GitHub runner cluster; never a shared context."""
import argparse
import copy
from datetime import datetime
import ipaddress
import json
import os
from pathlib import Path
import subprocess
import sys
import time

from ha_validation import policy, placement, require
from ha_observe import health
from network_lab import PROBE, enforcement, probe

CLUSTER = 'fintech-ha-ci'
CONTEXT = 'kind-' + CLUSTER
NS = 'p4-ha-ci'
IMAGE = 'fintech-ha-fixture:ci'
URL = 'http://127.0.0.1:18081/healthz'


def guard(environment=os.environ, platform=sys.platform):
    require(platform == 'linux' and environment.get('GITHUB_ACTIONS') == 'true'
            and environment.get('GITHUB_REPOSITORY') == 'reda253/fintech-mlops-lsi',
            'Execution is restricted to the isolated repository CI runner')
    config = Path(environment.get('KUBECONFIG', '')).resolve()
    root = Path(environment.get('RUNNER_TEMP', '/not-a-runner')).resolve()
    require(config.is_relative_to(root) and config != root, 'Runner-private kubeconfig required')


def run(args, data=None, timeout=30):
    return subprocess.check_output(args, input=data, text=True, timeout=timeout)


def kube(*args, obj=None, timeout=30):
    return run(['kubectl', '--context', CONTEXT, '--request-timeout=5s', *args],
               None if obj is None else json.dumps(obj), timeout)


def get(kind, name=None, namespace=None):
    args = [] if namespace is None else ['-n', namespace]
    return json.loads(kube(*args, 'get', kind, *([] if name is None else [name]), '-o', 'json'))


def fixture(cidr):
    require(not ipaddress.ip_network(cidr).overlaps(ipaddress.ip_network('192.168.0.0/16')),
            'Observer network must not include the workload Pod CIDR')
    patch = json.loads((Path(__file__).resolve().parents[1] / 'overlays/ha/frontend.json').read_text())
    pod = copy.deepcopy(patch['spec']['template']['spec'])
    for constraint in pod['topologySpreadConstraints']:
        constraint['labelSelector'] = {'matchLabels': {'app': NS}}
    pod.update(automountServiceAccountToken=False, terminationGracePeriodSeconds=30,
               tolerations=[{'key': 'node.kubernetes.io/'+key, 'operator': 'Exists',
                             'effect': 'NoExecute', 'tolerationSeconds': 30}
                            for key in ('not-ready', 'unreachable')],
               securityContext={'runAsNonRoot': True, 'runAsUser': 10001, 'runAsGroup': 10001,
                                'fsGroup': 10001, 'seccompProfile': {'type': 'RuntimeDefault'}},
               volumes=[{'name': 'www', 'emptyDir': {}}])
    check = {'httpGet': {'path': '/healthz', 'port': 8080}, 'periodSeconds': 1, 'timeoutSeconds': 1}
    pod['containers'] = [{'name': 'server', 'image': IMAGE, 'imagePullPolicy': 'Never',
        'command': ['/bin/sh', '-ec', 'printf \'%s\' \'{"status":"UP"}\' > /www/healthz; exec python3 -m http.server 8080 --bind 0.0.0.0 --directory /www'],
        'resources': {'requests': {'cpu': '10m', 'memory': '16Mi'}, 'limits': {'cpu': '100m', 'memory': '64Mi'}},
        'securityContext': {'allowPrivilegeEscalation': False, 'readOnlyRootFilesystem': True,
                            'capabilities': {'drop': ['ALL']}},
        'volumeMounts': [{'name': 'www', 'mountPath': '/www'}],
        'startupProbe': dict(check, failureThreshold=30), 'readinessProbe': dict(check, failureThreshold=2),
        'livenessProbe': dict(check, failureThreshold=5),
        'lifecycle': {'preStop': {'exec': {'command': ['/bin/sh', '-c', 'sleep 5']}}}}]
    deployment = {'apiVersion': 'apps/v1', 'kind': 'Deployment', 'metadata': {'name': NS, 'namespace': NS},
        'spec': {'replicas': 2, 'minReadySeconds': 5,
                 'strategy': {'type': 'RollingUpdate', 'rollingUpdate': {'maxSurge': 1, 'maxUnavailable': 0}},
                 'selector': {'matchLabels': {'app': NS}},
                 'template': {'metadata': {'labels': {'app': NS}}, 'spec': pod}}}
    policy(deployment)
    objects = [
        {'apiVersion': 'v1', 'kind': 'Namespace', 'metadata': {'name': NS}}, deployment,
        {'apiVersion': 'v1', 'kind': 'Service', 'metadata': {'name': 'server', 'namespace': NS},
         'spec': {'type': 'NodePort', 'externalTrafficPolicy': 'Local', 'selector': {'app': NS},
                  'ports': [{'port': 8080, 'targetPort': 8080, 'nodePort': 30080}]}},
        {'apiVersion': 'policy/v1', 'kind': 'PodDisruptionBudget', 'metadata': {'name': NS, 'namespace': NS},
         'spec': {'minAvailable': 1, 'selector': {'matchLabels': {'app': NS}}}}]
    for name in ('client', 'authorized'):
        client = copy.deepcopy(pod)
        for key in ('affinity', 'topologySpreadConstraints', 'volumes'):
            client.pop(key, None)
        client['nodeName'] = CLUSTER + '-worker'
        client['containers'] = [copy.deepcopy(pod['containers'][0])]
        app = client['containers'][0]
        app['command'] = ['/bin/sh', '-c', 'sleep 3600']
        for key in ('startupProbe', 'readinessProbe', 'livenessProbe', 'lifecycle', 'volumeMounts'):
            app.pop(key, None)
        objects.append({'apiVersion': 'v1', 'kind': 'Pod',
                        'metadata': {'name': name, 'namespace': NS, 'labels': {'app': name}}, 'spec': client})
    network = {'apiVersion': 'networking.k8s.io/v1', 'kind': 'NetworkPolicy',
        'metadata': {'name': 'paired-enforcement', 'namespace': NS},
        'spec': {'podSelector': {'matchLabels': {'app': NS}}, 'policyTypes': ['Ingress'],
                 'ingress': [{'from': [{'podSelector': {'matchLabels': {'app': 'authorized'}}},
                                      {'ipBlock': {'cidr': cidr}}],
                              'ports': [{'protocol': 'TCP', 'port': 8080}]}]}}
    return objects, network


def eviction_delay(pod, taint):
    """DeletionTimestamp includes the grace period; compare the inferred request time."""
    metadata = pod['metadata']
    if not metadata.get('deletionTimestamp'):
        return None
    parse = lambda value: datetime.fromisoformat(value.replace('Z', '+00:00'))
    return ((parse(metadata['deletionTimestamp']) - parse(taint['timeAdded'])).total_seconds()
            - metadata.get('deletionGracePeriodSeconds', 0))


def pod_probe(target):
    """IPv4 fixture: avoid BusyBox bare-name/AAAA lookup false negatives."""
    ipaddress.IPv4Address(target)
    return PROBE.replace('nslookup server',
                         'nslookup -type=A server.'+NS+'.svc.cluster.local.').replace(
                             'http://server:8080', 'http://'+target+':8080')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--execute', action='store_true')
    parser.add_argument('--render', action='store_true')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if not args.execute and not args.render:
        print('Plan: CI-only two-worker spread, paired CNI probes, observed rollout, paused-worker eviction and recovery')
        return
    guard()
    nodes = get('nodes')['items']
    require({n['metadata']['name'] for n in nodes} == {CLUSTER+'-control-plane', CLUSTER+'-worker', CLUSTER+'-worker2'},
            'Unexpected cluster inventory')
    require(not json.loads(kube('get', 'pvc', '-A', '-o', 'json'))['items'], 'No existing PVC may be present')
    for node in nodes:
        label = run(['docker', 'inspect', node['metadata']['name'], '--format',
                     '{{ index .Config.Labels "io.x-k8s.kind.cluster" }}']).strip()
        require(label == CLUSTER, 'Unexpected Docker node identity')
    network = json.loads(run(['docker', 'network', 'inspect', 'kind']))[0]
    cidr = next(c['Subnet'] for c in network['IPAM']['Config'] if ':' not in c['Subnet'])
    objects, netpol = fixture(cidr)
    out = args.output.resolve(); out.mkdir(parents=True, exist_ok=True)
    manifests = out/'fixture'; manifests.mkdir(exist_ok=True)
    for i, obj in enumerate(objects + [netpol]):
        (manifests/f'{i:02d}.json').write_text(json.dumps(obj, indent=2))
    if args.render:
        print('Fixture rendered for blocking configuration scan; not applied')
        return
    require(not (out/'report.json').exists(), 'Do not overwrite a previous runtime report')
    require(not any(n['metadata']['name'] == NS for n in get('namespace')['items']), 'Fixture namespace already exists')
    report = {'cluster': CLUSTER, 'result': 'unverified', 'image': IMAGE,
              'limitation': 'Synthetic CI infrastructure mechanics, not shared business HA or an official C5 campaign'}
    paused = False
    def save():
        (out/'report.json').write_text(json.dumps(report, indent=2))
    def server_pods():
        return [p for p in get('pods', namespace=NS)['items'] if p['metadata'].get('labels', {}).get('app') == NS]
    def roll(name):
        directory = out/name
        log = (out/(name+'.log')).open('w')
        observer = subprocess.Popen([sys.executable, '-B', str(Path(__file__).with_name('ha_observe.py')),
            '--context', CONTEXT, '--namespace', NS, '--deployment', NS, '--url', URL,
            '--seconds', '60', '--output', str(directory), '--observe'], stdout=log, stderr=subprocess.STDOUT)
        try:
            for _ in range(60):
                if observer.poll() is not None:
                    raise RuntimeError('Rollout observer stopped before mutation')
                path = directory/'rolling.json'
                if path.exists() and len(json.loads(path.read_text())) >= 3:
                    break
                time.sleep(.5)
            else:
                raise TimeoutError('Observer did not establish a baseline')
            kube('-n', NS, 'patch', 'deployment', NS, '--type=merge', '-p', json.dumps({
                'spec': {'template': {'metadata': {'annotations': {'p4.example/ci-roll': name}}}}}))
            require(observer.wait(timeout=100) == 0, 'Actual rollout observation failed; inspect retained log')
            report[name] = 'passed'; save()
        finally:
            if observer.poll() is None:
                observer.terminate(); observer.wait(timeout=10)
            log.close()
    try:
        kube('create', '-f', '-', obj={'apiVersion': 'v1', 'kind': 'List', 'items': objects})
        kube('-n', NS, 'rollout', 'status', 'deployment/'+NS, '--timeout=120s', timeout=150)
        kube('-n', NS, 'wait', '--for=condition=Ready', 'pod/client', 'pod/authorized', '--timeout=60s', timeout=80)
        report['worker_spread'] = placement(get('deployment', NS, NS), nodes, server_pods()); save()
        for name, address in (('loopback', URL), ('nodeport', 'http://'+next(
                n['status']['addresses'][0]['address'] for n in nodes
                if n['metadata']['name'] == CLUSTER+'-worker')+':30080/healthz')):
            result = subprocess.run(['curl', '--noproxy', '*', '-v', '--max-time', '3', address],
                                    capture_output=True, text=True, timeout=5)
            (out/('baseline-'+name+'.log')).write_text(result.stdout+'\n'+result.stderr)
        targets = [p['status']['podIP'] for p in server_pods()]
        def reader(target):
            ipaddress.ip_address(target)
            def read(*parts):
                parts = list(parts)
                if parts[-1] == PROBE:
                    parts[-1] = pod_probe(target)
                value = kube(*parts)
                report.setdefault('network_probe_markers', []).append({
                    'target': target, 'client': parts[3], 'marker': value.strip()})
                save()
                return value
            return read
        require(all(probe(NS, client, reader(target)) == 'allowed' for target in targets
                    for client in ('client', 'authorized')), 'Network baseline failed')
        kube('create', '-f', '-', obj=netpol); time.sleep(5)
        results = []
        for target in targets:
            passed, observations = enforcement(NS, reader(target))
            results.append({'pod_ip': target, 'passed': passed, 'observations': observations})
            require(passed, 'Paired policy enforcement failed on a server Pod')
        report['network_enforcement'] = results; save()
        require(health(URL)['http_up'], 'Source-preserving observer endpoint unavailable after NetworkPolicy')
        roll('rolling-update')
        victim = CLUSTER+'-worker2'
        original = next(p for p in server_pods() if p['spec']['nodeName'] == victim)
        node_uid = get('node', victim)['metadata']['uid']
        report['failure_target'] = {'node': victim, 'node_uid': node_uid, 'pod_uid': original['metadata']['uid']}
        paused = True; run(['docker', 'pause', victim])
        began = time.monotonic(); samples = []; taint = None; delay = None; recovered = False
        while time.monotonic()-began < 120:
            tick = time.monotonic(); node = get('node', victim); pods = server_pods()
            taint = next((t for t in node.get('spec', {}).get('taints', []) if
                          t.get('effect') == 'NoExecute' and t.get('key') in
                          ('node.kubernetes.io/not-ready', 'node.kubernetes.io/unreachable')), taint)
            old = next((p for p in pods if p['metadata']['uid'] == original['metadata']['uid']), None)
            if taint and old and delay is None:
                delay = eviction_delay(old, taint)
            live = [p for p in pods if not p['metadata'].get('deletionTimestamp') and any(
                c['type'] == 'Ready' and c['status'] == 'True' for c in p.get('status', {}).get('conditions', []))]
            recovered = recovered or (len(live) == 2 and all(p['spec']['nodeName'] == CLUSTER+'-worker' for p in live)
                                      and all(p['metadata']['uid'] != original['metadata']['uid'] for p in live))
            samples.append({'elapsed_seconds': time.monotonic()-began, 'node_conditions': node['status']['conditions'],
                            'taints': node.get('spec', {}).get('taints', []), 'live_pods': [p['metadata']['uid'] for p in live],
                            **health(URL)})
            (out/'node-failure.json').write_text(json.dumps(samples, indent=2))
            time.sleep(max(0, 1-(time.monotonic()-tick)))
        report['node_failure'] = {'noexecute_taint': taint, 'inferred_eviction_delay_seconds': delay,
                                  'two_ready_on_survivor_before_resume': recovered,
                                  'http_failed_samples': sum(not s['http_up'] for s in samples)}; save()
        require(taint and delay is not None and delay >= 29, '30s toleration not demonstrated within 1s timestamp precision')
        require(recovered, 'Two Ready replicas did not recover on surviving worker before resume')
        run(['docker', 'unpause', victim]); paused = False
        kube('wait', '--for=condition=Ready', 'node/'+victim, '--timeout=120s', timeout=150)
        require(get('node', victim)['metadata']['uid'] == node_uid, 'Node identity changed')
        # Scheduling constraints do not rebalance existing Pods automatically.
        # Rollout with both workers Ready establishes a new placement baseline first.
        kube('-n', NS, 'patch', 'deployment', NS, '--type=merge', '-p', json.dumps({
            'spec': {'template': {'metadata': {'annotations': {'p4.example/rebalance': 'after-node-resume'}}}}}))
        kube('-n', NS, 'rollout', 'status', 'deployment/'+NS, '--timeout=120s', timeout=150)
        report['recovered_worker_spread'] = placement(get('deployment', NS, NS), get('nodes')['items'], server_pods())
        require(health(URL)['http_up'], 'Health did not recover')
        report['result'] = 'passed'; save(); print(json.dumps(report))
    finally:
        if paused:
            run(['docker', 'unpause', CLUSTER+'-worker2'])
        save()


if __name__ == '__main__':
    main()
