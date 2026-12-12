# P4 validation and T8/T9/T11 compliance — 8 December 2026

> 12 December update: the historical direct-main local Git demonstrations below
> predate the protected-PR adaptation. Current production code prepares a draft
> rollback PR only. Sandbox tests now prove branch/revert preparation and simulate
> maintainer approval separately; no live protected-environment recovery is claimed.
> See `p4-omar-review-resolution.md`.

Scope: existing branch `p4-gitops-ha-rollback`, base
`aabefa6039c55b7e7326a5f082cacf318e3518e6`. Existing work was resumed and
retained. Repository main remains `2dba4b7861a6263a5442a50d6021953f8318f7cb`.
No repository commit, GitHub push, merge, shared deployment, migration or
shared chaos injection was performed. Temporary fixture repositories have
their own main branches and filesystem remotes; their pushes are local only.

## D24: implementation and actual execution

The seven interrupted files were reviewed with the existing Git rollback
guard, manifests and workflows. Validation resumed with the targeted Python
tests, image build and scans; the interrupted local Argo experiment was
diagnosed from its saved report instead of discarding its fixtures.

- `deployment_failure.py` requires the full Git revision to match both the
  Application sync and attempted operation. It detects Failed/Error operations
  and observed Deployment progress-deadline failures before PostSync.
- `failure_watch.py` uses verified Kubernetes TLS, named-resource GET access,
  and a resourceVersion compare-and-swap Lease. Pending leases expire after
  300 seconds; a sent marker suppresses repeat dispatch. Crash after HTTP
  acceptance can still duplicate delivery: the Git guards provide idempotence,
  not an unsupported exactly-once claim.
- Authenticated HTTPS repository_dispatch carries the exact failed revision.
  The bot Secret is mounted to the watcher; RBAC cannot read arbitrary Secrets.
- The protected `team-rollback` GitHub environment and dedicated bot token
  gate the workflow. It requires clean HEAD and origin/main equal to the failed
  revision, one parent, one approved promotion file, a promotion title, and an
  explicit database/artifact rollback-compatibility trailer. A normal Git push
  rejects races. Revert commits are ineligible, preventing rollback loops.
- Incident creation occurs only after a successful revert, with a revision
  identifier and workflow evidence link. No live incident or dispatch was sent.
- The PostSync Job runs the seven business assertions in `postsync_e2e.py`;
  private accounts/fixture and public target CA are mounted separately. Its
  runtime is non-root, with read-only filesystem and bounded resources.
- `team-cd` includes the hook. The watcher bootstrap has separate scoped RBAC
  and remains suspended with dispatch disabled. Immutable validation-image
  publication and its placeholder replacement are required before activation.
- Argo retry is bounded and `retry.refresh: true` admits a new Git revision;
  HPA-controlled replicas are explicitly ignored with RespectIgnoreDifferences.

### Two real isolated recovery sequences passed

`d24_lab.py` uses the existing single-node GitOps laboratory, a unique small
namespace/Application, cached frontend image, read-only local Git HTTP server,
actual Argo PostSync health Job and the real Git revert guard. No shared
application or data store is involved. Reports use UTC timestamps.

| Fault | Failed revision | Revert revision | Saved local evidence |
|---|---|---|---|
| Readiness failure before PostSync | `bea26b30bf8bbb448276902a2c98e74b20b4b34b` | `b84809a22b1a792015ecc1513101a0efd5e14124` | `output/p4-d24-lab-run-02/report.json` |
| Failed PostSync hook | `3e802810da3be483e2e6cd92f560a1f7e329a1bf` | `1a2879603e0f79e788b39dac8cf6fd823cf6bb25` | `output/p4-d24-lab-postsync-02/report.json` |

Both reports say passed and demonstrate automatic reconciliation to the revert,
Healthy status and successful PostSync. Readiness failure detection took about
42.3 seconds after promotion; recovery took about 28.7 seconds after revert.
These are mechanism timings, not official H10 user-availability measurements.

Initial attempts remain recorded: run-01 timed out while Argo retried the old
revision; postsync-01 changed only a hook, which does not cause auto-sync.
The harness now refreshes retries and changes a Deployment-template annotation
for the hook-failure promotion. No failed evidence was rewritten as success.

The Kubernetes watcher RBAC was created only in the laboratory: application
GET and named Lease update allowed, Secret GET denied; CronJob suspended.
GitHub delivery/environment/token/incident execution and the seven assertions
against actual business services remain **unverified**. Unit fixtures exercise
those assertions; the real laboratory hook verifies frontend health only.

## Tests and security evidence

Local evidence is retained under `output/p4-audit-20261208/`, outside Git.

