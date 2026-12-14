from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import threading
import unittest

from ha_observe import endpoint, health, deployment_view


class HealthObservationTests(unittest.TestCase):
    def test_untrusted_endpoint_or_credentials_are_refused(self):
        for url in ('http://shared.invalid/healthz','https://user:fixture@example.invalid/healthz',
                    'https://example.invalid/api/v1/transactions','https://example.invalid/healthz?credential=fixture'):
            with self.assertRaises(ValueError): endpoint(url)

    def test_real_local_health_and_error_responses(self):
        class Handler(BaseHTTPRequestHandler):
            status = 200
            def do_GET(self):
                self.send_response(self.status); self.end_headers(); self.wfile.write(b'{"status":"UP"}')
            def log_message(self,*args): pass
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler)
        thread=threading.Thread(target=server.serve_forever,daemon=True); thread.start()
        try:
            url=f'http://127.0.0.1:{server.server_port}/healthz'
            self.assertEqual(health(url),{'http_status':200,'http_up':True})
            Handler.status=503
            self.assertEqual(health(url),{'http_status':503,'http_up':False})
        finally:
            server.shutdown(); server.server_close(); thread.join()

    def test_observer_does_not_export_container_credentials(self):
        item={'metadata':dict(uid='fixture',name='fixture',namespace='fixture',generation=1),
              'spec': {'replicas':2,'strategy':{},'selector':{},'template':{'spec':{'containers':[
                  {'name':'app','env':[{'name':'PASSWORD','value':'synthetic-private-fixture'}],
                   'command':['synthetic-private-fixture']}]}}},'status':{}}
        self.assertNotIn('synthetic-private-fixture',str(deployment_view(item)))
