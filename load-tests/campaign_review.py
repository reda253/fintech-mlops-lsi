"""Review local P4 evidence without running load, chaos, SQL or Kubernetes commands."""
import argparse
import hashlib
import json
import math
import re
from pathlib import Path

from calibration import aggregate

SCENARIOS = ('main',) + tuple('C' + str(i) for i in range(1, 10))


def review(manifest, root):
    root = root.resolve()
    def local(name):
        path = (root / name).resolve()
        if not path.is_relative_to(root):
            raise ValueError('Evidence must remain inside the evidence root')
        return path

    entries = manifest.get('runs', [])
    keys = [(entry['name'], entry['run']) for entry in entries]
    directories = [local(entry['directory']) for entry in entries]
    if len(set(keys)) != len(keys) or len(set(directories)) != len(directories):
        raise ValueError('Duplicate run number or reused evidence directory')
    if any(name not in SCENARIOS or type(run) is not int or run not in (1, 2, 3)
           for name, run in keys):
        raise ValueError('Only main/C1-C9, runs 1-3 are accepted')
    results = {}
    for name in SCENARIOS:
        rows, gaps, provenances = [], [], []
        for run in (1, 2, 3):
            entry = next((e for e in entries if (e['name'], e['run']) == (name, run)), None)
            if entry is None:
                gaps.append(f'run {run}: no evidence')
                continue
            directory = local(entry['directory'])
            try:
                # Resolve each file too: do not follow a symlink outside the root.
                values = [json.loads(local(str((directory / file).relative_to(root))).read_text())
                          for file in ('coordinator.json', 'before.json', 'after.json')]
                coordinator, before, after = values
                if (coordinator.get('name') != name or coordinator.get('run') != run
                        or coordinator.get('execute') is not True
                        or coordinator.get('phase') != 'evidence-collected'
                        or type(coordinator.get('k6_exit_code')) is not int
                        or coordinator.get('workload_identity_unchanged') is not True
                        or coordinator.get('generator_machine') != 'second-machine'):
                    raise ValueError('Incomplete execution or wrong generator/identity')
                for evidence in (before, after):
                    if (evidence.get('experiment') != name or evidence.get('run') != run
                            or evidence.get('context') != coordinator.get('context')
                            or evidence.get('unverified') != []
                            or not evidence.get('prometheus') or not evidence.get('sql_counts')
                            or not evidence.get('sql_prefix')):
                        raise ValueError('Missing or inconsistent metric/SQL evidence')
                if before['sql_prefix'] != after['sql_prefix']:
                    raise ValueError('Before/after run prefixes differ')
                if coordinator.get('run_id') != before['sql_prefix']:
                    raise ValueError('SQL counters do not belong to this coordinator')
                summary = json.loads(local(str((directory / 'summary.json').relative_to(root))).read_text())
                actual_hash = hashlib.sha256(local(str((directory / 'summary.json').relative_to(root))).read_bytes()).hexdigest()
                if coordinator.get('summary_sha256') != actual_hash:
                    raise ValueError('Summary/coordinator identity mismatch')
                provenance = coordinator['provenance']
                if any(not re.fullmatch('[a-f0-9]{64}',provenance.get(k) or '')
                       for k in ('payload_sha256','scenario_sha256','workload_sha256')):
                    raise ValueError('Input, scenario and workload provenance required')
                low, high = provenance.get('c_min'), provenance.get('c_max')
                if any(type(v) not in (int,float) or not math.isfinite(v) for v in (low,high)) or not 0 < low <= high:
                    raise ValueError('Comparable measured C_MIN/C_MAX required')
                metrics = summary['metrics']
                p95 = metrics['transaction_duration_ms']['values']['p(95)']
                error_rate = metrics['transaction_errors']['values']['rate']
                if (any(type(v) not in (float, int) or not math.isfinite(v) for v in (p95, error_rate))
                        or p95 < 0 or not 0 <= error_rate <= 1):
                    raise ValueError('Invalid measured latency/error rate')
                rows.append({'run': run, 'run_id':coordinator['run_id'], 'k6_exit_code': coordinator['k6_exit_code'],
                             'p95_ms': p95, 'error_rate': error_rate})
                provenances.append(provenance)
            except (OSError, ValueError, KeyError, TypeError):
                gaps.append(f'run {run}: incomplete or inconsistent evidence')
        statistics = {}
        if len(rows) == 3:
            if len({r['run_id'] for r in rows}) != 3:
                gaps.append('Replicate SQL/run identifiers are reused')
            if not all(p == provenances[0] for p in provenances):
                gaps.append('Replicates use different workload/model, fixture, scenario or calibrated rates')
            for metric in ('p95_ms', 'error_rate'):
                try:
                    statistics[metric] = aggregate([r[metric] for r in rows])
                except (ValueError, TypeError):
                    gaps.append('Invalid finite observations: ' + metric)
        video = manifest.get('videos', {}).get(name)
        video_hash = None
        if video and local(video).is_file() and local(video).stat().st_size:
            with local(video).open('rb') as stream:
                video_hash = hashlib.file_digest(stream, 'sha256').hexdigest()
        else:
            gaps.append('Video evidence missing')
        results[name] = {'runs': rows, 'statistics': statistics, 'gaps': gaps,
                         'video_sha256': video_hash,
                         'measurement_failures': [r['run'] for r in rows if r['k6_exit_code'] != 0]}
    return {'scenarios': results, 'evidence_complete': all(not r['gaps'] for r in results.values()),
            'limitation': 'Evidence inventory only: video content and experiment hypotheses need human review; '
                          'nonzero k6 results are retained, not discarded. Capacity calibration is reviewed separately.'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--manifest', type=Path, required=True)
    parser.add_argument('--root', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    result = review(json.loads(args.manifest.read_text()), args.root)
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(result, stream, indent=2)
    print('Complete evidence inventory:', result['evidence_complete'])
    raise SystemExit(0 if result['evidence_complete'] else 1)
