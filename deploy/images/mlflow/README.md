# MLflow 3.17.2 security candidate — not deployed

This directory prepares a reviewable internal backport for
[CVE-2026-53995](https://github.com/advisories/GHSA-wqmh-qccw-pqwf).
The official upstream version remains **3.17.2**. The candidate distribution is
`mlflow-skinny==3.17.2+fintech.security.1`, an explicit downstream revision, not
an official MLflow release. `mlflow` and `mlflow-tracing` remain 3.17.2.
No requirement, lockfile, Dockerfile, running server or deployment is switched
to this candidate by these files.

The changed FileStore code belongs to the `mlflow-skinny` distribution. Rebuilding
the `mlflow` metapackage alone would not repair it. The manifest pins the official
wheel's SHA256 from PyPI, original module SHA256, patch SHA256, resulting source
SHA256 and upstream commit provenance. The builder refuses a mismatching input
or output, applies exact-position hunks against the pinned whole source,
regenerates every wheel RECORD hash,
preserves upstream licenses, and includes `fintech-security-provenance.json` in
the candidate's dist-info directory. It neither downloads nor installs anything.

A local version identifies the modified distribution instead of relying only on
a wheel build number: the
[wheel specification](https://packaging.python.org/en/latest/specifications/binary-distribution-format/#file-name-convention)
notes that build numbers are unsuitable as external security-fix identities.
The candidate version stays below 3.18.0. It is deliberately **not** renamed to
3.18.0 or exempted from scanners. The official Python module version string is
unchanged; installed distribution metadata, provenance and artifact SHA256
identify the downstream revision.

## Scope and provenance

`filestore-security.patch` adapts the upstream path-component and new-trace-ID
validators to the 3.17.2 source. Validation precedes trace creation, the whole
explicit trace-deletion batch, and assessment path construction. It rejects
traversal, trailing-dot/space normalization and URI/control characters in new
trace IDs while preserving deletion of previously valid legacy trace IDs.

Reference commits:

- [31ff9e56](https://github.com/mlflow/mlflow/commit/31ff9e56f5038d61ec75344518912945f60dffec)
- [d64cc8b6](https://github.com/mlflow/mlflow/commit/d64cc8b673f71d29d93a7845fc179946ad56a881)

`tests/test_filestore_upstream.py` is an unmodified copy of the latter commit's
trace-ID validation suite; its SHA256 is in `security-manifest.json`. The
Apache 2.0 license and attribution are included in this directory and retained
inside the wheel. This is a targeted candidate, not a claim that every later
MLflow security change has been backported.

## Build locally without installing into the project

From the repository root in Windows CMD, place the **official** wheel named
`mlflow_skinny-3.17.2-py3-none-any.whl` outside Git. Its download URL and expected
SHA256 are in `security-manifest.json`; the builder independently verifies it.

```cmd
python -B deploy/images/mlflow/build_candidate.py --wheel tmp/mlflow-candidate-20261204/mlflow_skinny-3.17.2-py3-none-any.whl --output-dir tmp/mlflow-candidate-20261204/built
python -B -m unittest discover -s deploy/images/mlflow/tests -p test_builder.py -v
```

Do not commit wheels, dependency caches, JUnit reports or local data. Run the
builder twice and compare printed SHA256 values. Fixed ZIP timestamps, stored
entries and ordering make the same reviewed inputs produce identical bytes.

## Isolated validation

Install the **explicit candidate wheel path**, `mlflow==3.17.2` and
`pytest==8.4.2` into a disposable Python 3.12 venv/container, with
`-c ml/requirements.lock.txt`. Constraints apply only to dependencies actually
installed; this is not installation or validation of the entire ML pipeline.
Do not select it through an unpinned public/private extra index. A plain
`pip install mlflow-skinny==3.17.2` could reinstall the vulnerable upstream build.

With no shared tracking URI, no team volume, and network disconnected after
installation, run:

```text
python -B -m pytest -q -o addopts= -p no:cacheprovider tests/test_filestore_upstream.py tests/test_candidate_runtime.py
```

The runtime test checks installed candidate provenance, source SHA256 and all
three MLflow distribution versions before interpreting the upstream security
tests and synthetic FileStore/SQLite run checks as candidate evidence. Test
datasets, runs and temporary databases are generated under pytest's temporary
directory. No existing model or experiment is used.

## Release gate

The repository's normal Trivy HIGH/CRITICAL gate remains active and still flags
the official 3.17.2 dependency. Passing candidate tests does not waive that gate.
There is no ignore entry, VEX exemption, allowed failure or changed threshold.

Before any use, ML maintainers must review the patch and downstream maintenance
plan. Required additional evidence includes PostgreSQL tracking and registry,
the complete pinned ML/serving suites, relevant Windows behavior, the actual
server image and an image/SBOM scan. Pin any eventual downstream artifact by
hash/digest and verify installed provenance in every consumer; a server-only
change does not repair a training process that creates a local FileStore.

Handling a version-based scanner finding on a genuinely patched artifact still
requires reviewed evidence and explicit validation before any exception. These
files grant none. **This candidate does not make PR #142 GO for merge.**

## Current packaging limitation

The isolated installation emits MLflow's version-mismatch warning because the
skinny distribution has a downstream revision while the full and tracing
distributions still have upstream metadata. `pip check` passes, but that warning
is not suppressed and is a remaining compatibility/release concern. Before
promotion, the ML maintainers must review a consistently identified set of
downstream distributions or another supported packaging plan. Passing the
targeted tests alone does not settle that concern.
