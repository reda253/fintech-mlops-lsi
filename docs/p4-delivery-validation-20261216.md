# P4 delivery checkpoint — 16 December 2026

Refs #40–#45. Validated implementation: `2e88a6e2cc15d9062f20b870a8349b8646c08048`,
branch `p4-gitops-ha-rollback`, [PR152](https://github.com/reda253/fintech-mlops-lsi/pull/152).
This report reuses successful tests; it authorizes no deployment or experiment.

## Verified evidence and its scope

The exact HEAD has **23 successful checks, two dispatch-only skips, zero
failed/pending**. SonarCloud, Gitleaks, Trivy, the rollback sandbox and HA
runtime job passed. The skipped protected jobs do not prove live activation.
The ordinary-feature revision-guard check is not a live rollback incident.

[HA job](https://github.com/reda253/fintech-mlops-lsi/actions/runs/49892549028/job/153757103195)
and [artifact 17044122212](https://github.com/reda253/fintech-mlops-lsi/actions/runs/49892549028/artifacts/17044122212):

- Fresh GitHub runner cluster, one control-plane/two workers, enforcing Calico.
  No Windows laboratory was restarted. Both original local labs remain stopped.
- Both server Pod IPs passed their baseline; three paired observations per IP
  then showed unauthorized timeout and authorized success.
- Rollout: 60 samples, zero HTTP failures, at least two available replicas.
  Nine production HA patches now separate rollout revisions using
  `matchLabelKeys: [pod-template-hash]`, fixing the observed concentration.
- Worker paused for a 120-second observation window. NoExecute taint first
  observed around 52 seconds; inferred eviction request 30 seconds after the
  taint. Two Ready replicas recovered on the survivor before resume, with zero
  HTTP failures sampled. Node UID preserved; final spread one Pod per worker.

This is a synthetic infrastructure test, **not C5 or business HA**. Its HTTP
observer enters the surviving worker through a source-preserving NodePort;
it does not prove Traefik failover or transaction integrity. The fixture uses
`minReadySeconds: 5`; production uses 10. Zero sampled errors do not establish
availability between samples or a production SLA.

The existing 9 December CPU70 HPA/PDB evidence is reused from
[the integration report](p4-integration-validation.md): real synthetic 1→2→1
scaling, one disruption allowed at two replicas, and server-side dry-run
eviction denial for the last replica. No successful test was repeated.

Private raw reports, timestamps and hashes are inventoried under
`output/p4-delivery-20261216/`; original HA files remain under
`output/p4-windows-20261216/ha-ci-2e88a6e-artifact/` and HPA/PDB evidence under
`output/p4-ha-lab-20261209-01/`. Preserve originals and download the CI artifact
before its 14-day retention expires. Two genuine browser captures, PR checks
and successful HA job steps at this SHA, are retained privately as
`pr152-checks-2e88a6e.jpg` and `ha-runtime-steps-2e88a6e.jpg` in the delivery
folder. They show CI state, not a team demonstration or an experiment video.

## Issue #41 acceptance review

| Criterion | Verified | Remaining acceptance evidence |
|---|---|---|
| Metrics Server / CPU70 HPA | Metrics available on shared cluster; synthetic scaling above | Current business workload sizing and HPA behavior under approved load |
| PDB minAvailable1 | Controller allowance and last-pod dry-run denial | Adopted workload maintenance demonstration; not protection against involuntary node loss |
| Worker spread | Initial, rollout and recovered 1/1 placement in CI | Actual adopted services, model/cache/data availability on both eligible workers |
| NetworkPolicies | Enforcing CNI and paired fixture allow/deny | Full production namespace/service allowlist matrix, including unauthorized risk/ML access |
| Rolling update / 30s tolerations | Real fixture rollout and paused-worker recovery | Business in-flight graceful shutdown, real readiness/warmup and ingress retry behavior |
| Probes/resources | Existing rendered policy checks and passing CI | Runtime behavior on validated release images; reservations are not measured capacity |
| Documented/tested/demonstrated to team | Documentation and bounded lab evidence available | Team demonstration/acknowledgment still absent; issue stays open |

### Progress deadline: documented deviation for review

Section 6.8 specifies `progressDeadlineSeconds: 120`; the application base
already used 240 in `cf73a89` (#90, 25 October), before this P4 PR. ML-HA also
uses 240. This documentation change alters neither value nor failure handling.

The retained rollout samples show the first new generation at 3.466 seconds
and two entirely new Ready/available Pods at 22.102 seconds: about **18.635
seconds between these observations**. This is the synthetic Python fixture
with `minReadySeconds: 5`, not a Java/ML cold-start distribution. It does not
establish that every production startup fits 120 seconds, nor that 240 is an
empirically optimal threshold. Existing ML migration evidence measures another
component and is not substituted for service startup evidence.

The application startup probe permits approximately 30 × 5 = 150 seconds;
production `minReadySeconds` adds 10 seconds of stable readiness. ML-service's
base startup probe instead has initial delay 5 seconds and 12 × 5 seconds;
model readiness/warmup and scheduling/image retrieval need separate evidence.
These are configured allowances, not measured durations. A blind reduction to
120 risks declaring stalled progress while an otherwise permitted Java startup
is still in progress. Kubernetes evaluates lack of Deployment progress, not a
universal wall-clock timeout for the whole rollout; successful intermediate
progress can reset its timer. See the
[Deployment API](https://kubernetes.io/docs/reference/kubernetes-api/apps/deployment-v1/)
and [startup-probe guidance](https://kubernetes.io/docs/tasks/configure-pod-container/configure-liveness-readiness-startup-probes/).

Disposition: **retain the existing bounded 240-second setting for source
review**, leave failed-rollout detection and activation gates intact, and ask
Reda/P1 to accept this explicitly documented specification deviation or request
a separately validated change. Full compliance is not claimed. No new approved
architecture decision or production cold-start result is invented here.

### Compatibility with PR154

At review, PR154 remains open at `b7e37e8e52c195ea63be8e244db84b9378f83a50`.
`git merge-tree --write-tree HEAD origin/pr154-review` returned exit 0 and tree
`09adfadd827d71659f2eaaf8a753ea884fd5ba34` against validated implementation
HEAD `2e88a6e`. This writes only synthetic Git objects; it changes no branch,
index, worktree, database or cluster. Its tree contains D65 and D66 once each.

The reviewed Audit patch adds no deployment variable, HTTP port or write API.
It retains the ADMIN-only audit GET and existing DB/Flyway roles; the added
Hikari schema `audit` agrees with D35 and the existing bootstrap. P4's deployment
references, gateway route and network allowlists therefore need no speculative
change. Audit-service tests are owned by PR154; this check does not claim a
combined build or live append-only/consumer validation. Repeat the integration
check if its HEAD changes, and validate the combined feature HEAD after the
requested ordinary merge once PR154 actually integrates. No premature service
merge or unrelated Audit source edit was made.

## Monitoring budget for P5

Current values were rendered offline with the cached chart 94.5.0, base P5
values and `deploy/monitoring/light-values.yaml`; nothing was installed.

| Component | Instances | Request MiB each | Limit MiB each |
|---|---:|---:|---:|
| Prometheus | 1 | 384 | 768 |
| Grafana | 1 | 96 | 192 |
| Grafana sidecars | 2 | 16 | 48 |
| Alertmanager | 1 | 32 | 96 |
| Operator | 1 | 48 | 96 |
| kube-state-metrics | 1 | 24 | 64 |
| Node exporter | 3 | 24 | 64 |
| Operator-generated reloaders | 2 | 24 | 48 |
| Loki | 1 | 256 | 512 |
| Alloy | 3 | 64 | 100 |
| **Subtotal** | | **1184** | **2412** |

This corrects the earlier **1284 MiB arithmetic error**, not a resource reduction.
Reloaders are an operator-generated allowance, not observed running Pods.
Admission/test Jobs lack explicit budgets in this render. Init containers,
runtime overhead, buffers/cache growth and installation peaks are additional.
P5 has not approved or runtime-qualified the candidate one-day retention.

Docker cap remains 7786.76 MiB (7.60 GiB). Windows free RAM at this checkpoint
is 2575900672 bytes, about 2.40 GiB; three shared node working sets sum to
about 4.57 GiB. These overlapping host/VM/container measurements must not be
added as independent consumption. The old deployed JVMs do not size new images.

Using the existing workload request inventory, the corrected configured totals
are 7328 MiB at minimum, 11552 MiB at maxima, and 7712 MiB at minimum plus the
largest single rolling surge. These exclude Kubernetes, GitOps controllers,
Jobs, warmup and safety margin. Minimum plus all concurrent surges is 10464 MiB.
The present allocation therefore does not admit the full campaign safely;
closing Chrome alone does not change that reservation bound. No limits,
replicas, retention, Docker configuration or P5 source were changed.

## Campaign execution and delivery gates

The shared cluster still runs local `e9a57d9` business images, has no ML
Deployment and no HPA/PDB/NetworkPolicy in `fintech`. It cannot represent the
validated release or support official capacity admission. Main/C1–C9 were not
run and no C_min/C_max, experimental median or video was fabricated.

| Order / owner | Required concrete handoff |
|---|---|
| 1 — Reda | Review publication/rollback activation pack; provision reviewed protected environments and strict revision guard, with no bypass; authorize the exact publication and later shared change separately |
| 2 — P5 + P4 | Approve chart/profile and retention, complete install/peak/steady memory measurements on the chosen host; provide trusted query/remote-write/annotation endpoints and prove targets/alerts |
| 3 — Omar + P4 | Supply exact numeric MODEL_URI, image/model/input hashes, warmup, hardware/replicas/HPA config and original raw sizing evidence; identify the independent k6 host and common tool version |
| 4 — Team | Approve a bounded campaign window, coherent backup/recovery receipts, identities and invariants, fixed min/max snapshots, rates/steps/duration and explicit fault scope |
| 5 — P4 with owners | Capacity min/max, then main ×3, then C1–C9 ×3; retain failures, independent run IDs, raw k6/SQL/metrics/logs and first successful key-run recordings; review hypotheses before closing issues |

Reuse `load-tests/run_experiment.py`, `capacity_guard.py`, `calibration.py` and
`campaign_review.py`; do not create substitute scenarios or fill missing runs
with fixtures. C9 currently admits only the stopped GitOps laboratory, so the
official protected-GitHub recovery campaign remains a known gap. D24 prepares
a reviewed rollback PR, not unattended recovery; human approval latency is part
of the measurement. No laboratory restart or shared fault is implied here.

## PR152 readiness versus project completion

GitHub currently reports **APPROVED / MERGEABLE / CLEAN**, zero unresolved
review threads and no failed or pending check. There is no observed check,
review or conflict blocker to source review. These checks belong to `2e88a6e`;
the documentation publication commit must obtain its own remote checks before
Ready-for-review transition. Ready status requests review, not merge or runtime
activation; renewed owner/CODEOWNER review is required for this final report.

PR153 is merged; PR154 remains open. The requested sequence is still to
synchronize P4 after both integrate, using a normal feature merge followed by
validation of that new HEAD. Local `main` remains unchanged. This sequencing
and explicit owner disposition of the documented 120/240-second discrepancy
remain review items, not evidence of a merge conflict with PR154.

`controller-publication` and `team-rollback` currently return HTTP404; effective
main rules have no strict required revision-check rule. These prevent secure
activation, not evidence that the fail-closed source checks failed. A main-only
publisher cannot prove post-merge dispatch from a feature branch: Reda must
explicitly decide whether these are deployment gates accepted for source merge.
No token, rule, environment, package visibility or activation flag was changed.

**Verdict:** suitable for final source review after the documentation HEAD's CI,
**not** project-complete or ready for shared deployment. Request renewed review
of the timeout deviation and the source/deployment boundary. Merge still needs
owner acceptance and the requested integration sequencing; deployment and
campaign gates do not become authorized by Ready status. Do not close #40–#45
or equate green CI with executed campaigns.
