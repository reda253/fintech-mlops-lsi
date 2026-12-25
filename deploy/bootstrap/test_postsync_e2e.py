import unittest
from postsync_e2e import run


class PostSyncTests(unittest.TestCase):
    def execute(self, override=None):
        count = [0]
        def call(base, path, token=None, body=None, method='GET'):
            if override:
                value = override(path, method)
                if value is not None:
                    return value
            if not path:
                return 200, {'status': 'UP'}
            if path.endswith('/login'):
                return 200, {'accessToken': 'synthetic-only'}
            if path == '/api/v1/transactions' and method == 'GET':
                return 401, {}
            if path == '/api/v1/transactions':
                count[0] += 1
                return 201, {'id': str(count[0]), 'status': 'EN_REVUE' if count[0] == 2 else 'APPROUVEE',
                             'risk': {'modelVersion': 'fraud-detector:1', 'reviewId': 'r1'}}
            if path == '/api/v1/ml/model':
                return 200, {'name': 'fraud-detector', 'version': '1'}
            if path.startswith('/api/v1/audit?'):
                return 200, {'content': [{'entityId': '1', 'type': 'transaction.decided.approved'}]}
            if path.endswith('/decision'):
                return 200, {}
            if path == '/api/v1/risk/reviews/r1':
                return 200, {'version': 2}
            if path == '/api/v1/transactions/2':
                return 200, {'status': 'APPROUVEE'}
            if path == '/predict':
                return 404, {}
            raise AssertionError('Unexpected test request')
        return run('https://fixture.invalid', {'normal': {}, 'review': {}},
                   {r: {} for r in ('admin', 'analyst', 'simulator')}, '1',
                   ['http://health.invalid/ready'], call=call, sleep=lambda _: None)

    def test_all_seven_contract_paths(self):
        self.assertEqual(7, len(self.execute()))

    def test_alias_or_wrong_served_version_fails(self):
        with self.assertRaisesRegex(AssertionError, 'exact served model'):
            self.execute(lambda path, method: (200, {'name': 'fraud-detector', 'version': 'champion'})
                         if path == '/api/v1/ml/model' else None)

    def test_cold_start_503_is_retried_and_a_lasting_one_fails(self):
        posts = []

        def cold(path, method, failures):
            if path == '/api/v1/transactions' and method == 'POST':
                posts.append(path)
                if len(posts) <= failures:
                    return 503, {}
            return None
        self.assertEqual(7, len(self.execute(lambda path, method: cold(path, method, 2))))
        self.assertEqual(4, len(posts))
        posts.clear()
        with self.assertRaisesRegex(AssertionError, 'transaction creation'):
            self.execute(lambda path, method: cold(path, method, 99))
        self.assertEqual(5, len(posts))

    def test_anonymous_access_fails(self):
        with self.assertRaisesRegex(AssertionError, 'anonymous'):
            self.execute(lambda path, method: (200, {})
                         if path == '/api/v1/transactions' and method == 'GET' else None)

    def test_missing_async_event_fails(self):
        with self.assertRaisesRegex(AssertionError, 'audit delivery'):
            self.execute(lambda path, method: (200, {'content': []}) if path.startswith('/api/v1/audit?') else None)
