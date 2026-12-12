# PR152 — Omar review resolution, 12 December 2026

Review 6283105816 and follow-up comment 7596507842 were read through GitHub API.
This records implementation and proposals, not authorization for shared changes.

## Protected rollback and administrator activation request (#42)

`git_rollback.py` verifies the exact current promotion SHA, single parent,
single approved manifest path, promotion title, compatibility trailer and clean
checkout. It creates only `rollback/deployment-<full SHA>`, reuses a verified
existing branch/PR, refuses handled/closed PRs and stale main, and never force
pushes, writes main or merges. It opens a **draft** PR; maintainer approval,
CODEOWNER review, all required checks and reviewed merge remain mandatory.
The required revision guard also verifies the exact inverse manifest blob.
Strict up-to-date status protection is required to reject a guard made stale
by a concurrent main update. No unrelated commit is reverted or rebased.

Two activation checks run, before scheduling the environment job and after
its approval. Missing environment, empty reviewers, self-review, admin bypass,
wildcard deployment branches, absent strict revision guard, absent CODEOWNER
protection, unknown sender or missing explicit enable flag fail closed. No
administrator settings are changed by these checks. The watcher stays suspended
with dispatch disabled, as before. No live dispatch has been sent.

**Administrator authorization requested, not performed:**

1. Provision `team-rollback` with designated independent reviewers (proposed:
   Reda and Omar, subject to administrator eligibility/approval). Require an
   approval from the configured reviewer pool, prevent self-review, disable
   administrator bypass, allow deployment branch **main only**, no tags/globs.
2. Preserve all main protections and no bypass actors. Add required check
   `Rollback PR revision guard` with strict up-to-date checks, retaining all
   existing required CI and CODEOWNER review. Seed this workflow through the
   reviewed PR first; do not disable protection to bootstrap it.
3. Provision an environment-only `DEPLOY_BOT_TOKEN`: repository-scoped GitHub
   App installation token or expiring fine-grained bot PAT, Contents write and
   Pull requests write only, Metadata read, no administration/bypass access.
   Install no bot credential at repository scope. Rotate/revoke per team policy.
4. Keep `TEAM_ROLLBACK_ENABLED` unset/false during setup. Configure the exact
   trusted sender login(s) in `TEAM_ROLLBACK_ALLOWED_ACTORS` (comma-separated).
   Use a separate restricted sender credential for repository_dispatch if
   required; no secret is embedded in manifests or documentation.
5. Check API-visible environment/reviewer/branch/ruleset state, provision the
   secret, approve a non-production end-to-end activation test, and only then
   authorize explicit enabling. Required environment reviewers and CODEOWNER
   reviewers are separate protections. Approval is not permission to merge a
   stale PR. Bot credential use is confined to the protected job.

Omar has agreed to the protected-PR orientation in his follow-up. Full team
agreement is still requested by review. D24 now documents the human approval
boundary; unattended automatic recovery is not implemented or claimed.

## Promotion paths and ML scope (#40, #41)

The two overlay paths deliberately have different roles:
`team-cd -> ha -> team-release -> team -> apps`. Only the leaf
`team-release/kustomization.yaml` is eligible for a promotion/revert; the Argo
Application consumes `team-cd` so HA and PostSync policies remain present.
The integration test verifies this chain. Rolling back the whole team-cd tree
would incorrectly revert availability/E2E policy alongside an image promotion.

`ml-ha` is **not** referenced by the current GitOps root or team pilot. ML
remains outside shared adoption pending the single authorized migration and
P2/P3 validation. Rendering it in CI is preparation, not a deployed ML service.
D20 continues to pin serving to an exact numeric model version in Git.

## Monitoring with P5 (#41, #43)

`deploy/gitops/monitoring/bootstrap` wires kube-prometheus-stack chart 94.5.0
to P5's existing base values followed by P4's light values using Argo multiple
sources. It is manual, has no automated sync, and is deliberately **absent from
root children**. No monitoring resources were installed. P5 review of the
merged values, dashboards, scrape targets, RBAC/CRDs and image scans is required
before activation. No P5-owned values or resource limits were changed.

After authorization/capacity confirmation, render and scan the merged chart,
measure actual memory, scrape success, metric freshness and
`container_cpu_cfs_throttled_periods_total / container_cpu_cfs_periods_total`,
confirm dashboards and alerting, then approve the controlled benchmark matrix.
The light profile is not runtime validated merely because its chart renders.

Node discovery now uses `node load-tests/run-tests.mjs`: an explicit two-file
inventory, no shell glob, individual Node execution and failure propagation.
Missing, renamed or unreviewed extra `.test.mjs` files fail the inventory check.

## MLflow evidence, v4 and proposed migration window

