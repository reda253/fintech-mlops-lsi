"""Render a disposable copy to prove configuration changes alter the pod template."""
from pathlib import Path
import json
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


@unittest.skipUnless(shutil.which('kubectl'), 'kubectl required to render Kustomize')
class ConfigRolloutTests(unittest.TestCase):
    def test_every_existing_config_key_is_in_the_rollout_template(self):
        config = (ROOT / 'deploy/k8s/ml-service/configmap.yaml').read_text()
        keys = set(re.findall(r'^  ([A-Z_]+):', config, re.MULTILINE))
        overlay = json.loads((ROOT / 'deploy/overlays/ml-ha/kustomization.yaml').read_text())
        sources = {r['source']['fieldPath'].removeprefix('data.') for r in overlay['replacements']}
        self.assertEqual(keys, sources)
        pod = json.loads((ROOT / 'deploy/overlays/ml-ha/deployment.json').read_text())['spec']['template']['spec']
        self.assertTrue(pod['securityContext']['runAsNonRoot'])
        self.assertTrue(all(c['securityContext']['runAsUser'] > 0 for c in pod['initContainers']))

    def test_exact_model_version_changes_template_without_alias(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for relative in ('deploy/k8s/ml-service', 'deploy/overlays/ml-ha'):
                shutil.copytree(ROOT / relative, root / relative)
            def render():
                return subprocess.check_output(['kubectl', 'kustomize', str(root / 'deploy/overlays/ml-ha')], text=True)
            config = root / 'deploy/k8s/ml-service/configmap.yaml'
            source = config.read_text()
            version = re.search(r'MODEL_URI: "models:/fraud-detector/(\d+)"', source).group(1)
            next_version = str(int(version) + 1)
            before = render()
            self.assertIn('model-uri: models:/fraud-detector/' + version, before)
            config.write_text(source.replace('models:/fraud-detector/' + version,
                                            'models:/fraud-detector/' + next_version))
            after = render()
            self.assertIn('model-uri: models:/fraud-detector/' + next_version, after)
            self.assertNotEqual(before, after)
            self.assertNotIn('@champion', after)
