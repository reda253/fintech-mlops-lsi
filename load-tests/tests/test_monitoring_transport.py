from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import importlib.util
from pathlib import Path
import threading
import unittest
from urllib.error import HTTPError
from urllib.request import Request, build_opener

spec=importlib.util.spec_from_file_location('evidence_transport',Path(__file__).resolve().parents[1]/'collect_evidence.py')
module=importlib.util.module_from_spec(spec); spec.loader.exec_module(module)


class MonitoringTransportTests(unittest.TestCase):
    def test_https_and_nonsecret_base_paths_are_accepted(self):
        module.trusted_base('https://monitoring.example.invalid/prometheus')

    def test_url_credentials_queries_fragments_and_plaintext_are_refused(self):
        for url in ('http://monitoring.invalid','https://user:synthetic@monitoring.invalid',
                    'https://monitoring.invalid?token=synthetic','https://monitoring.invalid/#fragment'):
            with self.assertRaises(ValueError): module.trusted_base(url)

    def test_authenticated_request_cannot_follow_a_redirect_to_another_service(self):
        hits=[]
        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                hits.append(self.path)
                self.send_response(302);self.send_header('Location',f'http://localhost:{self.server.server_port}/other')
                self.end_headers()
            def log_message(self,*args): pass
        server=ThreadingHTTPServer(('127.0.0.1',0),Handler)
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        try:
            request=Request(f'http://127.0.0.1:{server.server_port}/origin',headers={'Authorization':'Bearer synthetic-fixture'})
            with self.assertRaises(HTTPError) as error:
                build_opener(module.NoRedirect()).open(request,timeout=2)
            self.assertEqual(error.exception.code,302)
            self.assertEqual(hits,['/origin'])
        finally:
            server.shutdown();server.server_close();thread.join()
