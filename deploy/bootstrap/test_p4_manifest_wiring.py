import json
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]


def read(name):
    return json.loads((ROOT / name).read_text())


class ManifestWiringTests(unittest.TestCase):
    def test_postsync_and_watcher_use_the_built_runtime(self):
        hook = read('deploy/gitops/validation/postsync.json')
        self.assertEqual('PostSync', hook['metadata']['annotations']['argocd.argoproj.io/hook'])
        watcher = next(x for x in read('deploy/gitops/validation/control/watcher.json')['items']
                       if x['kind'] == 'CronJob')
        container = watcher['spec']['jobTemplate']['spec']['template']['spec']['containers'][0]
        self.assertEqual(['python', 'failure_watch.py'], container['command'])
        dockerfile = (ROOT / 'deploy/images/validation/Dockerfile').read_text()
        for script in ['postsync_e2e.py', 'failure_watch.py', 'deployment_failure.py']:
            self.assertIn('deploy/bootstrap/' + script, dockerfile)
        self.assertTrue(watcher['spec']['suspend'])  # No unapproved remote dispatch by default.

    def test_model_version_matches_d20(self):
        config = (ROOT / 'deploy/k8s/ml-service/configmap.yaml').read_text()
        version = re.search(r'MODEL_URI: "models:/fraud-detector/(\d+)"', config).group(1)
        hook = read('deploy/gitops/validation/postsync.json')
        env = hook['spec']['template']['spec']['containers'][0]['env']
        self.assertEqual(version, next(x['value'] for x in env if x['name'] == 'E2E_MODEL_VERSION'))

    def test_hpa_reconciliation_and_retry_refresh_are_configured(self):
        root = read('deploy/gitops/root/children/kustomization.yaml')
        operations = json.loads(root['patches'][0]['patch'])
        by_path = {x['path']: x['value'] for x in operations}
        self.assertEqual('deploy/overlays/team-cd', by_path['/spec/source/path'])
        self.assertTrue(by_path['/spec/syncPolicy/retry']['refresh'])
        self.assertEqual('RespectIgnoreDifferences=true', by_path['/spec/syncPolicy/syncOptions/-'])
        self.assertEqual(6, len(by_path['/spec/ignoreDifferences']))

    def test_watcher_has_no_secret_read_or_wildcard_permissions(self):
        items = read('deploy/gitops/validation/control/watcher.json')['items']
        for role in (x for x in items if x['kind'] == 'Role'):
            for rule in role['rules']:
                self.assertNotIn('secrets', rule['resources'])
                self.assertNotIn('*', rule['verbs'])
                self.assertTrue(rule['resourceNames'])
        actions = (ROOT / '.github/workflows/rollback.yml').read_text()
        self.assertIn('types: [deployment-failed]', actions)
        self.assertIn('git_rollback.py --commit "$FAILED_COMMIT" --execute', actions)

    def test_promoted_release_is_consumed_by_cd_without_rolling_back_ha(self):
        from git_rollback import TARGET
        self.assertEqual('deploy/overlays/team-release/kustomization.yaml', TARGET)
        cd = (ROOT / 'deploy/overlays/team-cd/kustomization.yaml').read_text()
        ha = read('deploy/overlays/ha/kustomization.yaml')
        self.assertIn('../ha', cd)
        self.assertIn('../team-release', ha['resources'])
        # Promotion/revert changes the leaf release, keeping HA/E2E policies intact.

    def test_optional_monitoring_uses_p5_values_and_remains_manual(self):
        app = read('deploy/gitops/monitoring/bootstrap/application.json')
        chart, values = app['spec']['sources']
        self.assertEqual('94.5.0', chart['targetRevision'])
        self.assertEqual(['$values/monitoring/k8s/kube-prometheus-stack-values.yaml',
                          '$values/deploy/monitoring/light-values.yaml'], chart['helm']['valueFiles'])
        self.assertEqual('values', values['ref'])
        self.assertNotIn('automated', app['spec']['syncPolicy'])
        root = read('deploy/gitops/root/children/kustomization.yaml')
        self.assertFalse(any('monitoring' in p for p in root['resources']))

    def test_environment_preflight_precedes_protected_job(self):
        workflow = (ROOT / '.github/workflows/rollback.yml').read_text()
        activation = workflow.split('  activation:\n', 1)[1].split('  rollback:\n', 1)[0]
        protected = workflow.split('  rollback:\n', 1)[1]
        self.assertNotIn('    environment:', activation)
        self.assertIn('    needs: activation\n', protected)
        self.assertIn('    environment: team-rollback\n', protected)
