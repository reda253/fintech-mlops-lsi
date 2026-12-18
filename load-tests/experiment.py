"""Plan C1-C9; execution requires explicit operator approval and bounded recovery."""
import argparse
import json
import re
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


def ready_pods(pods):
    return [p for p in pods if p.get('status', {}).get('phase') == 'Running'
            and not p['metadata'].get('deletionTimestamp')
            and any(c.get('type') == 'Ready' and c.get('status') == 'True'
                    for c in p.get('status', {}).get('conditions', []))]


def node_data_guard(pods, node):
    if any(p['spec'].get('nodeName') == node and any(v.get('persistentVolumeClaim')
           for v in p['spec'].get('volumes', [])) for p in pods):
        raise RuntimeError('Worker hosts a PVC in some namespace; refusing node stop')


def controlled_pod(pod, app, namespace):
    owners = [o for o in pod['metadata'].get('ownerReferences', []) if o.get('controller')]
    if len(owners) != 1 or not owners[0].get('uid'):
        raise RuntimeError('Pod has no verified recovery controller')
    owner = owners[0]
    if namespace == 'data':
        if owner['kind'] != 'StatefulSet' or owner['name'] != app:
            raise RuntimeError('Data fault requires the expected StatefulSet')
    elif owner['kind'] != 'ReplicaSet' or not owner['name'].startswith(app+'-'):
        raise RuntimeError('Application fault requires the expected ReplicaSet')
    return owner


def recovered_pods(pods, removed_uid, owner_uid, expected):
    if expected < 1 or any(p['metadata']['uid']==removed_uid for p in pods):
        return False
    return len([p for p in ready_pods(pods) if any(o.get('controller') and o.get('uid')==owner_uid
               for o in p['metadata'].get('ownerReferences',[]))]) >= expected


