import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
spec = importlib.util.spec_from_file_location('campaign_review', Path(__file__).resolve().parents[1] / 'campaign_review.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class CampaignReviewTests(unittest.TestCase):
    def setUp(self):
        self.work = tempfile.TemporaryDirectory()
        self.addCleanup(self.work.cleanup)
        self.root = Path(self.work.name)

    def fixture(self, run, exit_code=0):
        name = 'main-' + str(run)
        directory = self.root / name
        directory.mkdir()
        documents = {
            'coordinator.json': {'name': 'main', 'run': run, 'execute': True, 'phase': 'evidence-collected',
                                 'k6_exit_code': exit_code, 'context': 'fixture', 'generator_machine': 'second-machine'},
            'before.json': {'experiment': 'main', 'run': run, 'context': 'fixture', 'unverified': [],
                            'sql_prefix': name, 'sql_counts': {'total': 0}, 'prometheus': {'cpu': {}}},
            'summary.json': {'metrics': {'transaction_duration_ms': {'values': {'p(95)': run*10}},
                                         'transaction_errors': {'values': {'rate': 0}}}}}
        documents['after.json'] = documents['before.json']
        for file, data in documents.items():
            (directory / file).write_text(json.dumps(data))
        return {'name': 'main', 'run': run, 'directory': name}

    def test_empty_inventory_never_claims_completion(self):
        report = module.review({}, self.root)
        self.assertFalse(report['evidence_complete'])
        self.assertEqual(len(report['scenarios']), 10)

    def test_three_observations_keep_failure_and_aggregate(self):
        manifest = {'runs': [self.fixture(i, 99 if i == 2 else 0) for i in (1, 2, 3)]}
        row = module.review(manifest, self.root)['scenarios']['main']
        self.assertEqual(row['statistics']['p95_ms'], {'median': 20, 'min': 10, 'max': 30})
        self.assertEqual(row['measurement_failures'], [2])
        self.assertIn('Video evidence missing', row['gaps'])

    def test_duplicate_runs_or_directories_rejected(self):
        entry = self.fixture(1)
        for other in (entry, dict(entry, run=2)):
            with self.assertRaises(ValueError):
                module.review({'runs': [entry, other]}, self.root)

    def test_wrong_identity_and_incomplete_evidence_do_not_count(self):
        entry = self.fixture(1)
        path = self.root / entry['directory'] / 'after.json'
        data = json.loads(path.read_text()); data['run'] = 3; path.write_text(json.dumps(data))
        row = module.review({'runs': [entry]}, self.root)['scenarios']['main']
        self.assertEqual(row['runs'], [])

    def test_outside_evidence_root_rejected(self):
        with self.assertRaises(ValueError):
            module.review({'runs': [{'name': 'main', 'run': 1, 'directory': '../elsewhere'}]}, self.root)

    def test_same_machine_smoke_is_not_official_evidence(self):
        entry = self.fixture(1)
        path = self.root / entry['directory'] / 'coordinator.json'
        data = json.loads(path.read_text()); data['generator_machine'] = 'same-host-smoke'
        path.write_text(json.dumps(data))
        self.assertEqual(module.review({'runs': [entry]}, self.root)['scenarios']['main']['runs'], [])

    def test_impossible_measurements_do_not_count(self):
        entry = self.fixture(1)
        path = self.root / entry['directory'] / 'summary.json'
        data = json.loads(path.read_text())
        data['metrics']['transaction_duration_ms']['values']['p(95)'] = -1
        path.write_text(json.dumps(data))
        self.assertEqual(module.review({'runs': [entry]}, self.root)['scenarios']['main']['runs'], [])
