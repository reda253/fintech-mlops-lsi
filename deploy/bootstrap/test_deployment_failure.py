import copy
import unittest
from deployment_failure import failed_revision


class FailureDetectionTests(unittest.TestCase):
    def setUp(self):
        self.sha = 'a' * 40
        self.app = {'status': {'sync': {'status': 'Synced', 'revision': self.sha},
                               'operationState': {'phase': 'Succeeded', 'syncResult': {'revision': self.sha}}}}
        self.deploy = {'metadata': {'generation': 2}, 'spec': {'replicas': 1},
                       'status': {'observedGeneration': 2, 'conditions': [
                           {'type': 'Progressing', 'status': 'False', 'reason': 'ProgressDeadlineExceeded'}]}}

    def test_deadline_failure_does_not_need_postsync(self):
        self.assertEqual(self.sha, failed_revision(self.app, [self.deploy]))

    def test_failed_postsync_operation_is_detected(self):
        self.app['status']['operationState']['phase'] = 'Failed'
        self.assertEqual(self.sha, failed_revision(self.app, []))

    def test_previous_attempt_cannot_revert_a_new_revision(self):
        self.app['status']['operationState']['syncResult']['revision'] = 'b' * 40
        self.assertIsNone(failed_revision(self.app, [self.deploy]))

    def test_unobserved_generation_is_not_a_failure(self):
        self.deploy['status']['observedGeneration'] = 1
        self.assertIsNone(failed_revision(self.app, [self.deploy]))

    def test_zero_replicas_or_healthy_rollout_is_not_a_failure(self):
        zero = copy.deepcopy(self.deploy)
        zero['spec']['replicas'] = 0
        self.assertIsNone(failed_revision(self.app, [zero]))
        self.deploy['status']['conditions'] = []
        self.assertIsNone(failed_revision(self.app, [self.deploy]))