def delete_selected_pod(context, namespace, pod, run=subprocess.run):
    name, uid = pod['metadata']['name'], pod['metadata']['uid']
    if not re.fullmatch(r'[a-z0-9][-a-z0-9.]*', name) or not uid:
        raise ValueError('Invalid selected Pod identity')
    options = {'apiVersion':'v1','kind':'DeleteOptions','preconditions':{'uid':uid}}
    # Normal graceful deletion, UID-conditional at the server; no --force/PVC delete.
    return run(['kubectl','--context',context,'--request-timeout=15s','delete','--raw',
                '/api/v1/namespaces/'+namespace+'/pods/'+name,'-f','-'],
               input=json.dumps(options),text=True,check=True,capture_output=True,timeout=30)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--name', choices=TARGETS, required=True)
    parser.add_argument('--context', required=True)
    parser.add_argument('--seconds', type=int)
    parser.add_argument('--execute', action='store_true')
    parser.add_argument('--approved-context')
    parser.add_argument('--output', type=Path)
    parser.add_argument('--journal', type=Path)
    parser.add_argument('--preflight', action='store_true')
    args = parser.parse_args()
    args.seconds = args.seconds if args.seconds is not None else 90 if args.name == 'C5' else 30
    if not 1 <= args.seconds <= 120:
        parser.error('Duration must be between 1 and 120 seconds')
    if args.name == 'C5' and args.seconds < 90:
        parser.error('C5 needs 90..120 seconds to observe node detection plus the 30-second toleration')
    ns, app, mode = TARGETS[args.name]
    print(json.dumps({'experiment': args.name, 'context': args.context, 'namespace': ns,
                      'target': app, 'mode': mode, 'seconds': args.seconds, 'execute': args.execute,
                      'fault_kind':{'pod':'graceful-pod-replacement','node':'worker-container-stop',
                                    'scale':'temporary-replica-zero','git':'isolated-git-mechanism'}[mode]}))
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

    if mode == 'scale':
        resources = kube('api-resources', '--api-group=argoproj.io', '-o', 'name').splitlines()
        if 'applications.argoproj.io' in resources:
            apps = json.loads(kube('get', 'applications.argoproj.io', '-A', '-o', 'json'))
            if any(a.get('spec', {}).get('syncPolicy', {}).get('automated') is not None
                   and a['spec']['syncPolicy']['automated'].get('enabled', True)
                   for a in apps.get('items', [])):
                raise RuntimeError('Review Git reconciliation before changing replicas')
    if mode == 'node':
        node = json.loads(kube('get', 'node', app, '-o', 'json'))
        if 'node-role.kubernetes.io/control-plane' in node['metadata'].get('labels', {}):
            raise RuntimeError('Control-plane disruption forbidden')
        if (node.get('spec',{}).get('unschedulable') or node.get('spec',{}).get('taints')
                or not any(c.get('type')=='Ready' and c.get('status')=='True'
                           for c in node.get('status',{}).get('conditions',[]))):
            raise RuntimeError('Node fault requires a healthy untainted worker baseline')
        all_pods = json.loads(kube('get', 'pods', '-A', '-o', 'json'))
        node_data_guard(all_pods['items'], app)
        container = json.loads(subprocess.check_output(['docker','inspect',app],text=True))[0]
        if (container['Config']['Labels'].get('io.x-k8s.kind.cluster') != 'fintech'
                or container['State'].get('Running') is not True):
            raise RuntimeError('Expected running kind-fintech worker container')
        recovery['node_uid'] = node['metadata']['uid']
        if args.preflight:
            print('Node preconditions passed; no changes made')
            return
        recovery['recovery_command'] = ['docker', 'start', app]
        record('prepared')
        try:
            record('injecting')
            subprocess.run(['docker', 'stop', '--timeout', '10', app], check=True, timeout=30)
            time.sleep(args.seconds)
            during = json.loads(kube('get','node',app,'-o','json'))
            recovery['node_during_fault'] = {'uid':during['metadata']['uid'],
                'conditions':during.get('status',{}).get('conditions',[]),
                'taints':[{k:t[k] for k in ('key','effect','timeAdded') if k in t}
                          for t in during.get('spec',{}).get('taints',[])]}
            record('node-fault-observation-collected')
            if not any(t.get('effect')=='NoExecute' and t.get('key') in
                       ('node.kubernetes.io/not-ready','node.kubernetes.io/unreachable')
                       for t in during.get('spec',{}).get('taints',[])):
                raise RuntimeError('Node failure did not reach NoExecute detection; not a validated eviction test')
        finally:
            record('recovering')
            subprocess.run(['docker', 'start', app], check=True, timeout=60)
            kube('wait','--for=condition=Ready','node/'+app,'--timeout=120s')
            if json.loads(kube('get','node',app,'-o','json'))['metadata']['uid'] != recovery['node_uid']:
                raise RuntimeError('Node identity changed during recovery')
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
        recovery['deployment_uid'] = obj['metadata']['uid']
        recovery['recovery_command'] = base + ['-n', ns, 'scale', 'deployment/' + app, '--replicas=' + str(replicas),
                                              '--current-replicas=0','--resource-version=READ_AFTER_UID_CHECK']
        record('prepared')
        try:
            record('injecting')
            kube('-n', ns, 'scale', 'deployment/' + app, '--replicas=0', '--current-replicas='+str(replicas),
                 '--resource-version='+obj['metadata']['resourceVersion'])
            time.sleep(args.seconds)
        finally:
            record('recovering')
            current = json.loads(kube('-n',ns,'get','deployment',app,'-o','json'))
            if current['metadata']['uid'] != recovery['deployment_uid']:
                raise RuntimeError('Deployment replaced; refuse to overwrite unrelated work')
            kube('-n', ns, 'scale', 'deployment/' + app, '--replicas=' + str(replicas),
                 '--current-replicas=0', '--resource-version='+current['metadata']['resourceVersion'])
            kube('-n', ns, 'rollout', 'status', 'deployment/' + app, '--timeout=45s')
            record('recovered')
    else:
        pods = ready_pods(json.loads(kube('-n', ns, 'get', 'pods', '-l', 'app=' + app, '-o', 'json'))['items'])
        if not pods:
            raise RuntimeError('No Ready pod found')
        selected = pods[0]
        recovery['controller'] = controlled_pod(selected,app,ns)
        recovery['pod_uid'] = selected['metadata']['uid']
        claims = []
        for volume in selected['spec'].get('volumes', []):
            if volume.get('persistentVolumeClaim'):
                claim = json.loads(kube('-n',ns,'get','pvc',volume['persistentVolumeClaim']['claimName'],'-o','json'))
                if claim.get('status', {}).get('phase') != 'Bound':
                    raise RuntimeError('Data claim is not Bound before the fault')
                claims.append({'name':claim['metadata']['name'],'uid':claim['metadata']['uid'],
                               'volume':claim['spec']['volumeName']})
        if ns == 'data' and not claims:
            raise RuntimeError('Persistent data fault requires verified existing claims')
        recovery['claims'] = claims
        if args.preflight:
            print('Pod preconditions passed; no changes made')
            return
        recovery['controller_recovery_required'] = True
        record('prepared')
        delete_selected_pod(args.context, ns, selected)
        record('controller-recovery-pending')
        deadline = time.monotonic()+180
        while time.monotonic() < deadline:
            current = json.loads(kube('-n',ns,'get','pods','-l','app='+app,'-o','json'))['items']
            owner=json.loads(kube('-n',ns,'get',recovery['controller']['kind'].lower(),recovery['controller']['name'],'-o','json'))
            if owner['metadata']['uid'] != recovery['controller']['uid']:
                raise RuntimeError('Recovery controller replaced; reject unrelated rollout evidence')
            if recovered_pods(current,recovery['pod_uid'],recovery['controller']['uid'],owner['spec'].get('replicas',1)):
                break
            time.sleep(2)
        else:
            raise TimeoutError('Controller recovery not observed')
        for before in claims:
            claim=json.loads(kube('-n',ns,'get','pvc',before['name'],'-o','json'))
            if (claim['metadata']['uid'] != before['uid'] or claim['spec']['volumeName'] != before['volume']
                    or claim.get('status',{}).get('phase') != 'Bound'):
                raise RuntimeError('PVC identity/binding changed during recovery')
        record('controller-recovered-same-pvcs')


if __name__ == '__main__':
    main()
