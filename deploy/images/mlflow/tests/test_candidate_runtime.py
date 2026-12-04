"""Local candidate identity and synthetic tracking checks, never a team URI."""
import hashlib
import importlib.metadata
import json
from pathlib import Path

import pytest
from mlflow.entities import Metric, Param, RunTag
from mlflow.store.tracking.file_store import FileStore
from mlflow.store.tracking.sqlalchemy_store import SqlAlchemyStore


def test_installed_candidate_identity_and_source():
    distribution = importlib.metadata.distribution('mlflow-skinny')
    for name in ('mlflow', 'mlflow-tracing'):
        assert importlib.metadata.version(name) == '3.17.2'
    assert distribution.version == '3.17.2+fintech.security.1'
    manifest = json.loads((Path(__file__).resolve().parents[1] / 'security-manifest.json').read_text())
    provenance = json.loads(distribution.read_text('fintech-security-provenance.json'))
    assert provenance['not_upstream_release'] is True
    assert provenance['pins'] == manifest
    assert 'Generator: fintech-security-candidate-1' in distribution.read_text('WHEEL')
    source = Path(distribution.locate_file('mlflow/store/tracking/file_store.py')).read_bytes()
    assert hashlib.sha256(source).hexdigest() == manifest['patched_source_sha256']


@pytest.mark.parametrize('backend', ['file', 'sqlite'])
def test_synthetic_run_logging(tmp_path, monkeypatch, backend):
    monkeypatch.setenv('MLFLOW_ALLOW_FILE_STORE', 'true')
    if backend == 'file':
        store = FileStore(str(tmp_path / 'mlruns'))
    else:
        store = SqlAlchemyStore(f'sqlite:///{tmp_path}/tracking.db', str(tmp_path / 'artifacts'))
    experiment = store.create_experiment('synthetic-security-candidate')
    run = store.create_run(experiment, 'synthetic', 1, [RunTag('purpose', 'security-study')], 'smoke')
    store.log_batch(run.info.run_id, [Metric('probe', 0.75, 1, 0)], [Param('source', 'synthetic')], [])
    restored = store.get_run(run.info.run_id)
    assert restored.data.params['source'] == 'synthetic'
    assert restored.data.metrics['probe'] == 0.75
