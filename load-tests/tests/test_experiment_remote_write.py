import importlib.util
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
spec = importlib.util.spec_from_file_location('coordinator', Path(__file__).resolve().parents[1] / 'run_experiment.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class RemoteWriteTests(unittest.TestCase):
    def setUp(self):
        self.origin = 'https://prometheus.fixture.invalid'
        self.env = {'K6_PROMETHEUS_RW_USERNAME': 'fixture',
                    'K6_PROMETHEUS_RW_PASSWORD': 'not-a-real-password',
                    'K6_PROMETHEUS_RW_INSECURE_SKIP_TLS_VERIFY': 'true'}

    def test_scoped_credentials_stay_in_environment_and_tls_is_enforced(self):
        result = module.remote_write_environment(self.origin + '/api/v1/write', self.origin, self.env)
        self.assertEqual('false', result['K6_PROMETHEUS_RW_INSECURE_SKIP_TLS_VERIFY'])
        self.assertEqual('false', result['K6_INSECURE_SKIP_TLS_VERIFY'])
        self.assertEqual('p(95),p(99),min,max', result['K6_PROMETHEUS_RW_TREND_STATS'])
        self.assertEqual('true', self.env['K6_PROMETHEUS_RW_INSECURE_SKIP_TLS_VERIFY'])

    def test_untrusted_origin_credentials_or_wrong_endpoint_are_rejected(self):
        for endpoint in ['http://prometheus.fixture.invalid/api/v1/write',
                         'https://other.fixture.invalid/api/v1/write',
                         'https://user:password@prometheus.fixture.invalid/api/v1/write',
                         self.origin + '/api/v1/write?token=placeholder', self.origin + '/wrong']:
            with self.subTest(endpoint=endpoint), self.assertRaises(ValueError):
                module.remote_write_environment(endpoint, self.origin, self.env)

    def test_authentication_is_mandatory(self):
        with self.assertRaises(ValueError):
            module.remote_write_environment(self.origin + '/api/v1/write', self.origin, {})
        with self.assertRaises(ValueError):
            module.remote_write_environment(self.origin + '/api/v1/write', self.origin + '/prefix', self.env)
