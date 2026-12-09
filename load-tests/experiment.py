"""Plan C1-C9; execution requires explicit operator approval and bounded recovery."""
import argparse
import json
import signal
import subprocess
import sys
import time
from pathlib import Path

TARGETS = {
    'C1': ('fintech', 'risk-service', 'pod'),
    'C2': ('ml', 'ml-service', 'pod'),
    'C3': ('fintech', 'api-gateway', 'pod'),
    'C4': ('ml', 'ml-service', 'scale'),
    'C5': ('', 'fintech-worker2', 'node'),
    'C6': ('data', 'rabbitmq', 'pod'),
    'C7': ('data', 'postgres', 'pod'),
    'C8': ('ml', 'mlflow', 'scale'),
    'C9': ('argocd', 'fintech-team', 'git'),
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--name', choices=TARGETS, required=True)
    parser.add_argument('--context', required=True)
    parser.add_argument('--seconds', type=int, default=30)
    parser.add_argument('--execute', action='store_true')
    parser.add_argument('--approved-context')
    parser.add_argument('--output', type=Path)
    parser.add_argument('--journal', type=Path)
    parser.add_argument('--preflight', action='store_true')
    args = parser.parse_args()
    if not 1 <= args.seconds <= 120:
        parser.error('Duration must be between 1 and 120 seconds')
    ns, app, mode = TARGETS[args.name]
    print(json.dumps({'experiment': args.name, 'context': args.context, 'namespace': ns,
                      'target': app, 'mode': mode, 'seconds': args.seconds, 'execute': args.execute}))
    if not args.execute and not args.preflight:
        return
    if mode == 'git':
        if args.preflight:
            print('C9 is confined to the isolated Git/Argo lab; no shared injection supported')
            return
        if args.context != 'kind-fintech-gitops-lab' or args.approved_context != args.context or not args.output:
            parser.error('C9 execution is confined to the GitOps lab and requires a new output directory')
        subprocess.run([sys.executable, '-B', str(Path(__file__).resolve().parents[1] / 'deploy/bootstrap/d24_lab.py'),
                        '--execute', '--output', str(args.output)], check=True)
        return
    if args.context != 'kind-fintech' or (args.execute and args.context != args.approved_context):
        parser.error('Execution requires explicit approval of kind-fintech; node names are cluster-specific')
    if args.execute and (not args.journal or args.journal.exists()):
        parser.error('A new recovery journal path is mandatory for execution')
    if args.execute:
        signal.signal(signal.SIGTERM, lambda signum, frame: sys.exit(143))
    recovery = {'context': args.context, 'name': args.name, 'mode': mode, 'namespace': ns, 'target': app}
    def record(phase):
        recovery['phase'] = phase
        if args.journal:
            args.journal.write_text(json.dumps(recovery, indent=2), encoding='utf-8')
    base = ['kubectl', '--context', args.context]

    def kube(*cmd):
        return subprocess.check_output(base + list(cmd), text=True, timeout=60)

    apps = json.loads(kube('get', 'applications.argoproj.io', '-A', '-o', 'json'))
    if any(a.get('spec', {}).get('syncPolicy', {}).get('automated') is not None
           and a['spec']['syncPolicy']['automated'].get('enabled', True)
           for a in apps.get('items', [])):
        raise RuntimeError('Review and pause reconciliation before changing replicas or pods')
    if mode == 'node':
        node = json.loads(kube('get', 'node', app, '-o', 'json'))
        if node['metadata'].get('labels', {}).get('node-role.kubernetes.io/control-plane') is not None:
            raise RuntimeError('Control-plane disruption forbidden')
        data = json.loads(kube('-n', 'data', 'get', 'pods', '-o', 'json'))
        if any(p['spec'].get('nodeName') == app for p in data['items']):
            raise RuntimeError('Worker hosts persistent data; refusing node stop')
        if args.preflight:
            print('Node preconditions passed; no changes made')
            return
        recovery['recovery_command'] = ['docker', 'start', app]
        record('prepared')
        try:
            record('injecting')
            subprocess.run(['docker', 'stop', '--timeout', '10', app], check=True, timeout=30)
            time.sleep(args.seconds)
        finally:
            record('recovering')
            subprocess.run(['docker', 'start', app], check=True, timeout=60)
            record('recovered')
    elif mode == 'scale':
        hpas = json.loads(kube('-n', ns, 'get', 'hpa', '-o', 'json'))['items']
        if any(h['spec']['scaleTargetRef']['name'] == app for h in hpas):
            raise RuntimeError('An HPA owns replicas; use a reviewed Git experiment plan instead')
        obj = json.loads(kube('-n', ns, 'get', 'deployment', app, '-o', 'json'))
        replicas = obj['spec'].get('replicas', 1)
        if args.preflight:
            print('Scale preconditions passed; no changes made')
            return
        recovery['original_replicas'] = replicas
        recovery['recovery_command'] = base + ['-n', ns, 'scale', 'deployment/' + app, '--replicas=' + str(replicas)]
        record('prepared')
        try:
            record('injecting')
            kube('-n', ns, 'scale', 'deployment/' + app, '--replicas=0')
            time.sleep(args.seconds)
        finally:
            record('recovering')
            kube('-n', ns, 'scale', 'deployment/' + app, '--replicas=' + str(replicas))
            kube('-n', ns, 'rollout', 'status', 'deployment/' + app, '--timeout=45s')
            record('recovered')
    else:
        pods = json.loads(kube('-n', ns, 'get', 'pods', '-l', 'app=' + app, '-o', 'json'))['items']
        if not pods:
            raise RuntimeError('No pod found')
        if args.preflight:
            print('Pod preconditions passed; no changes made')
            return
        recovery['controller_recovery_required'] = True
        record('prepared')
        kube('-n', ns, 'delete', 'pod', pods[0]['metadata']['name'], '--wait=false')
        record('controller-recovery-pending')


if __name__ == '__main__':
    main()
