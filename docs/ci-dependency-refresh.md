# Frontend dependency security refresh - 4 December 2026

The supplied failing run on commit `9d70013` has two independent causes:
the frontend npm audit and the repository Trivy filesystem scan. The latter
also detects MLflow, so updating only JavaScript cannot fix both jobs.

## Frontend

`npm audit fix --package-lock-only --ignore-scripts` updates compatible locked
versions without a forced major upgrade:

| Package | Before | After |
|---|---|---|
| cross-spawn | 7.0.6 | 7.1.2 |
| react-router / react-router-dom | 7.18.4 | 7.18.7 |
| vite | 6.4.4 | 6.4.6 |
| ws | 8.22.0 | 8.23.1 |

React Router's nested set-cookie-parser also moves from 2.7.2 to 2.7.3.
The existing package.json ranges support these versions. No overrides, audit
exemptions or severity changes are introduced.

## MLflow

The [revised MLflow advisory](https://github.com/advisories/GHSA-wqmh-qccw-pqwf)
requires 3.18.0 for CVE-2026-53995. The training/runtime clients and server image
declarations were initially upgraded and tested on this branch, but the user
requested retaining MLflow 3.17.2. The ML requirements, lock and server image
declarations are restored to their pre-patch versions; the extra multipart pin
introduced only for 3.18.0 is also removed. The frontend corrections remain.

No running server or database was upgraded or downgraded. The existing Trivy
gate remains unchanged and is expected to reject MLflow 3.17.2. This frontend
patch therefore does NOT resolve all repository security findings. A future
MLflow change must be coordinated with the ML owners and backed up before
deployment; no exception or suppression is introduced here.

## Local checks

- A fresh `npm ci` and `npm audit --audit-level=high` report zero vulnerabilities.
- ESLint and the TypeScript/Vite production build pass.
- All 33 frontend tests pass with the standard `npm test` command and with
  `npm test -- --maxWorkers=1`. The first parallel run hit a 1-second DOM lookup
  timeout in the forbidden-route test; the isolated test file and both complete
  reruns passed. No test or product code was changed to suppress the failure.
- Historical validation of the withdrawn 3.18.0 candidate: Trivy 0.70.0 passed
  with `HIGH,CRITICAL`, `--ignore-unfixed`
  and exit-on-finding enabled. It scans a clean copy of the tracked working-tree
  files with the freshly downloaded database, including the patched lockfile.
  All 12 detected language targets reported zero findings at that threshold.
  That result does not apply after restoring MLflow 3.17.2.
- Historical validation only: all 564 training/ML tests passed with MLflow 3.18.0 under Python 3.12 in an
  isolated writable checkout. The test environment uses the lock's versions and
  the standard `xgboost==3.2.0` distribution, running on CPU with bounded threads;
  CUDA execution is not covered. The initial read-only serving-image harness
  could not write test artifacts and lacked the `xgboost` distribution metadata;
  those harness issues were corrected without changing application/test code.
- Historical validation only: the serving suite passed 36 tests with MLflow 3.18.0.
  These 3.18.0 Python suites were not rerun for the restored 3.17.2 declarations.
- Compose syntax validation and `git diff --check` pass. No running service,
  shared database, model registry or deployed Secret is changed by this patch.

GitHub Actions must still validate the final PR commit, including Docker browser
tests and image scans. The security gates remain unchanged.

## DevSecOps review of the retained 3.17.2 candidate

Audit date: 4 December 2026. Reviewed PR #142 head `c794776`, compared with
`origin/main` at `60cb415`. The working tree initially contained only the user's
untracked `output/` and `tmp/` directories. The PR's effective diff is limited to
the frontend lockfile and two documentation files. ML requirements, server image
declarations, package.json, Dockerfiles and security workflows match the base.
No application logic, model, experimental result or deployed resource is changed.

### Vulnerability disposition

| Package / advisory | Severity from supplied report | Retained version | Disposition |
|---|---|---|---|
| cross-spawn: GHSA-ghv9-86vm-4v8m, GHSA-m6qr-m48x-3xhh | CRITICAL (package aggregate) | 7.1.2 | Corrected; fresh npm audit has no finding |
| react-router: GHSA-2rq8-3rm6-2w8f, GHSA-qhgm-jj2j-75wj | HIGH | 7.18.7 | Corrected; fresh npm and Trivy have no finding |
| ws: GHSA-37g9-w4hg-h9qr | HIGH | 8.23.1 | Corrected; fresh npm audit has no finding |
| vite: GHSA-8g5g-mxqh-grgj | MODERATE | 6.4.6 | Corrected; fresh npm audit has no finding |
| mlflow: CVE-2026-53995 / GHSA-wqmh-qccw-pqwf | HIGH | 3.17.2 | OPEN; Trivy exits 1; advisory lists 3.18.0 as patched |

The scanner's `fixed` status means that a corrected version is available, not
that the installed 3.17.2 package is fixed. The revised advisory's affected
version range and the scanner agree; this is not treated as a false positive.

React and React DOM stay at their existing locked versions. There is no forced
major upgrade, new override, ignore entry, reduced threshold or allowed failure.
The nginx runtime does not ship node_modules, but compiled frontend code and
Windows developer/build tooling still need the corrected dependency graph.

### MLflow 3.17.2: exposure and compatible options

The upstream advisory concerns path traversal / arbitrary metadata file writes
through crafted trace identifiers in the FileStore tracking backend. It does
not establish that every deployment using this package is exploitable.

Evidence from the repository, not proof of live configuration:

- Compose explicitly selects a PostgreSQL backend and a separate artifact
  destination. Its port 5000 mapping is not restricted to loopback by default.
- Kubernetes obtains its backend URI from `mlflow-db`; its actual value was not
  read. The MLflow Ingress manifest declares TLS but no authentication middleware.
- Allowed-host and CORS settings are present. They do not replace authentication,
  authorization or the upstream trace-ID validation fix.
- Artifact filesystem storage is distinct from the FileStore tracking backend.
  The existence of `/mlartifacts` alone proves neither use nor avoidance of
  the vulnerable backend.

Compatible compensating measures to review with the ML owners:

1. Confirm every served tracking backend is PostgreSQL/SQLAlchemy, with no
   fallback to a FileStore directory. Record sanitized evidence without printing
   connection credentials. Do not migrate any existing store as part of this PR.
2. Restrict the service to trusted clients, enforce authentication/authorization
   at a reviewed ingress/proxy, and restrict direct access to port 5000. Where
   tracing is unused, evaluate blocking trace ingestion routes at that same
   boundary, including tests that direct access cannot bypass it.
3. Run with least filesystem privileges, restrict writable directories, retain
   backups and review trace-ingestion/access logs without exposing secrets.

These measures reduce exposure; they do not patch the installed package and
must not make this Trivy finding disappear. Their live effectiveness has not
been demonstrated by this audit, and no deployment change is applied here.

The advisory lists no patched 3.17.2 distribution. Keeping the 3.17.2 release
line while repairing the code would require a separately reviewed internal
backport of the relevant upstream fixes (including validation in
[MLflow PR #26979](https://github.com/mlflow/mlflow/pull/26979)), with explicit
build identity, patch provenance/SBOM, and regression/security tests. This audit
does not claim such a backport is complete or proven compatible. Changing only
the version string would not constitute a correction. Version-based scanners
may still require reviewed evidence for a genuinely patched internal build.

**No security exception is approved or implemented.** Any proposed exception
requires explicit team validation of the exact CVE/package, scope, owner,
expiry date, live compensating evidence and remediation plan before it is
implemented. Retaining 3.17.2 alone is not that approval.

### Actual validation of c794776

| Check | Observed result / scope |
|---|---|
| Fresh local npm audit JSON | Zero vulnerabilities, including development dependencies |
| Local ESLint, Vitest, TypeScript/Vite | PASS; 33 tests |
| Local frontend Docker build | PASS; `fintech-frontend:security-audit-c794776`, its own fresh npm ci reports zero vulnerabilities and its 33 tests pass |
| Local frontend image Trivy | PASS, exit 0 at CRITICAL with no ignore-unfixed exemption; 70 Alpine packages scanned, zero findings at this threshold |
| Local isolated frontend startup | PASS; UID 10001, read-only filesystem, no network/ports, `/healthz` returns UP; temporary container removed |
| Local Gitleaks 8.24.3 | PASS; two PR commits, no leaks; existing historical false-positive entries unchanged |
| Local Trivy 0.70.0 fs | FAIL, exit 1; one HIGH MLflow finding, frontend zero; same severity/ignore-unfixed policy as CI |
| GitHub CI for c794776 | Frontend Docker build, critical image scan, browser/proxy/SSE and Kubernetes integration PASS; security job FAIL at Trivy, Gitleaks PASS |
| SonarCloud Java for c794776 | PASS via Maven quality-gate wait; Java scope only, not proof of frontend/Python coverage |
| Python suites at this head | Not rerun for retained 3.17.2; the successful 3.18.0 runs above are historical and not evidence for this candidate |

Trivy scanned a clean copy of tracked working-tree files rather than private
local datasets/build artifacts. Its POM unresolved-version warning limits Java
dependency coverage; zero findings is not a complete transitive-dependency audit.
The image scan warns that Alpine 3.24 is missing from this Trivy version's EOL
list; lifecycle status is not proven by that scan. The Docker build also reports
`SecretsUsedInArgOrEnv` for `VITE_AUTH_MODE`: inspection shows this is a public
`demo`/`jwt` enum validated by the Dockerfile, not a credential. No rule is
disabled. ESLint deprecation and bundle-size warnings remain non-blocking.
Remote proof:
[CI](https://github.com/reda253/fintech-mlops-lsi/actions/runs/47377772019),
[SonarCloud Java](https://github.com/reda253/fintech-mlops-lsi/actions/runs/47377771879).
The previous successful main Python CI
[run at 0a6f4d6](https://github.com/reda253/fintech-mlops-lsi/actions/runs/46157209990)
is baseline evidence only, not a run of this PR's final head.

**Merge verdict: NO-GO for a fully remediated security PR.** Frontend correction
is validated; the retained MLflow HIGH finding remains open. A new exception,
backport or deployment configuration must be reviewed on its own merits, not
silently added to turn CI green. Argo CD work remains outside this issue.

### Isolated 3.17.2 backport feasibility study — 4 December 2026

A disposable Linux/Python 3.12 container was used to assess the upstream fix
without changing the repository's MLflow pins, deployed servers, shared
databases, models or experimental results. The experiment installed the
official `mlflow`, `mlflow-skinny` and `mlflow-tracing` 3.17.2 packages in a new
venv. Other dependencies were resolved for this experiment, not installed from
the project's ML lock; these results do not prove compatibility with that lock.
The container's network was disconnected before running the tests.

Upstream material was downloaded from the immutable MLflow commit
[`d64cc8b673f71d29d93a7845fc179946ad56a881`](https://github.com/mlflow/mlflow/commit/d64cc8b673f71d29d93a7845fc179946ad56a881).
Its `file_store.py` supplied the two path validators, and its
`test_file_store_trace_id_validation.py` supplied the regression suite.
The prototype added those validators to the installed 3.17.2 FileStore and
called them before trace creation, before any deletion in a trace-ID batch,
and before constructing an assessment path. It did not replace the entire
FileStore implementation or alter version metadata.

| Local study check | Actual result |
|---|---|
| Official 3.17.2, upstream regression suite | 41 tests: 33 failed, 8 passed, no collection errors or skips |
| Patched study copy, same upstream suite | All 41 passed |
| Synthetic run creation, parameter/metric logging and retrieval | 2 passed: FileStore and SQLite/SQLAlchemy |
| Combined patched run | 43 passed, exit 0, 2 deprecation warnings |

Of the 33 baseline failures, 27 explicitly reported that an expected
`MlflowException` was not raised. The others raised unsuitable filesystem or
validation errors. The before/after comparison is evidence for the tested
security behaviors, not a claim that the entire MLflow package is now secure.

Study provenance:

- Base image ID: `sha256:0f1c6fba55f16c38ddc87ab3d6fdc14eaaab773e533a3d140874285dc83be28a`.
- Downloaded upstream source SHA256: `b38400c354638b10a00b41e0809d057b80651449adaccade923de681b33f1698`.
- Downloaded upstream test SHA256: `2376f79d2404d5ecfc75113dccf5529bb53442ced9549ba5cdf9b6d0d83bb2af`.
- Installed original FileStore SHA256: `241a855c38aa070e97a850d5ec19a5a8b0252616c50c3b1fd568263c8cb5f074`.
- Patched study FileStore SHA256: `86550bd3611b5864512833ea21574280576769d5d873a052e90fea42398afed4`.
- Study diff SHA256: `aa4627ca90b8046dac89bf4137049c0f9febb1260e5fb791302ab897f58ecb67`.

Local-only scripts, source copies, JUnit reports, logs, environment freeze,
provenance and the prototype diff are under
`tmp/mlflow-backport-study-20261204/`. They remain outside the PR. The disposable
container is removed after collecting results; it is not an image release.

**Next reviewable step:** coordinate with the ML maintainers on a reproducible
internal build that applies this patch with verified input hashes and a distinct
build identity. Review licensing/provenance, then validate the project's pinned
dependencies, ML/serving suites, PostgreSQL tracking and registry operations,
Windows behavior where relevant, and the actual server image. The study does
not cover those checks, HTTP endpoint integration or the whole upstream suite.

No wheel or server image has been published, no production patch has been
installed, and no new scan result is claimed for an internal package. Version
based scanners may still identify 3.17.2 after a genuine backport; handling that
requires reviewed evidence and explicit validation before any exception. No
suppression, VEX exemption or severity change was introduced. The repository's
official 3.17.2 dependency and Trivy blocker remain, so the merge verdict stays
**NO-GO**.

### Reproducible local candidate — 4 December 2026

The follow-up in [deploy/images/mlflow](../deploy/images/mlflow/README.md)
contains the reviewed-input manifest, a minimal upstream-derived patch, Apache
license/attribution, a standard-library wheel builder and candidate tests. It
does not change any project dependency pin, workflow, Dockerfile or deployment.
The builder never downloads, installs, publishes or exempts a package.

The candidate is explicitly identified as
`mlflow-skinny==3.17.2+fintech.security.1`, based on official 3.17.2. It repairs
the FileStore implementation in that distribution. It preserves the upstream
Python version string and identifies the downstream artifact in package
metadata, installed provenance and regenerated RECORD hashes. `mlflow` and
`mlflow-tracing` remain official 3.17.2. The final local artifact SHA256 is
`09b5c57069d8356fa7af4966453ac3043a47782564b1e27ec915cfda09fcafeb`.

Actual final-candidate checks:

- Ten builder/integrity tests pass, including rejection of altered inputs,
  context drift, unsuitable signatures and unexpected output hashes.
- Windows Python 3.13 and Linux Python 3.12 builds produce identical wheel bytes
  and the artifact SHA256 above.
- Installation into an isolated Linux Python 3.12 venv succeeds. Dependencies
  actually installed are constrained by `ml/requirements.lock.txt`;
  `pip check` reports no broken requirements. This is not the entire ML lock
  installation or the full ML/serving suite.
- With the container network disconnected, all 44 candidate tests pass: the
  41 official FileStore regressions, two synthetic FileStore/SQLite run checks,
  and installed candidate identity/provenance/source verification.
- Two warnings remain visible: MLflow detects the downstream skinny version
  differing from its other packages; SQLAlchemy warns about the `noload`
  strategy. Neither warning is suppressed. The MLflow packaging warning is an
  outstanding release/compatibility concern requiring a consistent downstream
  packaging plan with the ML maintainers.
- Gitleaks scanning the clean repository/candidate snapshot reports no leaks.
  Trivy filesystem scan retains the CI's HIGH/CRITICAL threshold and exits 1
  on the same sole MLflow finding in the unchanged `ml/requirements.txt`.
  Its Java/Python coverage warnings still apply. This is not an image scan of
  a deployed or production-ready downstream build.

Final local reports, artifact files and environment freeze are under
`tmp/mlflow-candidate-20261204/`, outside Git. The test container is removed
after evidence collection. PostgreSQL/registry, complete ML/serving, Windows
runtime and real server-image validation remain outstanding. No new SonarCloud
run is claimed for these local files. **NO-GO remains the merge verdict; this
candidate is for review, not adoption or a security exception.**
