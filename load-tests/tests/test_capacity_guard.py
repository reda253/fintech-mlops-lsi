from copy import deepcopy
import hashlib
import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
spec = importlib.util.spec_from_file_location('capacity_guard', Path(__file__).resolve().parents[1]/'capacity_guard.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class CapacityGuardTests(unittest.TestCase):
    def setUp(self):
        self.deployments = {'fintech': [], 'ml': []}
        self.hpas = {'fintech': [], 'ml': []}
        for (ns, name), replicas in module.counts('capacity-min').items():
            self.deployments[ns].append({'metadata': {'name': name, 'uid': name, 'generation': 2},
                'spec': {'replicas': replicas, 'template': {'spec': {'containers': [
                    {'image': 'ghcr.io/reda253/fintech-mlops-lsi/'+name+'@sha256:'+'a'*64}]}}},
                'status': dict.fromkeys(('replicas','updatedReplicas','availableReplicas','readyReplicas'), replicas) | {'observedGeneration': 2}})
            self.hpas[ns].append({'metadata': {'name': name, 'uid': name+'-hpa'},
                'spec': {'scaleTargetRef': {'name': name}, 'minReplicas': replicas, 'maxReplicas': replicas}})
        self.model = 'models:/fraud-detector/1'

    def read(self, context, ns, kind, name=None):
        if kind == 'deployments': return {'items': self.deployments[ns]}
        if kind == 'hpa': return {'items': self.hpas[ns]}
        if kind == 'configmap': return {'data': {'MODEL_URI': self.model, 'MODEL_MODE': 'real'}}
        return {'metadata': {'uid': 'cluster-fixture'}}

    def capture(self):
        return module.capture('kind-fintech','capacity-min',10,self.read)

    def test_fixed_ready_state_captures_all_nine_apps_without_mutation(self):
        result = self.capture()
        self.assertEqual(len(result['deployments']),9)
        self.assertEqual(result['model_uri'],self.model)

    def test_live_autoscaling_is_rejected(self):
        self.hpas['fintech'][0]['spec']['maxReplicas'] += 1
        with self.assertRaisesRegex(ValueError,'HPA'): self.capture()

    def test_incomplete_rollout_or_mutable_image_is_rejected(self):
        original = deepcopy(self.deployments)
        for field in ('readyReplicas','updatedReplicas','observedGeneration'):
            self.deployments = deepcopy(original)
            self.deployments['fintech'][0]['status'][field] = 0
            with self.assertRaises(ValueError): self.capture()
        self.deployments = deepcopy(original)
        self.deployments['fintech'][0]['spec']['template']['spec']['containers'][0]['image']='fixture:latest'
        with self.assertRaises(ValueError): self.capture()

    def test_alias_and_unbounded_load_are_rejected(self):
        self.model='models:/fraud-detector@champion'
        with self.assertRaises(ValueError): self.capture()
        for steps in (0,51,True):
            with self.assertRaises(ValueError): module.capture('kind-fintech','capacity-min',steps,self.read)

    def test_snapshot_hash_and_configuration_are_both_required(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/'snapshot.json'; live=self.capture()
            path.write_text(json.dumps(live)); digest=hashlib.sha256(path.read_bytes()).hexdigest()
            module.verify(path,digest,live)
            with self.assertRaises(ValueError): module.verify(path,'b'*64,live)
            changed=deepcopy(live); changed['deployments'][0]['uid']='replacement'
            with self.assertRaises(ValueError): module.verify(path,digest,changed)

    def test_mid_run_drift_aborts_before_recording_success(self):
        process=Mock(); process.poll.return_value=None
        check=Mock(side_effect=ValueError('changed'))
        with self.assertRaises(ValueError): module.wait_stable(process,check,100,sleep=Mock())

    def test_timeout_does_not_reclassify_a_run_as_complete(self):
        process=Mock(); process.poll.return_value=None
        with self.assertRaises(TimeoutError):
            module.wait_stable(process,Mock(),10,clock=Mock(side_effect=[0,11]),sleep=Mock())

    def test_failed_k6_code_is_preserved_and_final_state_checked(self):
        process=Mock(returncode=99); process.poll.side_effect=[None,99]
        check,sleep=Mock(),Mock()
        self.assertEqual(module.wait_stable(process,check,100,sleep=sleep),99)
        self.assertEqual(check.call_count,2)
        sleep.assert_called_once_with(5)

    def test_campaign_identity_allows_hpa_replica_changes_but_not_resource_changes(self):
        before=module.workload_identity('kind-fintech',self.read)
        self.deployments['fintech'][0]['spec']['replicas']+=1
        self.assertEqual(before,module.workload_identity('kind-fintech',self.read))
        self.deployments['fintech'][0]['spec']['template']['spec']['containers'][0]['resources']={'limits':{'cpu':'2'}}
        self.assertNotEqual(before,module.workload_identity('kind-fintech',self.read))
