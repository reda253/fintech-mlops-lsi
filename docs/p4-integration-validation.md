# P4 infrastructure integration — 9 December 2026

Branch `p4-gitops-ha-rollback`, Draft [PR152](https://github.com/reda253/fintech-mlops-lsi/pull/152).
Starting merge `be0a2b9a87e4c06e7134bb64c1463cee41c6854b` includes main
`3c6fe6703f2c52f6182f7d8a0ebf6229ec1ad974`. The merge preserves the P4 work;
its only changes against the prior P4 head are PR150's MLflow startupProbe and
PR151's ML-only k6 latency metric. Neither contribution was rewritten.
All 20 checks, including SonarCloud, passed on be0a2b9 itself. That result does
not validate subsequent changes: their exact-head results are recorded in the
Draft PR and local final integration report after CI completion.

## Connectivity diagnosis and preservation

Docker Engine 29.9.2/API1.56 and explicit kind-fintech API calls now succeed.
The context authenticates as kubernetes-admin in kubeadm:cluster-admins, can
GET nodes and returns server v1.37.0. No credential, certificate or RBAC
modification was necessary. The previous 500/Forbidden errors were transient;
their precise cause is not proven. All five kind containers reported the same
10:41:01 UTC start period, consistent with a prior engine recovery, not an
action performed in this continuation. The implicit kubecontext still points
to the restore lab: commands must use their explicit intended context.

The restore node had restarted externally. Before reapplying its previously
authorized temporary stop, inspection found no Jobs/CronJobs/StatefulSets and
no pg_dump/pg_restore/psql/archive process. Only that node was stopped. Its
container and both mounts remain intact. No other node/WSL/Docker restart or
stop was performed. Shared nodes remained Ready and all eight business
Deployments remained available. PostgreSQL/RabbitMQ stayed Running, with the
original 5Gi/1Gi PVCs Bound to unchanged volume names. No data was migrated.

## New real HPA/PDB validation

`deploy/bootstrap/ha_lab.py` is opt-in and hard-bound to the existing GitOps
lab container, additionally checking its kind cluster label. It cannot select
a shared context. Metrics Server v0.9.0 public objects were exported separately
by read-only GETs, stripped of live metadata/service addresses and copied only
to the laboratory; its lab memory limit is 256Mi. No Secret was exported.

The first proposed invocation was refused by automatic approval review because
its combined read/export flow was interpreted as a possible shared mutation.
Nothing ran then. The reviewed execution boundary was strengthened: the final
harness has no shared context and accepts only the nine named public Metrics
Server objects. The subsequent lab-confined run was accepted and completed.

Actual report: `output/p4-ha-lab-20261209-01/report.json`, namespace
`p4-ha-20f27756`, result **passed**:

- Metrics API available and Metrics Server ready without restarts.
- Real CPU resource HPA at 70% scaled one synthetic workload to two available
  pods, reusing the committed production scaling behavior.
- PDB minAvailable1 reported one permitted disruption at two replicas.
- Load disabled at 11:22:09 UTC; scale-down to one observed at 11:29:00 UTC,
  retaining the full 300-second production stabilization window. This elapsed
  time includes config projection, metrics/controller delay; it is not a pure
  HPA reaction measurement.
- PDB then reported zero permitted disruptions. A server-side dry-run eviction
  of the last pod was rejected by the disruption budget; no eviction deleted it.

The synthetic sidecar is limited to 100m CPU/16Mi, expires its CPU load after
15 minutes even if the controller is interrupted, and is disabled in finally.
Fixtures and Metrics Server are retained. This validates controller/PDB
behavior on one node, not business capacity, two-worker spread, real graceful
shutdown, C5 node failure or official H1-H10 results. Existing successful D24
and NetworkPolicy tests were reused rather than repeated.

## Measured resource budget and proposed allocation

Docker total is now verified as 8163368960 bytes (about 7.60 GiB), 12 CPUs.
Windows exposes 16454352 KiB RAM; free memory was 560912 KiB before the restore
stop and 1026252 KiB afterward, with later samples fluctuating. Restored-node
working set was about 700Mi; a fixed equivalent Windows gain is not implied.
The other four kind nodes used about 5.4GiB. Shared node metrics were about
818/1537/1770Mi; existing JVM working sets ranged roughly 189–301Mi. These old
application images cannot establish safe sizing for newly implemented services.

Argo pod working sets in the lab summed to about 295Mi (controller131,
ApplicationSet25, Dex31, notifications24, Redis6, repo45, server33). This is an
observed idle sample, not a peak reservation. No .wslconfig override exists;
the WSL2 50%-default explanation remains consistent with the observed ceiling.

| Requests MiB | Minimum replicas | HPA maxima |
|---|---:|---:|
| Application/data/ML manifests | 6144 | 10368 |
| Plus candidate monitoring (1284) | 7428 | 11652 |
| Plus all permitted concurrent rolling surges (3136) | 10564 | 14788 |

These bounds exclude Argo, Kubernetes, caches, admission jobs, warm-up and
Windows. A sequential single-workload surge adds at most 384Mi requests in
the reviewed manifests; no sync-wave change was made without behavioral proof.
Details: `output/p4-audit-20261209/resource-budget-with-surge.json`.

The unapplied private proposal `output/p4-audit-20261209/wslconfig.proposed`
contains only `[wsl2] memory=10GB`. It does not change CPU/swap defaults. It is
not safe to apply merely because the file exists: host headroom must first be
cleared/measured, the team must approve downtime and the owner must authorize
the Docker/WSL restart. A 12GB cap is not justified by present Windows pressure
and does not fit the concurrent maximum budget with infrastructure overhead.
No arbitrary CPU, business replica or JVM memory reduction was made.

## Workflow, security and load integration

The actual rollback workflow now has a pull-request sandbox, read-only token,
no deployment environment or bot Secret, and Git CLI tests against temporary
local remotes. The production job is repository_dispatch-only, retaining its
protected environment and revision/promotion/race/loop guards. issues:write
is restricted to that job. No live dispatch or main rollback was triggered.
Sandbox concurrency is isolated by PR number, so a test cannot queue ahead
of a real rollback in the production promotion concurrency group.
The image workflow also scans the final rendered P4 manifests with blocking
HIGH/CRITICAL severity; no ignores or relaxed thresholds were introduced.

The k6 coordinator now writes JSON plus Prometheus remote-write with scoped
basic authentication, reviewed HTTPS origin, no embedded credentials and TLS
verification enforced. Three focused unit tests pass. Real remote delivery
remains unverified because no protected receiver is installed. Model-only
latency from PR151 is retained; transaction HTTP p95 is collected separately
from the model histogram. No official load test was executed.

## Administrator decision and team dependencies

The least-privilege solution under the current main ruleset is a reviewed Git
revert PR followed by Argo reconciliation after its authorized merge. This
does not satisfy unattended H10 timing. A dedicated token alone cannot resolve
the required PR/CODEOWNER review; no permissions or rules were modified.

If strict unattended main writes are required, an administrator must explicitly
approve a separate security design: dedicated repository-scoped GitHub App,
short-lived credentials, protected deployment environment and reviewed promotion
guard; non-fast-forward/deletion/history/check protections must remain enforced
for the App too. Tokens are not file-path scoped: a script's one-file check is
not an equivalent server-side permission boundary. Adding a broad bypass actor
to the existing all-in-one ruleset is not an approved solution. No such change
will be applied without administrator authorization and a sandbox demonstration.

Reviews were explicitly requested from reda253, hakimafiach77-commits and
omar-aouichi. Their pending inputs are in the
[deduplicated team handoff](https://github.com/reda253/fintech-mlops-lsi/pull/152#issuecomment-7549461941):
P1 business fixtures/admin policy, P5 chart94.5.0/retention/private receiver and
dashboards, Omar's rehearsal SHA-256/provenance and 2/3/4/5-replica runs after
approved model-v4 promotion. D20 remains the exact version committed in Git;
no alias-based serving change or model promotion was performed. StartupProbe
must ship with the single approved migration rollout, not an extra restart.

## T8/T9/T11 compliance

| Requirement | Classification | Evidence / remaining gate |
|---|---|---|
| T8 existing workloads, Metrics Server, probes | Implemented and validated | Shared read-only readiness; live metrics in shared and lab |
| T8 CPU70 scaling/PDB | Implemented and validated on synthetic lab | Real 1->2->1 and last-pod eviction denial; business sizing still unverified |
| T8 spread/tolerations/rolling/graceful shutdown | Implemented but unverified behaviorally | Two-worker lab/resources and real services needed |
| T8 NetworkPolicies | Implemented and validated in isolated prior test | Full cross-worker/application graph still unverified |
| T11 root/adoption/Sealed Secrets | Partially implemented | Prepared scopes/ownership-preserving strategy; shared release/keys/approval gates |
| T11 D20/config rollout | Implemented and structurally validated | Actual loaded-model rolling update pending |
| T11 D24 | Partially implemented | Two Argo recoveries acquired; real workflow sandbox added; live policy/business E2E blocked |
| T11 DevSecOps | Implemented; exact-head CI required | Prior merge20green; new workflow/config gates must pass on updated head |
| Monitoring | Blocked for full installation | Chart/render evidence reused; P5 review and physical headroom required |
| T9 transaction/telemetry/recovery tooling | Partially implemented | New RW/TLS tests pass; receiver, fixed-replica execution and H1-H10 verdicts pending |
| T9 official capacity/main/C1-C9 x3/videos | Not implemented as measured experiments | Approved window, second PC and complete telemetry required |

GO for continued Draft review. Merge remains NO-GO until exact-head CI and
required reviews/owner authorization. Shared deployment remains NO-GO until
the independent memory, policy, secrets/release and runtime gates are cleared.
