import json
import unittest

from controller_scan_summary import summary


class ScanSummaryTests(unittest.TestCase):
    def test_secret_matches_and_image_environment_are_never_exported(self):
        data = {'Metadata': {'ImageID': 'sha256:fixture', 'Env': ['SECRET=synthetic']},
                'Results': [{'Secrets': [{'Match': 'synthetic-private-fixture'}],
                             'Vulnerabilities': [{'VulnerabilityID': 'CVE-fixture', 'Severity': 'HIGH',
                                                  'Description': 'synthetic-private-fixture'}]}]}
        result = summary(data)
        self.assertEqual(result['secret_findings'], 1)
        self.assertEqual(result['vulnerabilities'][0]['id'], 'CVE-fixture')
        self.assertNotIn('synthetic', json.dumps(result))

    def test_empty_report_does_not_invent_identity_or_timestamp(self):
        result = summary({})
        self.assertIsNone(result['created_at'])
        self.assertIsNone(result['image_config_id'])
