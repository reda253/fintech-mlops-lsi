import subprocess
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

import network_lab
from network_lab import probe, enforcement


class NetworkEvidenceTests(unittest.TestCase):
    def test_transport_errors_cannot_count_as_policy_denial(self):
        read=Mock(side_effect=subprocess.CalledProcessError(1,['fixture']))
        with self.assertRaises(subprocess.CalledProcessError): probe('fixture','client',read)

    def test_dns_or_http_failure_is_inconclusive(self):
        for marker in ('DNS_ERROR','HTTP_ERROR','CLIENT_ERROR','UNEXPECTED'):
            with self.assertRaises(RuntimeError):
                probe('fixture','client',Mock(return_value='P4_NETWORK:'+marker))

    def test_timeout_requires_working_authorized_control_on_every_sample(self):
        read=Mock(side_effect=['P4_NETWORK:TIMEOUT','P4_NETWORK:HTTP_OK']*3)
        passed, rows=enforcement('fixture',read)
        self.assertTrue(passed); self.assertEqual(len(rows),3)

    def test_kindnet_or_down_server_does_not_pass(self):
        for markers in (['P4_NETWORK:HTTP_OK']*6, ['P4_NETWORK:TIMEOUT']*6):
            self.assertFalse(enforcement('fixture',Mock(side_effect=markers))[0])

    def test_api_failure_retains_unverified_evidence_before_fixture_creation(self):
        with tempfile.TemporaryDirectory() as tmp:
            output=Path(tmp)/'report.json'
            with patch('sys.argv',['network_lab','--execute','--output',str(output)]), \
                 patch.object(network_lab,'command',return_value='fintech-gitops-lab'), \
                 patch.object(network_lab,'kube',side_effect=RuntimeError('API unavailable')) as read:
                with self.assertRaises(RuntimeError): network_lab.main()
                self.assertEqual(read.call_count,1)
            self.assertEqual(json.loads(output.read_text())['result'],'unverified')

    def test_wrong_lab_identity_never_creates_resources(self):
        with patch.object(network_lab,'command',return_value='fintech'), patch.object(network_lab,'kube') as read:
            with self.assertRaises(RuntimeError): network_lab.execute_probe('fixture',{})
            read.assert_not_called()
