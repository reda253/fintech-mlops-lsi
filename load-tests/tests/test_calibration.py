import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location('calibration', Path(__file__).resolve().parents[1] / 'calibration.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class CalibrationTests(unittest.TestCase):
    def summary(self):
        metrics = {'dropped_iterations': {'values': {'count': 0}}}
        for rate, p95 in ((10, 200), (20, 501), (30, 100)):
            for name, stat, val in [('transaction_attempts', 'count', rate*120),
                                    ('transaction_duration_ms', 'p(95)', p95),
                                    ('transaction_errors', 'rate', 0), ('checks', 'rate', 1)]:
                metrics[name + '{phase:capacity-' + str(rate) + '}'] = {'values': {stat: val}}
        return {'metrics': metrics}

    def test_saturation_cannot_be_hidden_by_a_later_fast_step(self):
        self.assertEqual(10, module.capacity(self.summary())['capacity_rps'])

    def test_all_passing_steps_are_only_a_lower_bound(self):
        summary = self.summary()
        summary['metrics']['transaction_duration_ms{phase:capacity-20}']['values']['p(95)'] = 100
        result = module.capacity(summary)
        self.assertTrue(result['all_tested_steps_passed'])
        self.assertFalse(result['saturation_observed'])

    def test_impossible_latency_and_rate_samples_do_not_pass(self):
        for metric, statistic, value in [('transaction_duration_ms', 'p(95)', -1),
                                         ('transaction_errors', 'rate', -1), ('checks', 'rate', 2)]:
            summary = self.summary()
            summary['metrics'][metric + '{phase:capacity-10}']['values'][statistic] = value
            self.assertEqual(0, module.capacity(summary)['capacity_rps'])

    def test_missing_or_dropped_load_is_not_capacity(self):
        summary = self.summary()
        summary['metrics']['dropped_iterations']['values']['count'] = 1
        with self.assertRaises(ValueError):
            module.capacity(summary)

    def test_insufficient_observed_traffic_does_not_pass(self):
        summary = self.summary()
        summary['metrics']['transaction_attempts{phase:capacity-10}']['values']['count'] = 100
        self.assertEqual(0, module.capacity(summary)['capacity_rps'])

    def test_three_runs_required_for_median_range(self):
        self.assertEqual({'median': 2, 'min': 1, 'max': 5}, module.aggregate([1, 5, 2]))
        with self.assertRaises(ValueError):
            module.aggregate([1])

    def test_official_capacity_requires_matching_completed_coordinator(self):
        data={'name':'capacity-min','execute':True,'context':'kind-fintech','run':1,'generator_machine':'second-machine',
              'phase':'evidence-collected','capacity_configuration_unchanged':True,
              'capacity_steps':3,'capacity_snapshot_sha256':'a'*64,'k6_exit_code':99}
        module.coordinator_evidence(data,'C_min',3)
        for changes in ({'capacity_configuration_unchanged':False}, {'generator_machine':'same-host-smoke'},
                        {'phase':'load-running'}, {'capacity_steps':2}, {'name':'capacity-max'}):
            with self.assertRaises(ValueError): module.coordinator_evidence(dict(data,**changes),'C_min',3)
