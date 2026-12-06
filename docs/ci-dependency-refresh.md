# Frontend and MLflow security refresh — 6 December 2026

## Root cause

The supplied `CI / Security scans (pull_request)` log fails its Trivy filesystem
scan on MLflow `3.17.2`, affected by `CVE-2026-53995` (HIGH). The upstream
advisory lists `3.18.0` as the first fixed release. This issue upgrades to the
official release and leaves the Trivy gate unchanged; it adds no ignore,
VEX entry, reduced threshold, or allowed failure.

The frontend `npm ci` audit also failed because the lockfile selected vulnerable
versions of `cross-spawn`, `react-router`, `vite`, and `ws`. A later lockfile-only
refresh fixed those issues. A final nested `minimatch` low-severity advisory was
also fixed in the lockfile (`11.0.9` to `11.0.10`). React itself and
`package.json` were not changed.

References: [MLflow security advisory](https://github.com/advisories/GHSA-wqmh-qccw-pqwf),
[MLflow 3.18.0 release](https://github.com/mlflow/mlflow/releases/tag/v3.18.0).

## Dependency and image changes

- `ml/requirements.txt`, `ml/requirements.lock.txt`, and
  `ml-service/requirements.txt` now use MLflow `3.18.0`.
- Updated vulnerable locked transitives: `certifi 2026.10.18`, `Pillow 13.0.0`,
  `pyasn1 0.6.5`, and `python-multipart 0.0.34`.
- Compose and Kubernetes MLflow server images now use the official
  `ghcr.io/mlflow/mlflow:v3.18.0-full` image.
- The model registry's embedded serving requirement is pinned to
  `mlflow-skinny==3.18.0`.
- The frontend lockfile refresh resolves the reported advisories and the
  minimatch follow-up without changing `package.json` or React versions.

No business logic, model files, experimental results, deployed services, live
database, PVC, or registry data were changed.

## Local validation performed

- Frontend: `npm ci` reports zero vulnerabilities; `npm test` passes all 33
  tests; lint and production build pass; the frontend Docker image builds.
- ML service: Docker image builds and `pip check` reports no broken
  requirements; all 36 service tests pass.
- ML pipeline: image builds; `pip check` passes; 560 tests passed in the full
  run, then the four tests initially affected by temporary test-runner setup
  were rerun with the corrected isolated runner and all four passed. The test
  source was not modified to work around that harness issue.
- Integration rehearsal used disposable PostgreSQL and MLflow 3.18.0
  containers: database migrations, tracking, artifact upload/download, model
  registration, the `champion` alias, and prediction through the configured
  `MODEL_URI` all passed. These containers and their temporary storage were
  removed afterward; no shared data was used.
- Trivy 0.70.0 filesystem scan on a clean tracked-file checkout: zero HIGH or
  CRITICAL vulnerabilities and zero secret findings, with the CI severity and
  ignore-unfixed settings. The separate Python lock scan also reports zero
  HIGH/CRITICAL vulnerabilities. The final frontend lock passed npm audit
  (363 dependencies, zero findings across all severities).
- Image scans passed at the CI CRITICAL threshold, including unfixed issues,
  for the frontend, ML service, official MLflow server and ML pipeline. Trivy
  scanned Debian 13.8 and the installed Python packages in the pipeline image
  (ID 11bbfddbe4c3), with exit code 0.
- Gitleaks 8.24.3 found no leaks in the source snapshot. A separate run scanned
  127 commits through the original fix commit, 6d30a05.
- Compose configuration, Kubernetes Kustomize rendering, load-test Python
  tests (13), Node contract tests (9), and `git diff --check` pass.

These are local results, not a claim that GitHub has run the final PR revision.
SonarCloud and the 18 remote GitHub checks have not yet been verified for this
working tree. Ruff passed on a Git archive extracted on Linux.

## Deployment caution

MLflow 3.18.0 includes database migration changes. Before any shared deployment,
back up the MLflow metadata database and artifact storage, rehearse the upgrade
on a restored copy, then run the 3.18.0 `mlflow db upgrade <database-url>` as a
planned maintenance step before starting the new server. Confirm tracking,
artifact access, model registration, the `champion` alias, and `MODEL_URI` on
the restored copy first. Do not downgrade the database after the migration;
restore the backup if rollback is needed. This issue does not apply that
migration to a shared or production database.

## Review status

Local checks support the dependency update, but final remote verification is
still required. **Merge verdict: NO-GO until all required GitHub checks and
SonarCloud pass on the final PR commit and the migration rehearsal is accepted.**

Suggested commit message: `fix(security): upgrade MLflow and refresh vulnerable locks`
