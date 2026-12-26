import io
import unittest
from urllib.error import HTTPError
from unittest.mock import MagicMock

from mirror_images import NoRedirect
import postsync_publish as publish
from postsync_image import identity


class PublicationTests(unittest.TestCase):
    def setUp(self):
        self.env = dict(GITHUB_EVENT_NAME='workflow_dispatch',
                        GITHUB_REPOSITORY='reda253/fintech-mlops-lsi',
                        GITHUB_REF='refs/heads/main', GITHUB_ACTOR='reda253',
                        GITHUB_TRIGGERING_ACTOR='reda253', CONFIRM_PUBLISH='true',
                        GITHUB_SHA='a' * 40)

    def test_owner_main_only_and_unique_commit_tag(self):
        self.assertTrue(publish.publication_identity(self.env).endswith(':postsync-' + 'a' * 40))
        for key, value in [('GITHUB_EVENT_NAME', 'pull_request'),
                           ('GITHUB_REF', 'refs/heads/feature'),
                           ('GITHUB_ACTOR', 'other'), ('GITHUB_TRIGGERING_ACTOR', 'other'),
                           ('CONFIRM_PUBLISH', 'false')]:
            with self.assertRaises(ValueError):
                publish.publication_identity(dict(self.env, **{key: value}))

    def test_tested_image_and_source_receipt_cannot_be_substituted(self):
        receipt = dict(identity(), image_config_sha256='sha256:' + 'b' * 64)
        publish.verify_receipt(receipt, receipt['image_config_sha256'])
        for changed in [dict(receipt, source_sha256='c' * 64),
                        {k: v for k, v in receipt.items() if k != 'image_config_sha256'},
                        dict(receipt, image_config_sha256='sha256:' + 'c' * 64)]:
            with self.assertRaises(ValueError):
                publish.verify_receipt(changed, receipt['image_config_sha256'])

    def test_visibility_and_registry_auth_errors_fail_closed(self):
        for code in [401, 403, 429, 500]:
            opener = MagicMock()
            opener.open.side_effect = HTTPError('https://ghcr.io', code, 'error', {}, None)
            with self.assertRaises(ValueError):
                publish.private('test', opener, allow_absent=True)
        opener = MagicMock()
        opener.open.return_value.__enter__.return_value = io.BytesIO(b'{"visibility":"public"}')
        with self.assertRaises(ValueError):
            publish.private('test', opener, allow_absent=True)

    def test_existing_tag_is_not_overwritten(self):
        opener = MagicMock()
        opener.open.return_value.__enter__.side_effect = [io.BytesIO(b'{"token":"test"}'), io.BytesIO()]
        with self.assertRaisesRegex(ValueError, 'exists'):
            publish.absent('postsync-' + 'a' * 40, 'reda253', 'test', opener)

    def test_authenticated_redirect_refused(self):
        with self.assertRaises(ValueError):
            NoRedirect().redirect_request(None, None, None, None, None, None)


if __name__ == '__main__':
    unittest.main()
