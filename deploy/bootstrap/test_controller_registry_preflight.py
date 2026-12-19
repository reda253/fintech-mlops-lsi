import io
import unittest
from unittest.mock import Mock
from urllib.error import HTTPError

from controller_registry_preflight import absent, private_or_absent


class RegistryPreflightTests(unittest.TestCase):
    def call(self, status):
        response = Mock()
        response.__enter__ = Mock(return_value=io.BytesIO(b'{"token":"synthetic"}'))
        response.__exit__ = Mock(return_value=False)
        opener = Mock()
        second = HTTPError('https://ghcr.io/v2/fixture/manifests/tag', status, 'status', {}, None)
        if status == 200:
            second = response
        opener.open.side_effect = [response, second]
        absent('fixture', 'tag', 'fixture', 'synthetic', opener)

    def test_only_404_is_absence(self):
        self.call(404)

    def test_existing_or_denied_registry_is_not_absence(self):
        for status in (200, 401, 403, 429, 500):
            with self.assertRaises(ValueError):
                self.call(status)

    def test_network_error_is_not_absence(self):
        opener = Mock()
        opener.open.side_effect = OSError('DNS unavailable')
        with self.assertRaises(OSError):
            absent('fixture', 'tag', 'fixture', 'synthetic', opener)

    def test_existing_public_package_is_rejected_without_changing_visibility(self):
        for visibility in ('public', 'internal', None, 'private'):
            response = Mock()
            body = ('{"visibility":' + ('null' if visibility is None else '"'+visibility+'"') + '}').encode()
            response.__enter__ = Mock(return_value=io.BytesIO(body))
            response.__exit__ = Mock(return_value=False)
            opener = Mock(); opener.open.return_value = response
            if visibility == 'private':
                private_or_absent('argocd', 'synthetic', opener)
            else:
                with self.assertRaises(ValueError):
                    private_or_absent('argocd', 'synthetic', opener)
