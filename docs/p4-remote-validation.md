# P4 review and remote validation — 9 December 2026

This is the initial December 9 checkpoint. See the newer
[integration validation](p4-integration-validation.md) for the main merge,
recovered API connectivity, HPA/PDB test, workflow sandbox and team handoff.

Branch: `p4-gitops-ha-rollback`. Base: `aabefa6039c55b7e7326a5f082cacf318e3518e6`.
The owner authorized local commits, feature-branch push, Draft PR creation and
targeted CI fixes. Merge, shared deployment, migrations, Docker/WSL restarts
and additional workload stops remain unauthorized.

## Evidence retained and final review

The [8 December report](p4-d24-validation-report.md) remains the historical
record for two real Argo/Git recoveries, NetworkPolicy enforcement, runtime
image/configuration Trivy, Gitleaks and the original focused tests. Those tests
were not repeated just to refresh their dates. No runtime-image source changed
after its successful scan. New focused validation on 9 December:

- Git guard: **7 tests passed**, including a real second clone advancing a
  filesystem remote after validation; the rollback push is rejected and the
  teammate's remote commit is retained.
- Capacity evaluation: **6 tests passed**. Impossible negative latency/error
  or out-of-range check rates cannot qualify; all-passing test steps are
  explicitly a lower bound, not proof of a measured saturation ceiling.
- Existing RBAC is limited to named Application/Deployments/Lease, without
  Secret GET or wildcard verbs. Dispatch remains disabled and CronJob suspended.
- The image workflow has read-only contents permission; incident creation uses
  issues:write only in the rollback workflow. No security ignore, weaker scan
  threshold, production credential or model behavior change is introduced.
- Remote CI's Repository checks run the Git fixture suite on a hosted runner.
  This is the safe remote rollback sandbox: only temporary local bare remotes
  are mutated; no live repository_dispatch or main rollback is triggered.

Final commits and remote results are linked from the Draft PR validation report.
The PR and checks must be inspected at their exact latest head before approval;
prior PR checks do not validate this branch. No merge is authorized by this file.

## Branch protection is an explicit D24 activation blocker

The active repository ruleset `24546034` applies to the default branch and
requires one approving review, a CODEOWNER review and linear history; it forbids
deletion and non-fast-forward updates. Its API response declares no bypass
actors. Legacy /branches/main/protection is not the source of these rules.

Consequently a dedicated token is not proof that direct bot pushes to main
will work. No bot write was attempted and no protection was weakened. The
current rollback implementation fails on a rejected normal push; a shared
automatic recovery must not be claimed until the team approves and verifies
its authorization model. A review-mediated revert PR preserves the current
rules but is not fully automatic recovery. Any alternative requires a separate
architecture/security decision and explicit owner authorization.

## Current infrastructure differs from the prior successful lab checkpoint

Read-only checks on 9 December returned Docker API 500 for /info and Kubernetes
Forbidden for the principal context. Later Docker statistics/inspect returned
partial information, including a running restore node with both mounts. The
previous checkpoint had that node stopped. No restart/stop was performed in
this continuation; the cause of this external state change is unverified.
Do not infer a healthy cluster or preserved live availability from yesterday's
checks. New Docker/Kubernetes behavioral tests are blocked on environment
availability; the saved successful reports remain valid for their old context.

Windows samples ranged from 530916 to 1427344 KiB free physical memory, against
16454352 KiB OS-visible memory. No .wslconfig exists. Previous verified Docker
capacity was 8163373056 bytes; current /info failed, so it was not remeasured
successfully. Per-container ~93–160 MiB partial readings during these errors
are not a reliable complete steady-state Kubernetes budget.

A 10 GB WSL cap would increase the current configured ceiling, not create
physical memory. Current host headroom does not justify applying it or 12 GB.
No settings file was written. Minimum workload requests remain 6144 MiB,
maximum 10368 MiB, plus monitoring 1284 MiB requests / 2412 MiB limits. Rolling
surges, model warmup/cache, Argo and system overhead add usage. The 94.5.0 light
monitoring overlay remains a P5 review candidate; no retention/PVC/live limit
was changed to force a fit. See [budget](p4-resource-recovery.md).

## Current team inputs

- PR150 is open at `94bc81dd004c6ca3f1036bbd0f74b07ff30fbec9`: 17 checks successful.
- PR151 is open at `e727c981b8b6d1c8526f47175edd9df29885d985`: 19 checks successful.
  Their implementation files do not overlap the prepared P4 changes. Neither
  PR was merged here; its changes must be included in a separately approved
  release when merged. Do not duplicate their startupProbe/model Trend work.
- Omar: provide the SHA-256 of `~/mlflow-rehearsal-20261205.tar.gz`, source
  context/image/backup manifest, explicit champion-loading and rollback evidence,
  plus comparable 3/4-replica runs and raw 2/5 results at fixed 200 rps. Existing
  December 5 migration/challenger evidence is reused, not repeated.
- P5: review chart 94.5.0/light profile, memory/retention, dashboards/alerts,
  private API endpoints and second-generator experiment capture. No private
  messages were sent automatically; these requests are part of the PR handoff.

## T8/T9/T11 status and gates

| Requirement | Classification | Remaining validation |
|---|---|---|
| T8 base images/workloads/probes/Ingress | Implemented and validated at prior shared checkpoint | Current environment unavailable; approved fresh image inventory/rollout |
| T8 HA overlays, CPU70 HPA, PDB, topology, 30s tolerations | Implemented but unverified behaviorally | Two-worker lab, scheduling, scale-up/down, graceful shutdown and rolling observation |
| T8 NetworkPolicies | Implemented and validated in isolated single-node test | Real application/DNS/data/ML/monitoring flows across workers |
| T11 root GitOps, Sealed Secrets/adoption | Partially implemented | Current release/secrets, stable keys, field ownership and shared adoption approval |
| T11 D20 model/config rollout | Implemented and validated structurally | Real loaded-model rolling update |
| T11 D24 | Partially implemented end-to-end | Two local recovery paths passed; hosted Git guards prepared. Live delivery, bot authorization and business PostSync still blocked |
| T11 DevSecOps | Implemented; branch remote validation tracked in PR | Exact-head CI, SonarCloud and reviewer approval |
| Monitoring runtime | Blocked | Environment, memory and P5 review; render/unit evidence already acquired |
| T9 scenario/orchestration/collectors | Partially implemented | Safe fixture/plan checks passed, real JWT/load/recovery and automatic H1–H10 verdicts pending |
| T9 capacity/main/C1–C9 x3 and videos | Not implemented as measured experiments | Approved window, fixed replicas, monitoring and second PC; no disruptive runs authorized |

The Draft PR is suitable for code review without waiting for shared deployment.
Merge readiness depends on exact-head remote checks and required review.
Shared deployment remains **NO-GO**, independently of green CI, until the
environment, memory, D24 permissions, image/secrets and runtime gates are cleared.
