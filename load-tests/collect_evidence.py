"""Read-only experiment snapshots; optional Grafana annotation requires explicit opt-in."""
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import subprocess
from urllib.parse import urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

QUERIES = {
    'cpu': 'sum by(namespace,pod)(rate(container_cpu_usage_seconds_total{container!="",image!=""}[1m]))',
    'throttling': 'sum by(namespace,pod)(rate(container_cpu_cfs_throttled_periods_total[1m])) / sum by(namespace,pod)(rate(container_cpu_cfs_periods_total[1m]))',
    'memory': 'sum by(namespace,pod)(container_memory_working_set_bytes{container!="",image!=""})',
    'ready_replicas': 'kube_deployment_status_replicas_available',
    'desired_replicas': 'kube_horizontalpodautoscaler_status_desired_replicas',
    'model_latency_p95_seconds': 'histogram_quantile(0.95,sum by(le)(rate(ml_inference_duration_seconds_bucket[1m])))',
    'transaction_http_p95_seconds': 'histogram_quantile(0.95,sum by(le)(rate(http_server_requests_seconds_bucket{namespace="fintech",pod=~"transaction-service.*",uri="/api/v1/transactions"}[1m])))',
    'restarts': 'kube_pod_container_status_restarts_total',
    'node_ready': 'kube_node_status_condition{condition="Ready"}',
}


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def trusted_base(url):
    parsed = urlsplit(url)
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
        raise ValueError('Trusted HTTPS monitoring origin required; credentials belong in scoped environment variables')


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--context', required=True)
    p.add_argument('--output', type=Path, required=True)
    p.add_argument('--prometheus')
    p.add_argument('--grafana')
    p.add_argument('--annotate', choices=['begin', 'end'])
    p.add_argument('--experiment', required=True)
    p.add_argument('--run', type=int, choices=[1, 2, 3], required=True)
    p.add_argument('--require-complete', action='store_true')
    p.add_argument('--sql-prefix')
    args = p.parse_args()
    for url in (args.prometheus, args.grafana):
        if url:
            trusted_base(url)
    client = build_opener(NoRedirect())
    report = {'utc': datetime.now(timezone.utc).isoformat(), 'context': args.context,
              'experiment': args.experiment, 'run': args.run, 'snapshots': {}, 'unverified': []}
    base = ['kubectl', '--context', args.context, '--request-timeout=15s']
    for kind in ['events', 'pods', 'deployments', 'hpa', 'nodes']:
        result = subprocess.run(base + ['get', kind, '-A', '-o', 'json'], capture_output=True, text=True, timeout=30)
        if result.returncode:
            report['unverified'].append(kind)
            continue
        objects = json.loads(result.stdout)['items']
        report['snapshots'][kind] = [{'metadata': {k: item['metadata'].get(k) for k in
             ['name', 'namespace', 'uid', 'generation', 'creationTimestamp', 'deletionTimestamp']},
             'status': item.get('status'),
             **({'images': [c['image'] for c in item['spec']['containers']]} if kind == 'pods' else {}),
             **({'reason': item.get('reason'), 'eventTime': item.get('eventTime'),
                 'lastTimestamp': item.get('lastTimestamp'),
                 'object_uid': item.get('involvedObject',{}).get('uid')} if kind == 'events' else {}),
             **({'taints':[{k:t[k] for k in ('key','effect','timeAdded') if k in t}
                           for t in item.get('spec',{}).get('taints',[])]} if kind == 'nodes' else {})}
             for item in objects]
    if args.prometheus:
        report['prometheus'] = {}
        token = os.environ.get('PROMETHEUS_TOKEN')
        for name, query in QUERIES.items():
            req = Request(args.prometheus.rstrip('/') + '/api/v1/query?' + urlencode({'query': query}),
                          headers={} if not token else {'Authorization': 'Bearer ' + token})
            try:
                with client.open(req, timeout=15) as response:
                    value = json.load(response)
                if value.get('status') != 'success' or not value.get('data', {}).get('result'):
                    report['unverified'].append(name)
                report['prometheus'][name] = value
            except Exception:
                report['unverified'].append(name)
    else:
        report['unverified'].append('Prometheus not configured')
    if args.sql_prefix:
        if not re.fullmatch(r'[A-Za-z0-9-]{1,48}', args.sql_prefix):
            p.error('Run prefix must contain only bounded letters, digits and hyphens')
        sql = Path(__file__).resolve().parents[1] / 'deploy/sql/experiment_counts.sql'
        result = subprocess.run(base + ['-n', 'data', 'exec', '-i', 'postgres-0', '--',
                                'psql', '-XqAt', '-v', 'ON_ERROR_STOP=1', '-v', 'run_prefix=' + args.sql_prefix,
                                '-U', 'postgres', '-d', 'fintech'], input=sql.read_text(),
                                capture_output=True, text=True, timeout=30)
        if result.returncode:
            report['unverified'].append('SQL counters')
        else:
            report['sql_prefix'] = args.sql_prefix
            report['sql_counts'] = json.loads(result.stdout.strip())
    if args.annotate:
        if not args.grafana or not os.environ.get('GRAFANA_ANNOTATION_TOKEN'):
            p.error('Explicit Grafana URL and scoped annotation token are required')
        body = {'time': int(datetime.now(timezone.utc).timestamp() * 1000),
                'tags': ['p4', args.experiment, 'run-' + str(args.run)], 'text': args.annotate}
        req = Request(args.grafana.rstrip('/') + '/api/annotations', data=json.dumps(body).encode(),
                      headers={'Content-Type': 'application/json', 'Authorization':
                               'Bearer ' + os.environ['GRAFANA_ANNOTATION_TOKEN']}, method='POST')
        with client.open(req, timeout=15) as response:
            report['annotation_status'] = response.status
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(report, stream, indent=2)
    print('Evidence written; unverified:', ', '.join(report['unverified']) or 'none')
    if args.require_complete and report['unverified']:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
