"""Observe an operator-authorized rollout with read-only Kubernetes/health requests."""
import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import subprocess
import time
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, build_opener

from ha_validation import policy, placement, rolling


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def endpoint(url):
    parsed = urlsplit(url)
    if (parsed.username or parsed.password or parsed.query or parsed.fragment or not parsed.hostname
            or parsed.path not in ('/healthz', '/actuator/health/readiness')
            or not (parsed.scheme == 'https' or parsed.scheme == 'http' and parsed.hostname in ('127.0.0.1', 'localhost'))):
        raise ValueError('Trusted HTTPS or local port-forward health endpoint only')


def health(url):
    endpoint(url)
    try:
        with build_opener(NoRedirect()).open(url, timeout=0.8) as response:
            data = json.loads(response.read(4096))
            return {'http_status': response.status, 'http_up': data.get('status') == 'UP'}
    except HTTPError as error:
        return {'http_status': error.code, 'http_up': False}
    except Exception:
        return {'http_status': 0, 'http_up': False}


def deployment_view(item):
    # Only evidence fields: do not export env, commands, mounted credentials or URLs.
    spec = item['spec']; pod = spec['template']['spec']
    fields = ('terminationGracePeriodSeconds', 'tolerations', 'affinity', 'topologySpreadConstraints')
    containers = []
    for container in pod['containers']:
        view = {k: container[k] for k in ('name', 'resources') if k in container}
        for name in ('startupProbe', 'readinessProbe', 'livenessProbe'):
            if container.get(name):
                view[name] = {'configured': True}
        containers.append(view)
    return {'metadata': {k: item['metadata'][k] for k in ('uid', 'name', 'namespace', 'generation')},
            'spec': {k: spec[k] for k in ('replicas', 'strategy', 'selector', 'minReadySeconds') if k in spec} |
                    {'template': {'spec': {k: pod[k] for k in fields if k in pod} |
                        {'containers': containers}}},
            'status': {k: item.get('status', {}).get(k) for k in
                       ('replicas', 'updatedReplicas', 'readyReplicas', 'availableReplicas', 'observedGeneration')}}


def pod_views(items):
    return [{'metadata': {k: p['metadata'].get(k) for k in ('uid', 'name', 'namespace', 'labels', 'deletionTimestamp')},
             'spec': {'nodeName': p['spec'].get('nodeName')},
             'status': {'conditions': p.get('status', {}).get('conditions', [])}} for p in items]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--context', required=True)
    parser.add_argument('--namespace', required=True)
    parser.add_argument('--deployment', required=True)
    parser.add_argument('--url', required=True)
    parser.add_argument('--seconds', type=int, default=180)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--observe', action='store_true')
    args = parser.parse_args()
    endpoint(args.url)
    if not 10 <= args.seconds <= 300:
        parser.error('Observation window must be 10..300 seconds')
    if not args.observe:
        print('Read-only plan: snapshot policy/placement, sample rollout+HTTP, retain gaps/failures. No rollout is triggered.')
        return
    args.output.mkdir(parents=True, exist_ok=False)
    def read(kind, name=None):
        cmd = ['kubectl', '--context', args.context, '--request-timeout=2s', '-n', args.namespace, 'get', kind]
        if name:
            cmd.append(name)
        return json.loads(subprocess.check_output(cmd+['-o','json'], text=True, timeout=4))
    def nodes():
        return [{'metadata': {k: n['metadata'][k] for k in ('name','labels')},
                 'status': {'conditions': n['status'].get('conditions', [])}} for n in read('nodes')['items']]
    report = {'context': args.context, 'namespace': args.namespace, 'deployment': args.deployment,
              'health_url':args.url,
              'started': datetime.now(timezone.utc).isoformat(), 'result': 'unverified',
              'node_failure_and_network': 'not exercised by this observer'}
    samples = []
    def write(name, data):
        (args.output/name).write_text(json.dumps(data, indent=2), encoding='utf-8')
    try:
        initial = deployment_view(read('deployment', args.deployment))
        selector = initial['spec']['selector']['matchLabels']
        def pods():
            return pod_views([p for p in read('pods')['items'] if
                              all(p['metadata'].get('labels', {}).get(k) == v for k,v in selector.items())])
        before_nodes, before_pods = nodes(), pods()
        write('deployment.json', initial); write('nodes.json', {'items':before_nodes}); write('pods.json', {'items':before_pods})
        policy(initial); placement(initial, before_nodes, before_pods)
        start = time.monotonic()
        while time.monotonic()-start <= args.seconds:
            tick = time.monotonic()
            observed = deployment_view(read('deployment', args.deployment)); current_pods = pods()
            observation = health(args.url)
            samples.append({'elapsed_seconds':time.monotonic()-start, 'deployment':observed, **observation,
                            'ready_pod_uids':[p['metadata']['uid'] for p in current_pods if
                                not p['metadata'].get('deletionTimestamp') and any(c['type']=='Ready' and c['status']=='True'
                                    for c in p['status']['conditions'])]})
            write('rolling.json',samples)
            time.sleep(max(0, 1-(time.monotonic()-tick)))
        after_nodes, after_pods = nodes(), pods()
        write('nodes-after.json',{'items':after_nodes}); write('pods-after.json',{'items':after_pods})
        placement(samples[-1]['deployment'], after_nodes, after_pods); rolling(samples)
        report['result'] = 'observed-rollout-passed'
    except Exception as error:
        report['error_type'] = type(error).__name__
        raise
    finally:
        write('report.json',report)
    print('Read-only rollout evidence recorded; no network or node-failure proof claimed')


if __name__ == '__main__':
    main()
