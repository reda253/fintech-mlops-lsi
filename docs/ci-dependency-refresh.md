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