| Check | Actual result / scope |
|---|---|
| New focused Python tests | 23 passed: detector 5, watcher 4, PostSync 4, ML config 2, manifest wiring 4, calibration 4 |
| Node profile tests | 3 passed, including rejection of unmeasured/non-finite/unbounded input |
| Existing Git rollback suite | 6 passed, reused evidence in rollback-tests.txt; includes stale/duplicate/loop/incompatible/race protection |
| Non-root runtime smoke | 4 PostSync fixture tests passed with network disabled and read-only runtime |
| Real Argo/Git integration | Both fault paths above passed; no remote GitHub execution |
| NetworkPolicy enforcement | Baseline DNS/HTTP allowed, unauthorized connection blocked, explicitly allowed client succeeded in namespace p4-netpol-953b1ca8 |
| Ruff | Targeted new Python scripts/tests passed `--no-cache --select F` |
| Workflow validation | Actionlint 1.7.12, four changed workflows passed; rollback/image run blocks checked with ShellCheck 0.12.0 |
| Kubernetes API validation | Final team-cd 36 objects, ML-HA 5 and network 17 passed server dry-run, remapped only for schema checking to an existing lab namespace; root/control bootstrap dry-runs also passed |
| Final runtime image | Built successfully, ID `sha256:0cb07f6d5b5ac3bfd82a04f88a4ce2a6699e2df83a151e9804ba30023c2f934e` |
| Image Trivy | exact-final-image-trivy.json: exit 0; zero HIGH/CRITICAL findings and zero secret findings in that scan |
| Manifest Trivy | review-config-trivy.json: final source/rendered snapshot, 21 detected configuration files, exit 0 and zero HIGH/CRITICAL findings |
| Gitleaks | review-gitleaks.json: final 67-file snapshot, 277759 bytes scanned, exit 0 and no leaks |
| k6 | Scenario inspection and profile tests passed; no real load or capacity result |
| SQL collector | Read-only query executed with synthetic run prefix; all counters zero, no generated traffic; not a no-loss proof |
| Existing P5 assets | Reused 10 passing monitoring tests and Helm chart 94.5.0 rendering; runtime monitoring not installed |

Initial image scans correctly failed on HIGH findings. The validation runtime
was changed to a digest-pinned Alpine base with available OS security updates;
no scanner ignore or severity relaxation was added. Trivy's Alpine 3.24 EOL
metadata warning remains a coverage limitation. Config scan skipped an AWS
CloudFront policy requiring a newer scanner; no AWS resource is in this scope.
A rendered ML HIGH writable-root finding was fixed in the new ML overlay:
read-only root plus bounded writable /tmp, preserving the model cache. The
non-root init now requires an already writable UID-10001 cache; provisioning
that ownership remains an operational gate, not a shared chown performed here.

No completed frontend/MLflow migration suite was repeated. No new SonarCloud
or GitHub check result is claimed for this unpushed branch. Existing controls
remain active; the new validation-image workflow additionally scans the exact
PR-head image with HIGH/CRITICAL failure and secret detection.

The snapshot hash inventory is `review-scope-sha256.json`; the complete list
of 62 changed P4 files is `modified-files-final.txt`. It covers four workflows,
the validation Dockerfile, rollback/watcher/E2E/lab scripts and tests, GitOps
root/network/control/Job definitions, HA overlays, the candidate monitoring
values, load tools/tests, one read-only SQL counter query, Makefile and P4 docs.
No business code, ML model, experimental result, application dependency or
pre-existing private output/tmp file was modified for this implementation.

### Commands used and reproducibility

Focused unit commands use `python -B -m unittest discover -s deploy/bootstrap
-p <test_filename>` for the five new bootstrap suites listed above and the
existing Git rollback suite; calibration uses `-s load-tests/tests -p
test_calibration.py`. JS: `node --test
load-tests/tests/transaction-profile.test.mjs`. Ruff used a read-only repository
mount in the existing test-runner image, `check --no-cache --select F`.

```powershell
# Completed isolated experiments; do not rerun just to reproduce this report.
python -B deploy/bootstrap/d24_lab.py --execute --output output/p4-d24-lab-run-02
python -B deploy/bootstrap/d24_lab.py --execute --fault postsync --output output/p4-d24-lab-postsync-02
python -B deploy/bootstrap/network_lab.py --execute --output output/p4-audit-20261208/network-enforcement.json

# Side-effect-free plan checked; no shared fault was injected.
python -B load-tests/run_experiment.py --name C4 --run 2 --context kind-fintech
git diff --check
```

