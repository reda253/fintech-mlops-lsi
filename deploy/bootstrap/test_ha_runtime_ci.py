from datetime import datetime, timezone
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from ha_runtime_ci import eviction_delay, fixture, guard, pod_probe
from ha_validation import policy


class RuntimeSafetyTests(unittest.TestCase):
    def test_ipv4_probe_checks_absolute_service_dns_and_the_actual_pod(self):
        script = pod_probe('192.168.30.71')
        self.assertIn('nslookup -type=A server.p4-ha-ci.svc.cluster.local.', script)
        self.assertIn('http://192.168.30.71:8080/healthz', script)
        self.assertIn('P4_NETWORK:DNS_ERROR', script)
        with self.assertRaises(ValueError):
            pod_probe('192.168.30.71; echo unsafe')

    def test_real_execution_refuses_the_windows_operator_environment(self):
        result = subprocess.run([sys.executable, '-B', str(Path(__file__).with_name('ha_runtime_ci.py')),
                                 '--execute', '--output', 'not-created'],
                                env=dict(os.environ, GITHUB_ACTIONS='false'), capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('isolated repository CI runner', result.stderr)

    def test_private_kubeconfig_cannot_escape_runner_directory(self):
        with tempfile.TemporaryDirectory() as folder:
            env = {'GITHUB_ACTIONS': 'true', 'GITHUB_REPOSITORY': 'reda253/fintech-mlops-lsi',
                   'RUNNER_TEMP': folder, 'KUBECONFIG': str(Path(folder)/'private-config')}
            guard(env, 'linux')
            env['KUBECONFIG'] = str(Path(folder).parent/'shared-config')
            with self.assertRaises(ValueError):
                guard(env, 'linux')

    def test_fixture_uses_real_overlay_and_never_pulls_an_unreviewed_registry_tag(self):
        objects, network = fixture('172.18.0.0/16')
        deployment = next(o for o in objects if o['kind'] == 'Deployment')
        policy(deployment)
        for obj in objects:
            spec = obj.get('spec', {}).get('template', {}).get('spec') if obj['kind'] == 'Deployment' else obj.get('spec')
            if spec and 'containers' in spec:
                self.assertTrue(all(c['imagePullPolicy'] == 'Never' for c in spec['containers']))
        self.assertEqual(network['spec']['ingress'][0]['from'][0]['podSelector']['matchLabels']['app'], 'authorized')

    def test_observer_allowlist_cannot_silently_include_every_pod(self):
        for cidr in ('0.0.0.0/0', '192.168.0.0/16'):
            with self.assertRaises(ValueError):
                fixture(cidr)

    def test_future_graceful_deletion_timestamp_cannot_fake_a_30_second_toleration(self):
        stamp = datetime(2026, 12, 16, tzinfo=timezone.utc).isoformat()
        taint = {'timeAdded': stamp}
        pod = {'metadata': {'deletionTimestamp': '2026-12-16T00:00:40Z', 'deletionGracePeriodSeconds': 30}}
        self.assertEqual(eviction_delay(pod, taint), 10)
        pod['metadata']['deletionTimestamp'] = '2026-12-16T00:01:00Z'
        self.assertEqual(eviction_delay(pod, taint), 30)
        pod['metadata'].pop('deletionTimestamp')
        self.assertIsNone(eviction_delay(pod, taint))
