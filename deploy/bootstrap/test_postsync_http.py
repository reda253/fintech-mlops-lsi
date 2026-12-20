"""Exercise the real HTTP client on loopback only; no business services contacted."""
import json
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from postsync_e2e import run


class PostSyncHTTPTests(unittest.TestCase):
    def test_real_client_seven_business_checks(self):
        transactions = []

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *_args):
                pass

            def do_GET(self):
                self.handle_request()

            def do_POST(self):
                self.handle_request()

            def handle_request(self):
                payload = json.loads(self.rfile.read(int(self.headers.get('Content-Length', 0))) or '{}')
                token = self.headers.get('Authorization', '')
                path = self.path
                status, data = 404, {}
                if path == '/ready':
                    status, data = 200, {'status': 'UP'}
                elif path == '/api/v1/auth/login' and payload.get('username') in ('admin', 'analyst', 'simulator'):
                    status, data = 200, {'accessToken': payload['username']}
                elif path == '/api/v1/transactions' and self.command == 'GET':
                    status = 401 if not token else 200
                elif path == '/api/v1/transactions' and token == 'Bearer simulator':
                    transactions.append(payload['transNum'])
                    status, data = 201, {'id': str(len(transactions)),
                        'status': 'EN_REVUE' if payload['case'] == 'review' else 'APPROUVEE',
                        'risk': {'modelVersion': 'fraud-detector:1', 'reviewId': 'r1'}}
                elif path == '/api/v1/ml/model' and token == 'Bearer analyst':
                    status, data = 200, {'name': 'fraud-detector', 'version': '1'}
                elif path.startswith('/api/v1/audit?') and token == 'Bearer admin':
                    status, data = 200, {'content': [{'entityId': '1', 'type': 'transaction.decided.approved'}]}
                elif path == '/api/v1/risk/reviews/r1' and token == 'Bearer analyst':
                    status, data = 200, {'version': 2}
                elif path == '/api/v1/risk/reviews/r1/decision' and token == 'Bearer analyst' and payload.get('version') == 2:
                    status, data = 200, {}
                elif path == '/api/v1/transactions/2' and token == 'Bearer analyst':
                    status, data = 200, {'status': 'APPROUVEE'}
                raw = json.dumps(data).encode()
                self.send_response(status)
                self.send_header('Content-Type', 'application/json')
                self.send_header('Content-Length', str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)

        server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            base = 'http://127.0.0.1:' + str(server.server_port)
            result = run(base, {'normal': {'case': 'normal'}, 'review': {'case': 'review'}},
                         {role: {'username': role, 'password': 'synthetic-only'}
                          for role in ('admin', 'analyst', 'simulator')}, '1', [base + '/ready'])
            self.assertEqual(7, len(result))
            self.assertEqual(2, len(set(transactions)))
        finally:
            server.shutdown()
            server.server_close()
            worker.join(timeout=5)


if __name__ == '__main__':
    unittest.main()