Actionlint checked rollback.yml, p4-validation.yml, ci.yml and python-ci.yml.
ShellCheck independently checked their new rollback/image shell blocks. Trivy
image used `--scanners vuln,secret --severity HIGH,CRITICAL --exit-code 1`;
Trivy config used `--severity HIGH,CRITICAL --exit-code 1` against the reviewed
source snapshot plus five rendered bundles. Gitleaks 8.30.1 used `dir`,
`--redact --exit-code 1 --report-format json` on that snapshot. Full private
output/tmp directories were excluded from source scans and remain outside Git.

## Current infrastructure and budget

Restore laboratory: exited, two mounts retained. Its previous approximately
694 MiB container working set was removed; a fixed equivalent increase in
Windows free memory cannot be inferred. Principal: three nodes Ready, eight
business Deployments available; PostgreSQL/RabbitMQ Running, original PVC
volume names unchanged and Bound. Existing application images still reference
`e9a57d9...`, not this branch's release. Metrics Server is available.

Argo pilot and both successful D24 applications are Synced/Healthy in the lab.
Shared kind-fintech still lacks Argo CD, Sealed Secrets, HPA/PDB/network policy
adoption and monitoring. No ML workload runs there; Omar's environment must be
identified separately. The latest successful publication inspected is still
source `64b1d7d...`; a current validated immutable release inventory is missing.

Docker allocation is 7.60 GiB on the 16 GB PC. Rendered application/data/ML
requests are 6144 MiB minimum / 10368 MiB at HPA maxima. Candidate monitoring
adds 1284 MiB requests / 2412 MiB limits. Argo, system overhead and rolling
surges are additional. See [resource report](p4-resource-recovery.md).
No Docker/WSL restart, allocation change or second laboratory worker was made.

## Updated compliance: no percentage claims

| Task / requirement | Status | Evidence and remaining gate |
|---|---|---|
| T8 images/base workloads/probes/Ingress | Implemented; shared release outdated | Existing workloads healthy. Current immutable inventory and approved rollout needed |
| T8 Metrics Server | Implemented and live | Metrics returned; CPU-HPA behavior still to demonstrate |
| T8 HPA CPU70, PDB, topology, 30s tolerations, graceful rolling updates | Implemented manifests; behavior unverified | Rendered overlays/tests. Two-worker placement, disruptions and scaling need budget and approved lab |
| T8 NetworkPolicies | Implemented; isolated enforcement passed | Cross-worker and every real app/data/ML/telemetry flow still to test |
| T11 GitOps / Sealed Secrets | Partially validated | Existing pilot/sealing evidence reused; root/project/child wiring prepared. Shared keys, ownership review, secrets and release activation blocked |
| T11 D20 and ConfigMap rollout | Implemented; configuration test passed | Exact model version preserved, template changes on configuration change. Actual loaded-model rollout unverified |
| T11 D24 | Implemented; two local mechanisms passed | Secure live GitHub delivery, permissions, incident and seven real business cases pending |
| T11 DevSecOps | Local focused checks passed | Remote CI/SonarCloud on this branch unverified; no push authorized |
| T11/P5 monitoring integration | Prepared and rendered | P5 profile review, sufficient RAM, runtime targets/alerts and recovery test pending |
| T9 transaction scenario / evidence collector | Implemented; fixture/profile/inspection tests passed | Real JWT renewal, trusted Ingress, private fixture, monitoring and second generator required |
| T9 C_min / C_max | Partially implemented | Staircase/evaluation present; execution intentionally blocked until approved fixed-replica inventory and measurements |
| T9 main scenario x3 | Not executed | Calibrated capacities and all evidence prerequisites missing |
| T9 C1–C9 x3 / videos | Prepared, not complete | Bounded actions, recovery journal and local C9 available. Official runs, automated H1–H10 verdicts, host-crash recovery and videos missing |

## Safe next sequence and verdict

1. Review this local diff and publish the reviewed validation image / current
   release inventory only after authorization. Configure scoped bot and branch
   protection behavior without weakening rules. Validate remote CI afterward.
2. Agree P5 memory/retention and ML sizing from comparable raw runs. Recover
   Omar's remote migration bundle (`~/mlflow-rehearsal-20261205.tar.gz`) and its
   hash/context; champion loading/rollback evidence remains distinct from
   documented challenger loading. Do not repeat the completed migration.
3. Clear isolated two-worker budget, test real service connectivity, HPA/PDB
   behavior and ownership-preserving adoption using reviewed secrets/accounts.
4. Authorize shared adoption separately. Then establish monitoring, fixed
   replica capacity measurements, main and C1–C9 x3 with P5 and a second PC.

**GO for local review; NO-GO for claiming P4 complete, shared rollout or official
experiments.** No request to merge or deploy is implied. All fixtures and
private evidence remain preserved; output/, tmp/ and the pre-existing unrelated
MLflow rehearsal draft must not be included in the P4 commit.
