# Dependency security refresh - 4 December 2026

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
declarations are aligned to this version. `python-multipart==0.0.34` is added
to the training lock because mlflow-skinny 3.18.0 now requires it.

The official `ghcr.io/mlflow/mlflow:v3.18.0-full` manifest was checked. Changing
the image declarations does not update any running server or database. Review
and back up before a future server upgrade; do not mix this code fix with a
maintenance deployment.

## Local checks

- A fresh `npm ci` and `npm audit --audit-level=high` report zero vulnerabilities.
- ESLint and the TypeScript/Vite production build pass.
- All 33 frontend tests pass with the standard `npm test` command and with
  `npm test -- --maxWorkers=1`. The first parallel run hit a 1-second DOM lookup
  timeout in the forbidden-route test; the isolated test file and both complete
  reruns passed. No test or product code was changed to suppress the failure.
- Trivy 0.70.0 filesystem scan passes with `HIGH,CRITICAL`, `--ignore-unfixed`
  and exit-on-finding enabled. It scans a clean copy of the tracked working-tree
  files with the freshly downloaded database, including the patched lockfile.
  All 12 detected language targets report zero findings at this threshold.
- All 564 training/ML tests pass with MLflow 3.18.0 under Python 3.12 in an
  isolated writable checkout. The test environment uses the lock's versions and
  the standard `xgboost==3.2.0` distribution, running on CPU with bounded threads;
  CUDA execution is not covered. The initial read-only serving-image harness
  could not write test artifacts and lacked the `xgboost` distribution metadata;
  those harness issues were corrected without changing application/test code.
- The serving suite passes 36 tests with MLflow 3.18.0.
- Compose syntax validation and `git diff --check` pass. No running service,
  shared database, model registry or deployed Secret is changed by this patch.

GitHub Actions must still validate the final PR commit, including Docker browser
tests and image scans. The security gates remain unchanged.
