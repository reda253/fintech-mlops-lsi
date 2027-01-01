"""Seven contract checks for an approved deployment; never print credentials/payloads."""
import json
import os
import time
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from uuid import uuid4


def request(base, path, token=None, body=None, method='GET'):
    headers = {'Content-Type': 'application/json', 'X-Correlation-Id': str(uuid4())}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    req = Request(base.rstrip('/') + path, headers=headers, method=method,
                  data=None if body is None else json.dumps(body).encode())
    try:
        response = urlopen(req, timeout=10)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read()
        try:
            parsed = json.loads(raw)
        except (ValueError, UnicodeDecodeError):
            parsed = None
        return response.status, parsed


def require(condition, label):
    if not condition:
        raise AssertionError(label)


def run(base, fixture, credentials, model_version, health_urls, call=request, sleep=time.sleep):
    # `mock` is the exact version served by MODEL_MODE=mock (CI and local runs, §7.7); aliases stay refused.
    require(model_version.isdigit() or model_version == 'mock', 'model version must be exact and numeric')
    results = []
    for url in health_urls:
        status, body = call(url, '')
        require(status == 200 and body.get('status') in ('UP', 'ok', 'healthy', 'ready'), 'health')
    require(bool(health_urls), 'health URLs must be explicit')
    results.append('health')

    def login(role):
        status, data = call(base, '/api/v1/auth/login', body=credentials[role], method='POST')
        require(status == 200 and bool(data.get('accessToken')), 'login ' + role)
        return data['accessToken']
    analyst, admin, simulator = (login(role) for role in ('analyst', 'admin', 'simulator'))
    status, _ = call(base, '/api/v1/transactions')
    require(status == 401, 'anonymous request must be rejected')
    results.append('authentication')

    def transaction(payload):
        # Pods are cold right after a rollout and the first card lookup can exceed its 500 ms timeout.
        # The contract answers 503 "retry with the same transNum"; the POST is idempotent on it.
        body = dict(payload, transNum='e2e-' + uuid4().hex)
        for attempt in range(5):
            status, data = call(base, '/api/v1/transactions', simulator, body, 'POST')
            if status != 503 or attempt == 4:
                break
            sleep(2)
        require(status in (200, 201, 202), 'transaction creation')
        require(data.get('status') in ('APPROUVEE', 'EN_REVUE', 'BLOQUEE'), 'final transaction decision')
        require((data.get('risk') or {}).get('modelVersion') == 'fraud-detector:' + model_version,
                'transaction model version')
        return data
    tx = transaction(fixture['normal'])
    results.append('transaction')
    status, model = call(base, '/api/v1/ml/model', analyst)
    require(status == 200 and model.get('name') == 'fraud-detector'
            and str(model.get('version')) == model_version, 'exact served model')
    results.append('model-version')

    # 15 one-second polling intervals; HTTP latency can extend the wall time.
    def poll(path, token, predicate, label, attempts=15):
        deadline = time.monotonic() + 15
        for _ in range(attempts):
            status, data = call(base, path, token)
            if status == 200 and predicate(data):
                require(time.monotonic() <= deadline, label + ' exceeded 15 seconds')
                return data
            if time.monotonic() >= deadline:
                break
            sleep(1)
        raise AssertionError(label)
    poll('/api/v1/audit?' + urlencode({'entityId': tx['id']}), admin,
         lambda data: any(e.get('entityId') == tx['id'] and e.get('type', '').startswith('transaction.decided.')
                          for e in data.get('content', [])), 'audit delivery')
    results.append('asynchronous-audit')

    review_tx = transaction(fixture['review'])
    require(review_tx['status'] == 'EN_REVUE', 'fixture must deterministically enter review')
    review_id = review_tx['risk']['reviewId']
    status, review = call(base, '/api/v1/risk/reviews/' + review_id, analyst)
    require(status == 200, 'review detail')
    status, _ = call(base, '/api/v1/risk/reviews/' + review_id + '/decision', analyst,
                     {'decision': 'APPROUVER', 'version': review['version'], 'comment': 'deployment validation'}, 'POST')
    require(status == 200, 'human review decision')
    poll('/api/v1/transactions/' + review_tx['id'], analyst,
         lambda data: data.get('status') == 'APPROUVEE', 'review propagation')
    results.append('human-review')
    status, _ = call(base, '/predict', body={}, method='POST')
    require(status == 404, 'predict must not be routed by ingress')
    results.append('network-boundary')
    return results


def main():
    with open(os.environ['E2E_FIXTURE'], encoding='utf-8') as stream:
        fixture = json.load(stream)
    with open(os.environ['E2E_CREDENTIALS'], encoding='utf-8') as stream:
        credentials = json.load(stream)
    # HTTPS verification remains enabled. Mount a trusted CA if using local TLS.
    result = run(os.environ['E2E_BASE_URL'], fixture, credentials,
                 os.environ['E2E_MODEL_VERSION'], json.loads(os.environ['E2E_HEALTH_URLS']))
    print(json.dumps({'passed': result}))


if __name__ == '__main__':
    try:
        main()
    except AssertionError as error:
        # Assertion labels are fixed strings, never response bodies or credentials.
        print(json.dumps({'result': 'failed', 'check': str(error)}))
        raise SystemExit(1)
    except Exception:
        # Avoid dumping fixture contents or credential-bearing request objects.
        print(json.dumps({'result': 'failed', 'details': 'Check the private deployment validation evidence'}))
        raise SystemExit(1)
