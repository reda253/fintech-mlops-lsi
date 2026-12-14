"""Coordinate an explicitly approved run; default is a side-effect-free plan."""
import argparse
import hashlib
from datetime import datetime, timezone
import json
import math
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
from uuid import uuid4
from urllib.parse import urlsplit
from capacity_guard import capture as capacity_state, verify as verify_capacity, wait_stable, workload_identity

ROOT = Path(__file__).resolve().parents[1]


def remote_write_environment(endpoint, prometheus, environment):
    """Keep credentials in the child environment and require the reviewed HTTPS origin."""
    target, source = urlsplit(endpoint), urlsplit(prometheus)
    if (target.scheme != 'https' or source.scheme != 'https' or not target.hostname
            or target.netloc != source.netloc or target.username or target.password
            or source.username or source.password or target.query or target.fragment
            or source.query or source.fragment or source.path not in ('', '/')
            or target.path != '/api/v1/write'):
        raise ValueError('Remote write must use the reviewed Prometheus HTTPS origin and /api/v1/write')
    if not all(environment.get('K6_PROMETHEUS_RW_' + key) for key in ('USERNAME', 'PASSWORD')):
        raise ValueError('Scoped remote-write basic authentication is required')
    return dict(environment, K6_PROMETHEUS_RW_SERVER_URL=endpoint,
                K6_PROMETHEUS_RW_TREND_STATS='p(95),p(99),min,max',
                K6_PROMETHEUS_RW_INSECURE_SKIP_TLS_VERIFY='false',
                K6_INSECURE_SKIP_TLS_VERIFY='false')


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--name', choices=['main', 'capacity-min', 'capacity-max'] + ['C' + str(i) for i in range(1, 10)], required=True)
    p.add_argument('--run', type=int, choices=[1, 2, 3], required=True)
    p.add_argument('--context', required=True)
    p.add_argument('--execute', action='store_true')
    p.add_argument('--approved-context')
    p.add_argument('--output', type=Path)
    p.add_argument('--base-url')
    p.add_argument('--payloads', type=Path)
    p.add_argument('--prometheus')
    p.add_argument('--remote-write-url')
    p.add_argument('--grafana')
    p.add_argument('--inject-after', type=int, default=180)
    p.add_argument('--seconds', type=int)
    p.add_argument('--generator-machine', choices=['second-machine', 'same-host-smoke'])
    p.add_argument('--capacity-snapshot', type=Path)
    p.add_argument('--capacity-snapshot-sha256')
    p.add_argument('--capacity-steps', type=int, default=10)
    args = p.parse_args()
    args.seconds = args.seconds if args.seconds is not None else 90 if args.name == 'C5' else 30
    if args.name.startswith('capacity') and not 1 <= args.capacity_steps <= 50:
        p.error('Capacity steps must be 1..50')
    if args.name == 'C5' and args.seconds < 90:
        p.error('C5 requires an explicitly approved 90..120 second node outage')
    plan = {'name': args.name, 'run': args.run, 'context': args.context,
            'execute': args.execute, 'injection_after_seconds': args.inject_after,
            'generator_machine': args.generator_machine,
            'capacity_steps': args.capacity_steps if args.name.startswith('capacity') else None}
    plan['fault_seconds'] = args.seconds if args.name.startswith('C') else None
    plan['planned_load_seconds'] = None if args.name == 'C9' else args.capacity_steps*120 if args.name.startswith('capacity') else 2040 if args.name == 'main' else 600
    plan['evidence_kind'] = 'isolated-rollback-mechanism-only' if args.name == 'C9' else 'capacity' if args.name.startswith('capacity') else 'official-campaign-requires-approval'
    print(json.dumps(plan), flush=True)
    if not args.execute:
        return
    if args.context != args.approved_context:
        p.error('Approved context must match exactly')
    if args.name == 'C9':
        if args.context != 'kind-fintech-gitops-lab' or not args.output:
            p.error('C9 is currently restricted to the isolated local Git/Argo mechanism')
        print('C9 lab mechanism only; no official k6/protected-GitHub recovery claim',flush=True)
        subprocess.run([sys.executable, '-B', str(ROOT/'deploy/bootstrap/d24_lab.py'),
                        '--execute', '--output', str(args.output)], check=True)
        return
    if args.context != 'kind-fintech' or args.generator_machine != 'second-machine':
        p.error('Official measurements require the reviewed shared context and a second generator machine')
    required = [args.output, args.base_url, args.payloads, args.prometheus, args.remote_write_url, args.grafana,
                os.environ.get('GRAFANA_ANNOTATION_TOKEN'), os.environ.get('K6_USERNAME'), os.environ.get('K6_PASSWORD')]
    if not all(required) or not shutil.which('k6'):
        p.error('Output, fixture, trusted endpoint URLs, scoped tokens, k6 and SIMULATEUR credentials required')
    if not args.base_url.startswith('https://') or not args.payloads.is_file():
        p.error('Trusted HTTPS ingress and an existing reviewed payload file are required')
    parsed = urlsplit(args.base_url)
    if parsed.username or parsed.password:
        p.error('Never put credentials in endpoint URLs')
    ingress = json.loads(subprocess.check_output(['kubectl', '--context', args.context,
                         '--request-timeout=15s', '-n', 'fintech', 'get', 'ingress', 'fintech', '-o', 'json'], text=True))
    if parsed.hostname not in {rule.get('host') for rule in ingress['spec']['rules']}:
        p.error('Ingress hostname does not belong to the approved context')
    capacity_run = args.name.startswith('capacity')
    if not capacity_run:
        try:
            cmin, cmax = float(os.environ['C_MIN']), float(os.environ['C_MAX'])
            if not math.isfinite(cmin) or not math.isfinite(cmax) or cmin <= 0 or cmax < cmin:
                raise ValueError()
        except (KeyError, ValueError):
            p.error('Measured finite C_MIN/C_MAX must be supplied before main/chaos runs')
    if not 0 <= args.inject_after <= 300 or not 1 <= args.seconds <= 120:
        p.error('Injection timing is outside the bounded experiment window')
    if capacity_run:
        if not args.capacity_snapshot:
            p.error('An explicitly approved fixed-replica snapshot is required')
        verify_capacity(args.capacity_snapshot, args.capacity_snapshot_sha256,
                        capacity_state(args.context, args.name, args.capacity_steps))
    if args.name.startswith('C'):
        subprocess.run([sys.executable, '-B', str(ROOT/'load-tests/experiment.py'), '--name', args.name,
                        '--context', args.context, '--preflight'], check=True)
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    journal = dict(plan, started=datetime.now(timezone.utc).isoformat(), phase='prepared')
    def save(phase):
        journal['phase'] = phase
        (output/'coordinator.json').write_text(json.dumps(journal, indent=2))
    def collect(label, annotation):
        subprocess.run([sys.executable, '-B', str(ROOT/'load-tests/collect_evidence.py'),
                        '--context', args.context, '--output', str(output/(label+'.json')),
                        '--experiment', args.name, '--run', str(args.run), '--prometheus', args.prometheus,
                        '--grafana', args.grafana, '--annotate', annotation, '--require-complete',
                        '--sql-prefix', environment['RUN_ID']], check=True)
    payload_bytes = args.payloads.read_bytes()
    frozen_payloads = output/'payloads.private.json'
    with frozen_payloads.open('xb') as stream:
        stream.write(payload_bytes)
    environment = dict(os.environ, BASE_URL=args.base_url, PAYLOADS=str(frozen_payloads),
                       RUN_ID=('capmin' if args.name == 'capacity-min' else 'capmax' if args.name == 'capacity-max' else args.name) + '-' + uuid4().hex[:12],
                       PROFILE='capacity' if capacity_run else 'main' if args.name == 'main' else 'normal',
                       STEPS=str(args.capacity_steps))
    journal['run_id'] = environment['RUN_ID']
    journal['capacity_snapshot_sha256'] = args.capacity_snapshot_sha256 if capacity_run else None
    journal['workload_identity'] = workload_identity(args.context)
    journal['provenance'] = {
        'payload_sha256':hashlib.sha256(payload_bytes).hexdigest(),
        'scenario_sha256':hashlib.sha256((ROOT/'load-tests/scenarios/transactions.js').read_bytes()
                                        +b'\0'+(ROOT/'load-tests/scenarios/transaction-profile.mjs').read_bytes()).hexdigest(),
        'workload_sha256':hashlib.sha256(json.dumps(journal['workload_identity'],sort_keys=True).encode()).hexdigest(),
        'c_min':None if capacity_run else cmin, 'c_max':None if capacity_run else cmax}
    try:
        environment = remote_write_environment(args.remote_write_url, args.prometheus, environment)
    except ValueError as error:
        p.error(str(error))
    collect('before', 'begin')
    with (output/'k6.log').open('w', encoding='utf-8') as log:
        load = subprocess.Popen(['k6', 'run', '--out', 'json=timeseries.json',
                                 '--out', 'experimental-prometheus-rw', '--tag', 'p4_run=' + environment['RUN_ID'],
                                 str(ROOT/'load-tests/scenarios/transactions.js')], cwd=output,
                                env=environment, stdout=log, stderr=subprocess.STDOUT)
        try:
            save('load-running')
            if args.name.startswith('C'):
                started = time.monotonic()
                while time.monotonic() - started < args.inject_after:
                    if load.poll() is not None:
                        raise RuntimeError('Load generator stopped before fault injection')
                    time.sleep(1)
                save('injecting')
                subprocess.run([sys.executable, '-B', str(ROOT/'load-tests/experiment.py'),
                                '--name', args.name, '--context', args.context, '--execute',
                                '--approved-context', args.approved_context, '--seconds', str(args.seconds),
                                '--journal', str(output/'recovery.json')], check=True)
            if capacity_run:
                def unchanged():
                    verify_capacity(args.capacity_snapshot, args.capacity_snapshot_sha256,
                                    capacity_state(args.context, args.name, args.capacity_steps))
                journal['k6_exit_code'] = wait_stable(load, unchanged, args.capacity_steps*120+120)
                journal['capacity_configuration_unchanged'] = True
            else:
                journal['k6_exit_code'] = load.wait(timeout=2400)
            journal['summary_sha256'] = hashlib.sha256((output/'summary.json').read_bytes()).hexdigest()
            if workload_identity(args.context) != journal['workload_identity']:
                raise RuntimeError('Workload/model changed; do not qualify this campaign run')
            journal['workload_identity_unchanged'] = True
            save('load-complete')
        finally:
            if load.poll() is None:
                load.terminate()
                load.wait(timeout=30)
            collect('after', 'end')
            save('evidence-collected')
    print('Results retained. A nonzero k6 exit is a finding; no automatic rerun.', flush=True)
    raise SystemExit(journal.get('k6_exit_code', 1))


if __name__ == '__main__':
    main()
