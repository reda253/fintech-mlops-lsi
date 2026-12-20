# P4 technical validation — 14 December 2026

Refs #40, #41, #42, #43, #44. Feature branch `p4-gitops-ha-rollback`, Draft PR152.
This checkpoint extends `3d86b698cd08ec586a5a315c41ead386f6260b65`.
It does not authorize publication, shared adoption or fault injection.

## Implemented and checked

### HA / T8 / #41

The nine HA Deployment patches now explicitly honor node taints and affinity
when calculating topology skew, with `minDomains: 1`. Strict `maxSkew: 1`,
`DoNotSchedule`, control-plane exclusion and 30-second NoExecute tolerations
are preserved. The default taint policy is Ignore; counting an unavailable,
untolerated worker can otherwise obstruct replacement scheduling. See the
[Kubernetes topology spread reference](https://kubernetes.io/docs/concepts/scheduling-eviction/topology-spread-constraints/).
This configuration is supported by the existing Kubernetes 1.37 cluster.

`ha_validation.py` checks rollout settings, probes, positive bounded resources,
control-plane exclusion, tolerations and topology. Runtime evidence validation
requires distinct Ready worker domains, even placement, unchanged workload UID,
continuous health observations and actual replacement of the original Pods.
`ha_observe.py` collects these fields without triggering a rollout or exporting
container environment/commands/credentials. It rejects observation gaps over
two seconds and does not infer availability between samples.

The NetworkPolicy lab probe now distinguishes API/RBAC/exec/DNS/HTTP failures
from a policy timeout. A pass needs three paired unauthorized timeouts and
successful authorized controls, after a successful baseline. A stopped server
or non-enforcing kindnet cannot satisfy that test. Failure reports remain
unverified, including failures before fixture creation.

Prepared sequence after explicit lab authorization:

1. Provide two Ready workers, an enforcing CNI, current immutable images,
   required Secrets, and read-only Sparkov files on both eligible Customer
   workers. Budget both rolling surge and single-worker failover.
2. Reuse existing CPU70/HPA/PDB evidence where the configuration is unchanged.
   Validate worker placement; single-replica audit is not a two-worker HA proof.
3. Start the read-only rollout observer, then perform a separately authorized
   controlled rollout. Require health/UID/placement evidence before and after.
4. Execute paired network probes only in the isolated fixture namespace.
5. Perform separately authorized isolated-worker failure, retain taint,
   eviction and Ready timestamps, and verify recovery and placement. Do not
   equate a 30-second toleration with 30 seconds from node power loss.

The plan is available with `python -B deploy/bootstrap/ha_validation.py --plan`.
No new HA rollout, policy enforcement or worker-failure experiment was executed.

### Rollback / T11 / #42

Two additional local-bare-Git cases exercise the existing production rollback
implementation: retry after a pushed rollback branch but interrupted PR creation,
and rejection of an existing branch containing unrelated teammate changes.
The retry reuses the exact branch; the tampered branch and fixture main remain
unchanged. GitHub PR creation is mocked. This is real local Git protocol testing,
not a protected GitHub environment or shared Argo recovery demonstration.

### Capacity and chaos / T9 / #43–#44

`capacity_guard.py` admits only the reviewed shared context, nine fully available
workloads at the selected committed min/max counts, immutable GHCR image refs,
fixed HPA bounds where present, real model mode and exact numeric MODEL_URI.
It compares the approved snapshot's SHA256 with live state throughout the run.
It never scales workloads or changes an HPA. Maximum ML replicas remain five in
the source; that is not evidence that five fit the available memory.

The coordinator freezes private input payloads, records scenario/workload/model
provenance and binds the actual k6 summary by hash. Calibration now requires
matching coordinator evidence. Three main/chaos repetitions must have distinct
SQL run IDs and the same provenance; nonzero k6 outcomes are retained. Passing
all capacity steps gives a tested lower bound, not an invented saturation limit.

Fault safety now includes controlled Ready-Pod selection, UID-conditional graceful
deletion, recovery under the same controller, and unchanged Bound PVC identities.
Node faults refuse PVCs on the target in any namespace, including ML artifacts.
Scale faults refuse HPA or active auto-reconciliation ownership and use resource
version/replica preconditions. C5 plans 90–120 seconds so detection plus toleration
can be observed; this larger outage needs explicit approval. C6/C7 are graceful
Pod replacements, not hard-crash proof. C9 remains a lab mechanism test and cannot
qualify as the official protected-GitHub campaign. No disruptive action ran.

## Actual local results

| Check | Result and boundary |
|---|---|
| `pytest load-tests/tests -q` in the existing isolated test venv | 53 passed; includes real kubectl against a synthetic loopback API, never a shared DELETE |
| `unittest` test_ha_validation / test_ha_observe / test_network_lab | 7 / 3 / 6 passed; observer exercises real local HTTP200/503 |
| `unittest` test_git_rollback | 10 passed; local temporary bare remotes, mocked GitHub |
| HA + ML-HA render/client schema validation | 40 objects, nine Deployment policies passed; not a server apply |
| Ruff F checks, actionlint on both edited workflows, `git diff --check` | Passed |
| Gitleaks directory scan of the 32 changed/new source files before this report | No leaks found, approximately 152.55 KB scanned |
| Trivy 0.70 misconfiguration scan | 40 full rendered objects detected, zero HIGH/CRITICAL findings |
| Trivy 0.70 secret scan of selected source | Exit 0, no HIGH/CRITICAL findings; no dependency/image claim |

The first Trivy render scan could not parse multi-document JSON and detected
zero files. It is not passing evidence. The corrected scan uses one complete
object per file and detects 40. Trivy warns that an AWS CloudFront rule requires
0.72; that rule is outside these Kubernetes targets. No ignore or threshold was
changed. Existing image scans and MLflow migration evidence were reused; images
were not rebuilt or republished for these Python/manifests-only changes.

Private raw evidence: `output/p4-technical-20261213/`, including rendered objects,
scan inventories/reports, capacity admission and chaos preflight results. These
files, payloads and the unrelated untracked MLflow plan are not staged.

## Live admission, coordination and remaining gates

Read-only capacity admission correctly refuses the existing local-tag
api-gateway image: reviewed immutable GHCR refs are required. ML workloads are
also absent. C1/C3/C5/C6/C7 read-only fault preconditions pass; C2 has no Ready ML
Pod and C4/C8 lack the selected Deployment. C9 confirms lab-only scope, not live
readiness. None of those preflights authorizes a fault or qualifies a campaign.

Docker has 7.603 GiB allocated; the observed three running shared node working
sets total about 4.19 GiB, while Windows reported about 1.5 GiB free. Both lab
containers remain stopped. No lab, monitoring stack or second cluster was
started. Working sets do not include the entire VM/kernel/cache budget.

P5 and Omar were asked for endpoint/scrape/annotation requirements, raw comparable
sizing evidence, whole-environment headroom and a second generator in this
[coordination comment](https://github.com/reda253/fintech-mlops-lsi/pull/152#issuecomment-7683069532).
No answer or team approval is inferred from sending that request.

PR153 and PR154 were both open/unmerged at this checkpoint. Their service code
has not been integrated. Synchronization follows their actual merge; preserve
all D24/D63–D66 decisions, using an ordinary feature-branch merge, never force.

| Requirement | Status remaining after this checkpoint |
|---|---|
| T8 / #41 | Policy and evidence tooling validated; two-worker scheduling, real rollout, enforcing-CNI matrix and node failure remain unverified |
| T11 / #40 | Existing isolated GitOps validations reused; owner-approved controller publication, prerequisites and authorized shared Synced/Healthy adoption remain blocked |
| T11 / #42 | Local recovery/retry and unrelated-commit protection validated; protected GitHub environment and live end-to-end recovery remain unverified |
| T9 / #43 | Safe fixed-state admission and calibration prepared; actual C_min/C_max, second generator/P5 and three main runs missing |
| T9 / #44 | Nine plans, guards and triplicate evidence checks validated; 27 actual runs, recordings and hypothesis verdicts missing; official C9 incomplete |

Draft PR152 remains open for review. This report does not claim any issue closed,
production readiness, measured capacity or completed experiment campaign.
