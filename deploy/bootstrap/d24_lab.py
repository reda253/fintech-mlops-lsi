"""Opt-in real Argo/Git rollback experiment, confined to the existing GitOps lab.

Creates uniquely named fixtures and preserves them for inspection. No GitHub
write, shared kubecontext, cluster restart, PVC or resource deletion is used.
"""
import argparse
import copy
from datetime import datetime, timezone
import json
from pathlib import Path
import shutil
import subprocess
import sys
import time
from uuid import uuid4

from deployment_failure import failed_revision

ROOT = Path(__file__).resolve().parents[2]
NODE = 'fintech-gitops-lab-control-plane'


def command(args, data=None, cwd=None):
    return subprocess.check_output(args, input=data, cwd=cwd, text=True, timeout=90).strip()


def kube(*args, obj=None):
    return command(['docker', 'exec', '-i', NODE, 'kubectl', '--kubeconfig',
                    '/etc/kubernetes/admin.conf', *args], None if obj is None else json.dumps(obj))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--execute', action='store_true')
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--fault', choices=['readiness', 'postsync'], default='readiness')
    args = parser.parse_args()
    if not args.execute:
        print('Plan: unique lab namespace/project/application, local Git remote, readiness failure and guarded revert')
        return
    out = args.output.resolve()
    out.mkdir(parents=True, exist_ok=False)
    suffix = uuid4().hex[:8]
    name = 'p4-d24-' + suffix
    report = {'started': datetime.now(timezone.utc).isoformat(), 'lab_node': NODE,
              'namespace': name, 'container': name + '-git', 'fault': args.fault,
              'result': 'running', 'events': []}
    def record(event, **values):
        report['events'].append({'event': event, 'utc': datetime.now(timezone.utc).isoformat(), **values})
        (out / 'report.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
        print(event, flush=True)
    def git(*params):
        return command(['git', '-C', str(out / 'work'), *params])
    try:
        pilot = json.loads(kube('-n', 'fintech-gitops-pilot', 'get', 'deploy', 'pilot-frontend', '-o', 'json'))
        command(['git', 'init', '--bare', str(out / 'remote.git')])
        command(['git', 'init', '-b', 'main', str(out / 'work')])
        git('config', 'user.name', 'P4 isolated lab')
        git('config', 'user.email', 'p4-lab@example.invalid')
        git('config', 'core.autocrlf', 'false')
        workload = out / 'work/deploy/workload'
        workload.mkdir(parents=True)
        spec = copy.deepcopy(pilot['spec'])
        spec.update(replicas=1, minReadySeconds=0, progressDeadlineSeconds=30,
                    strategy={'type': 'RollingUpdate', 'rollingUpdate': {'maxSurge': 1, 'maxUnavailable': 0}})
        spec['selector'] = {'matchLabels': {'app': name}}
        spec['template']['metadata'] = {'labels': {'app': name}}
        app = spec['template']['spec']['containers'][0]
        app['name'] = 'app'
        app['resources'] = {'requests': {'cpu': '25m', 'memory': '32Mi'},
                            'limits': {'cpu': '200m', 'memory': '128Mi'}}
        app['readinessProbe'] = {'httpGet': {'path': '/healthz', 'port': 8080},
                                 'periodSeconds': 2, 'timeoutSeconds': 1, 'failureThreshold': 1}
        objects = [
            {'apiVersion': 'apps/v1', 'kind': 'Deployment', 'metadata': {'name': name}, 'spec': spec},
            {'apiVersion': 'v1', 'kind': 'Service', 'metadata': {'name': name},
             'spec': {'selector': {'app': name}, 'ports': [{'port': 8080, 'targetPort': 8080}]}}
        ]
        # Actual PostSync hook verifies the lab application's HTTP health.
        hook_spec = copy.deepcopy(spec['template']['spec'])
        hook_spec['restartPolicy'] = 'Never'
        hook_spec['containers'][0] = {
            'name': 'verify', 'image': app['image'], 'command': ['/bin/sh', '-c',
                'wget -q -O- http://' + name + ':8080/healthz | grep -q UP'],
            'resources': {'requests': {'cpu': '10m', 'memory': '8Mi'},
                          'limits': {'cpu': '100m', 'memory': '32Mi'}},
            'securityContext': {'allowPrivilegeEscalation': False, 'capabilities': {'drop': ['ALL']}}}
        objects.append({'apiVersion': 'batch/v1', 'kind': 'Job',
                        'metadata': {'name': name + '-check', 'annotations': {
                            'argocd.argoproj.io/hook': 'PostSync',
                            'argocd.argoproj.io/hook-delete-policy': 'BeforeHookCreation'}},
                        'spec': {'backoffLimit': 0, 'activeDeadlineSeconds': 40,
                                 'template': {'spec': hook_spec}}})
        (workload / 'objects.json').write_text(json.dumps({'apiVersion': 'v1', 'kind': 'List', 'items': objects}))
        (workload / 'kustomization.yaml').write_text('resources:\n  - objects.json\n')
        promotion = out / 'work/deploy/overlays/team-release/kustomization.yaml'
        promotion.parent.mkdir(parents=True)
        promotion.write_text('resources:\n  - ../../workload\n')
        git('add', '.')
        git('commit', '-qm', 'initial isolated workload')
        git('remote', 'add', 'origin', str(out / 'remote.git'))
        git('push', '-u', 'origin', 'main')
        command(['git', '--git-dir', str(out / 'remote.git'), 'update-server-info'])
        shutil.copyfile(ROOT / 'deploy/bootstrap/local_git_http.py', out / 'git_http.py')
        command(['docker', 'run', '-d', '--name', name + '-git', '--network', 'kind',
                 '--memory', '64m', '--cpus', '0.25', '--read-only', '--cap-drop', 'ALL',
                 '--security-opt', 'no-new-privileges', '--mount',
                 'type=bind,source=' + str(out) + ',target=/git,readonly', '--entrypoint', 'python',
                 'fintech-ml-pipeline:mlflow-318-test-runner', '/git/git_http.py'])
        networks = json.loads(command(['docker', 'inspect', name + '-git', '--format', '{{json .NetworkSettings.Networks}}']))
        url = 'http://' + networks['kind']['IPAddress'] + ':8000/remote.git'
        kube('create', '-f', '-', obj={'apiVersion': 'v1', 'kind': 'Namespace', 'metadata': {'name': name}})
        kube('create', '-f', '-', obj={'apiVersion': 'argoproj.io/v1alpha1', 'kind': 'AppProject',
             'metadata': {'name': name, 'namespace': 'argocd'}, 'spec': {'sourceRepos': [url],
             'destinations': [{'server': 'https://kubernetes.default.svc', 'namespace': name}],
             'clusterResourceWhitelist': [], 'namespaceResourceWhitelist': [
                 {'group': 'apps', 'kind': 'Deployment'}, {'group': '', 'kind': 'Service'}, {'group': 'batch', 'kind': 'Job'}]}})
        kube('create', '-f', '-', obj={'apiVersion': 'argoproj.io/v1alpha1', 'kind': 'Application',
             'metadata': {'name': name, 'namespace': 'argocd'}, 'spec': {'project': name,
             'source': {'repoURL': url, 'targetRevision': 'main', 'path': 'deploy/overlays/team-release'},
             'destination': {'server': 'https://kubernetes.default.svc', 'namespace': name},
             'syncPolicy': {'automated': {'prune': False, 'selfHeal': True},
                            'retry': {'limit': 2, 'refresh': True,
                                      'backoff': {'duration': '5s', 'factor': 2, 'maxDuration': '20s'}}}}})
        def snapshot():
            return json.loads(kube('-n', 'argocd', 'get', 'application', name, '-o', 'json'))
        def wait_healthy(revision):
            deadline = time.monotonic() + 300
            while time.monotonic() < deadline:
                obj = snapshot()
                status = obj.get('status', {})
                if (status.get('sync', {}).get('revision') == revision
                        and status.get('sync', {}).get('status') == 'Synced'
                        and status.get('health', {}).get('status') == 'Healthy'
                        and status.get('operationState', {}).get('phase') == 'Succeeded'):
                    return
                if status.get('operationState', {}).get('phase') in ('Failed', 'Error'):
                    (out / 'failed-application.json').write_text(json.dumps(obj, indent=2))
                    raise RuntimeError('Lab sync failed; inspect saved application status')
                time.sleep(5)
            raise TimeoutError('Lab did not reach Synced/Healthy with successful PostSync')
        wait_healthy(git('rev-parse', 'HEAD'))
        record('baseline-synced-healthy-postsync-passed')
        target = {'kind': 'Deployment', 'name': name} if args.fault == 'readiness' else {'kind': 'Job', 'name': name + '-check'}
        operation = ({'op': 'replace', 'path': '/spec/template/spec/containers/0/readinessProbe/httpGet/port', 'value': 9}
                     if args.fault == 'readiness' else {'op': 'replace', 'path': '/spec/template/spec/containers/0/command',
                                                        'value': ['/bin/sh', '-c', 'exit 1']})
        patches = [{'target': target, 'patch': json.dumps([operation])}]
        if args.fault == 'postsync':
            # Argo ignores hook-only diffs for autosync. A real promotion must
            # also change an ordinary workload, as an image promotion does.
            patches.append({'target': {'kind': 'Deployment', 'name': name}, 'patch': json.dumps([
                {'op': 'add', 'path': '/spec/template/metadata/annotations',
                 'value': {'p4-validation-revision': 'post-sync-failure'}}])})
        promotion.write_text(json.dumps({'resources': ['../../workload'], 'patches': patches}))
        git('add', '.')
        git('commit', '-qm', 'deploy: promote isolated faulty ' + args.fault, '-m', 'Rollback-Compatibility: approved')
        git('push', 'origin', 'main')
        bad = git('rev-parse', 'HEAD')
        command(['git', '--git-dir', str(out / 'remote.git'), 'update-server-info'])
        kube('-n', 'argocd', 'annotate', 'application', name, 'argocd.argoproj.io/refresh=hard', '--overwrite')
        record('faulty-promotion-pushed-to-local-remote', revision=bad)
        deadline = time.monotonic() + 300
        while time.monotonic() < deadline:
            obj = snapshot()
            dep = json.loads(kube('-n', name, 'get', 'deployment', name, '-o', 'json'))
            if failed_revision(obj, [dep]) == bad:
                (out / 'failure-application.json').write_text(json.dumps(obj, indent=2))
                (out / 'failure-deployment.json').write_text(json.dumps(dep, indent=2))
                break
            time.sleep(5)
        else:
            raise TimeoutError('Real rollout failure was not detected')
        record('failure-detected-before-postsync' if args.fault == 'readiness' else 'postsync-failure-detected', revision=bad)
        git('fetch', 'origin')
        command([sys.executable, str(ROOT / 'deploy/bootstrap/git_rollback.py'), '--commit', bad, '--execute', '--sandbox'], cwd=out / 'work')
        restored = git('rev-parse', 'HEAD')
        # Simulate the maintainer-approved merge only in this isolated bare remote.
        # The production CLI never updates main; protected GitHub approval is not simulated as proven.
        git('switch', 'main')
        git('merge', '--ff-only', 'rollback/deployment-' + bad)
        git('push', 'origin', 'main')
        command(['git', '--git-dir', str(out / 'remote.git'), 'update-server-info'])
        kube('-n', 'argocd', 'annotate', 'application', name, 'argocd.argoproj.io/refresh=hard', '--overwrite')
        record('sandbox-maintainer-approval-simulated-revert-merged', revision=restored)
        wait_healthy(restored)
        record('automatic-reconciliation-healthy-postsync-passed', revision=restored)
        report['result'] = 'passed'
        record('complete-local-mechanism', limitation='GitHub dispatch and seven real business E2E cases not executed')
    except Exception as error:
        report['result'] = 'failed'
        record('failure', error_type=type(error).__name__)
        raise


if __name__ == '__main__':
    main()
