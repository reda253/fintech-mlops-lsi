"""Compute capacity from observed k6 per-step summaries, never configured target alone."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import re
import statistics


def capacity(summary):
    metrics = summary.get('metrics', {})
    dropped = metrics.get('dropped_iterations', {}).get('values', {}).get('count')
    if dropped is None or dropped != 0:
        raise ValueError('Explicit zero dropped_iterations evidence is required')
    rates = sorted(int(m.group(1)) for key in metrics
                   if (m := re.fullmatch(r'transaction_attempts\{phase:capacity-(\d+)\}', key)))
    if not rates or rates != list(range(10, max(rates) + 1, 10)):
        raise ValueError('Contiguous capacity steps beginning at 10 rps are required')
    rows = []
    result = 0
    saturated = False
    for rate in rates:
        def value(metric, statistic):
            return metrics.get(metric + '{phase:capacity-' + str(rate) + '}', {}).get('values', {}).get(statistic)
        count, p95, errors, checks = (value('transaction_attempts', 'count'),
                                    value('transaction_duration_ms', 'p(95)'),
                                    value('transaction_errors', 'rate'), value('checks', 'rate'))
        available = all(isinstance(v, (int, float)) and math.isfinite(v) for v in (count, p95, errors, checks))
        valid = (available and count >= rate * 120 * .95 and 0 <= p95 < 500
                 and 0 <= errors < .01 and .99 < checks <= 1)
        rows.append({'target_rps': rate, 'observed_requests': count, 'p95_ms': p95,
                     'error_rate': errors, 'checks_rate': checks, 'passed': valid})
        if valid and not saturated:
            result = rate
        else:
            saturated = True
    return {'capacity_rps': result, 'steps': rows,
            'saturation_observed': saturated,
            'all_tested_steps_passed': not saturated,
            'limitation': 'If every step passes this is a tested lower bound, not the measured saturation ceiling'}


def aggregate(values):
    if len(values) != 3 or any(not math.isfinite(v) for v in values):
        raise ValueError('Exactly three finite observations are required by D29')
    return {'median': statistics.median(values), 'min': min(values), 'max': max(values)}


def coordinator_evidence(coordinator, mode, steps):
    expected = 'capacity-min' if mode == 'C_min' else 'capacity-max'
    if (coordinator.get('name') != expected or coordinator.get('execute') is not True
            or coordinator.get('context') != 'kind-fintech'
            or type(coordinator.get('run')) is not int or coordinator['run'] not in (1,2,3)
            or coordinator.get('generator_machine') != 'second-machine'
            or coordinator.get('phase') != 'evidence-collected'
            or coordinator.get('capacity_configuration_unchanged') is not True
            or coordinator.get('capacity_steps') != steps
            or not re.fullmatch('[a-f0-9]{64}', coordinator.get('capacity_snapshot_sha256') or '')
            or type(coordinator.get('k6_exit_code')) is not int):
        raise ValueError('Complete fixed-replica coordinator evidence required; partial/smoke runs do not qualify')


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--summary', required=True, type=Path)
    p.add_argument('--output', required=True, type=Path)
    p.add_argument('--mode', required=True, choices=['C_min', 'C_max'])
    p.add_argument('--coordinator', required=True, type=Path)
    args = p.parse_args()
    report = capacity(json.loads(args.summary.read_text()))
    coordinator = json.loads(args.coordinator.read_text())
    coordinator_evidence(coordinator, args.mode, len(report['steps']))
    summary_sha256 = hashlib.sha256(args.summary.read_bytes()).hexdigest()
    if coordinator.get('summary_sha256') != summary_sha256:
        raise ValueError('Summary does not match the measured run coordinator')
    report['mode'] = args.mode
    report['capacity_snapshot_sha256'] = coordinator['capacity_snapshot_sha256']
    report['summary_sha256'] = summary_sha256
    report['run'] = coordinator['run']
    report['k6_exit_code'] = coordinator['k6_exit_code']
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(report, stream, indent=2)
    print(json.dumps(report))


if __name__ == '__main__':
    main()
