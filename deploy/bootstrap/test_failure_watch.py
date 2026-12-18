from datetime import datetime, timezone
from io import BytesIO
import json
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

import failure_watch


class DispatchLeaseTests(unittest.TestCase):
    def execute(self, holder=None, race=False, failed=True):
        sha = 'a' * 40
        lease = {'metadata': {'resourceVersion': '1'}, 'spec': {
            'holderIdentity': holder, 'renewTime': datetime.now(timezone.utc).isoformat(),
            'leaseDurationSeconds': 300}}
        puts = []
        def api(req, **kwargs):
            if '/applications/' in req.full_url:
                value = {'status': {'resources': [], 'sync': {'revision': sha, 'status': 'Synced'},
                                    'operationState': {'phase': 'Failed' if failed else 'Succeeded',
                                                       'syncResult': {'revision': sha}}}}
            elif req.method == 'PUT':
                if race:
                    raise HTTPError(req.full_url, 409, 'conflict', {}, None)
                value = json.loads(req.data)
                puts.append(value)
                value['metadata']['resourceVersion'] = str(len(puts) + 1)
            else:
                value = lease
            return BytesIO(json.dumps(value).encode())
        with patch.dict('os.environ', {'DISPATCH_ENABLED': 'true'}), \
             patch.object(failure_watch.Path, 'read_text', return_value='synthetic-only'), \
             patch.object(failure_watch.ssl, 'create_default_context', return_value=None), \
             patch.object(failure_watch, 'urlopen', side_effect=api), \
             patch.object(failure_watch, 'dispatch') as send:
            failure_watch.main()
            return send.call_count, puts

    def test_marks_sent_after_one_dispatch(self):
        # An empty Lease has no holderIdentity, not a null string.
        count, puts = self.execute(holder='')
        self.assertEqual(1, count)
        self.assertEqual(['a'*40 + ':pending', 'a'*40 + ':sent'],
                         [p['spec']['holderIdentity'] for p in puts])

    def test_sent_or_pending_revision_is_not_duplicated(self):
        for suffix in (':sent', ':pending'):
            self.assertEqual(0, self.execute('a'*40 + suffix)[0])

    def test_compare_and_swap_race_does_not_dispatch(self):
        self.assertEqual(0, self.execute(holder='', race=True)[0])

    def test_healthy_application_never_dispatches(self):
        self.assertEqual(0, self.execute(holder='', failed=False)[0])
