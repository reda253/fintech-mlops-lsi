"""Collect read-only HPA/metrics evidence without reading Secrets or pod logs."""
import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import subprocess


def collect(context, namespace, deployment):
    base = ['kubectl', '--context', context, '--request-timeout=15s']
    report = {'observed_at': datetime.now(timezone.utc).isoformat(),
              'context': context, 'namespace': namespace, 'deployment': deployment,
              'observations': {}, 'unavailable': {}}
    commands = {
        'deployment': ['-n', namespace, 'get', 'deploy', deployment, '-o', 'json'],
        'pods': ['-n', namespace, 'get', 'pods', '-l', 'app=' + deployment, '-o', 'json'],
        'hpa': ['-n', namespace, 'get', 'hpa', '-o', 'json'],
        'events': ['-n', namespace, 'get', 'events', '-o', 'json'],
        'metrics': ['get', '--raw', '/apis/metrics.k8s.io/v1beta1/namespaces/' + namespace + '/pods'],
    }
    for label, args in commands.items():
        result = subprocess.run(base + args, capture_output=True, text=True, timeout=30)
        if result.returncode:
            report['unavailable'][label] = 'kubectl exit ' + str(result.returncode)
            continue
        value = json.loads(result.stdout)
        # Deployment and Pod specs can contain literal environment credentials.
        if label == 'deployment':
            value = {'generation': value['metadata']['generation'], 'status': value.get('status'),
                     'replicas': value['spec'].get('replicas'),
                     'containers': [{'name': c['name'], 'image': c['image'],
                                     'resources': c.get('resources', {})}
                                    for c in value['spec']['template']['spec']['containers']]}
        elif label == 'pods':
            value = [{'name': p['metadata']['name'], 'created': p['metadata']['creationTimestamp'],
                      'node': p['spec'].get('nodeName'), 'status': p.get('status')}
                     for p in value['items']]
        report['observations'][label] = value
    report['limitations'] = [
        'A snapshot cannot identify the first CPU threshold crossing; collect repeatedly during an approved run.',
        'Metrics Server does not expose CPU throttling. Use Prometheus cAdvisor counters.',
        'Pod creation-to-Ready includes scheduling, image pulling and startup; it is not model warmup alone.',
    ]
    return report


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--context', required=True)
    p.add_argument('--namespace', default='ml')
    p.add_argument('--deployment', default='ml-service')
    p.add_argument('--output', required=True, type=Path)
    args = p.parse_args()
    report = collect(args.context, args.namespace, args.deployment)
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(report, stream, indent=2)
    print('Evidence saved; unavailable:', ', '.join(report['unavailable']) or 'none')


if __name__ == '__main__':
    main()
