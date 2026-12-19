"""Read-only smart HTTP Git service for isolated Argo fixtures (no receive-pack)."""
from http.server import BaseHTTPRequestHandler, HTTPServer
import os
import subprocess
import sys
from urllib.parse import urlsplit


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.serve()

    def do_POST(self):
        self.serve()

    def serve(self):
        url = urlsplit(self.path)
        if url.path not in ('/remote.git/info/refs', '/remote.git/git-upload-pack') or 'receive-pack' in url.query:
            self.send_error(404)
            return
        length = int(self.headers.get('Content-Length', '0'))
        if not 0 <= length <= 32 * 1024 * 1024:
            self.send_error(413)
            return
        environment = dict(os.environ, GIT_PROJECT_ROOT='/git', GIT_HTTP_EXPORT_ALL='1',
                           PATH_INFO=url.path, QUERY_STRING=url.query, REQUEST_METHOD=self.command,
                           CONTENT_TYPE=self.headers.get('Content-Type', ''), CONTENT_LENGTH=str(length))
        executable = subprocess.check_output(['git', '--exec-path'], text=True).strip() + '/git-http-backend'
        result = subprocess.run([executable], input=self.rfile.read(length), capture_output=True,
                                env=environment, timeout=30)
        if result.returncode:
            self.send_error(502)
            return
        headers, payload = result.stdout.split(b'\r\n\r\n', 1)
        self.send_response(200)
        for line in headers.decode().split('\r\n'):
            key, value = line.split(':', 1)
            self.send_header(key, value.strip())
        self.end_headers()
        self.wfile.write(payload)


if __name__ == '__main__':
    HTTPServer(('0.0.0.0', int(sys.argv[1]) if len(sys.argv) > 1 else 8000), Handler).serve_forever()