Reported archive/member hashes and evidence boundaries are recorded in
`postgres-backup-restore.md`; the remote private bundle was not found locally.
Independent archive integrity remains unverified. December 5 migration and
challenger tests remain documented successes, not rerun. December 10 champion
v1 evidence does not prove loading after shared migration. Only smoke-model
rollback has been exercised; production fraud-detector rollback has not.

Proposed window: **13 December 2026, 09:00–10:00 Africa/Casablanca**, pending
Omar, P2/P3, P5 and deployment-owner confirmation. This is not a scheduled or
authorized migration. Include the already merged startupProbe in the one
MLflow 3.18.0 rollout; do not restart the live pod merely to add the probe.

Before cutover: confirm source cluster, PostgreSQL 17.11 compatibility, full
image digests and artifact root; coordinate writers; obtain a fresh coherent
DB/artifact pair outside the PVC; hash both and manifest; verify artifact URI
access, owners/ACL recovery coverage and restore instructions. Agree on RPO,
write freeze and recovery approval. Never overwrite the original during a test.
After approval: observe startup/migration duration, schema/count parity,
registry/artifact accessibility, exact version URI, model loading/inference,
health and rollback readiness. Restoring DB+artifacts and the previous image
is the server recovery plan; Alembic downgrade is not supported.

Proposed v4 source is the existing candidate SHA256
`aa1565caf7fed3af833a5613fd76416b6489c9a9f31ee8c523d65e5d9113da33`.
Only after migration and P2/P3 validation: register PROVISIONAL with no alias;
do not serve or promote it until D52 gates and a reviewed exact-version Git
change authorize `models:/fraud-detector/4`. No model registration, alias or
serving configuration was changed by this work.

## Performance and remaining gates

All eight reported measurements and their known threshold failures are in
`p4-pr150-pr151-sizing-review.md`. Raw evidence is remote and unverified locally.
Keep current HPA and CPU limits. Proposed campaign requires explicit warm-up,
three repetitions at each 2/3/4/5 replicas, identical inputs/resources and host,
load-generator CPU, achieved throughput, throttling and metric-age evidence.
Report every run plus median and min–max. ML throughput is not transaction
throughput; three replicas are not proven to sustain 200 rps consistently.

Secure controller image and lab evidence from December 9 is retained in
`issue40-controller-validation.md`. Refresh relevant scans before publication;
no image publication/shared installation follows implicitly from PR approval.
Issue #40 shared adoption/auto-CD, #41 shared HA and monitoring validation,
#42 protected live recovery, and #43 controlled capacity/chaos campaigns remain
open. PR152 stays Draft pending blocker resolution/review and actual remote CI.

## Local validation checkpoint (12 December)

- 42 Python checks pass: rollback Git/PR sandbox 8, activation/revision policy
  12, manifest wiring 7, D20/ConfigMap renders 2, failure detection 5, watcher
  deduplication 4, PostSync contracts 4. Git transport required the unsandboxed
  Windows execution context because the sandbox denies MSYS named objects;
  fixtures remained local temporary bare repositories only.
- Node: the required two files execute 9 + 3 passing tests. A deliberately
  renamed/missing-file fixture fails discovery as expected.
- Actionlint and Ruff F checks pass. Git diff whitespace checks pass. Gitleaks
  on the selected source/doc changes finds no secrets.
- Monitoring Helm 94.5.0 plus base/light values renders 115 resources. An
  isolated Helm repository cache was needed because the existing global cache
  references a missing Traefik index. No shared Helm configuration was changed.
  Rendered kinds were compared with the explicit AppProject whitelist, including
  its test Pod. Runtime memory, scraping and alerting remain unverified.
- Refreshing Trivy's DB found new CVEs in the December 9 Argo candidate:
  CVE-2026-136270 (glibc 2.43-2ubuntu2.7 -> 2.43-2ubuntu2.8), and
  CVE-2026-116591 (embedded compress 1.19.1 -> 1.20.2). Targeted corrections
  are in the new Argo security2 candidate; Git LFS's 643 tests pass again and
  the final image's glibc version/client/offline LFS round trip pass. Final
  security2 Trivy scan exits 0 with zero HIGH/CRITICAL and secret findings.
  Laboratory rollout passes: seven Argo components ready, all five Applications
  Synced/Healthy, original resource UIDs and secret hashes unchanged.
- Fresh Redis, Dex and Sealed Secrets image scans exit 0 with zero
  HIGH/CRITICAL and secret findings. No scanner exception is used.
- Read-only GitHub inspection still returns 404 for team-rollback. Main has
  reviewed/CODEOWNER PR protection but no required strict revision guard yet.
  No environment, ruleset, bot secret or enable variable was configured here.
