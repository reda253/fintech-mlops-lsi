# P4 implementation branch — 8 December 2026

**Current source-integration checkpoint:** see [19 December PR152 integration](p4-pr152-integration.md).

**Earlier validation evidence:** see [14 December technical validation](p4-technical-validation-20261214.md),
[latest integration validation](p4-integration-validation.md),
[9 December remote review](p4-remote-validation.md) and
the [8 December validation and compliance report](p4-d24-validation-report.md).
The sections below retain the earlier audit chronology; statements such as
"not connected to E2E" and "network enforcement unproven" describe that earlier
checkpoint, not the completed isolated tests in the current report. The branch
is now `p4-gitops-ha-rollback` (renamed at the owner's request).

This branch starts at validated main `aabefa6` (PRs 146–149 included).
It is a draft implementation, not authorization for shared adoption.

## Implemented locally

- `deploy/overlays/ha`: six CPU-70% HPAs, scale-up/down behavior from P4,
  PDBs for the four replicated application workloads and worker topology spread.
  Uses the existing team release overlay; its old image inventory must be
  updated to a newly validated publication before any deployment.
- `deploy/overlays/ml-ha`: reuses ML deployment/HPA/PDB; adds controlled HPA
  behavior, worker placement, 30-second node tolerations and rollout settings.
  D20 remains `models:/fraud-detector/1`, as merged in PR147.
- `deploy/network`: default-deny ingress and explicit application/data/ML
  allowlists. Egress is unchanged. Namespace labels use the built-in namespace
  identity; pod selectors use the existing app labels. Network tests must prove
  enforcement before use. Test Jobs and E2E need dedicated reviewed access.
- `deploy/bootstrap/git_rollback.py`: fails closed on stale failures, dirty
  checkout, multiple files, merge commits and rollback-loop candidates.
  A normal push rejects races. Only a single-file commit titled
  `deploy: promote ...` at current main HEAD is eligible.
- `.github/workflows/rollback.yml`: dispatch entry point, serialized rollback,
  protected environment and dedicated bot secret. Not connected to E2E yet.
- `deploy/gitops/root`: manual root Application and narrowly scoped project,
  reusing the existing team bootstrap as its children. No auto-sync is enabled.
- `load-tests/scenarios/transactions.js`: open-arrival transaction scenario,
  bounded VUs, random per-run transaction identifiers, capacity staircase and
  main scenario from measured C_MIN/C_MAX. Credentials/payloads come from the
  operator. Payloads must match the transaction contract and existing customers.
- `load-tests/experiment.py`: dry-run plan by default, bounded C1–C8 actions,
  explicit context approval and restoration of scale/node state in finally.
  It deliberately fails closed if Argo inventory cannot be read. It has not
  been executed against shared resources. HPA restoration and durable recovery
  after termination require additional safeguards before operational use.

## Ownership conflicts

The previous server-side dry-run used placeholder/base manifests against
existing resources created by kubectl-create. The conflict is evidence that
field managers disagree on image/CPU values, not permission to steal ownership.
First compare a reviewed digest-pinned release with live selectors, labels,
managedFields, replicas and resource values. Preserve the existing controller
and data resources. Use ordinary Argo client-side adoption initially, pruning
disabled and no Force/Replace/ServerSideApply. Test the same adoption twice
in a disposable namespace; confirm object UIDs and PVC UIDs are unchanged.
No shared field-manager change or force-conflicts was performed by this branch.

ConfigMap generators already retain content hashes and Kustomize rewrites
Deployment references. Do not set disableNameSuffixHash: true. A changed
ConfigMap must change the pod template and initiate a rolling update.

## Still required before review for deployment

1. Validate overlays on a working lab API and two-worker lab; demonstrate
   placement and actual CNI deny/allow enforcement, not only schema acceptance.
2. Complete app-of-apps validation and targeted project/RBAC extensions for HPA/PDB/policies.
   Recover and back up the target sealing key; generate real SealedSecrets
   outside Git using stable HMAC/signing keys. No existing secret was read.
3. Verify image pins and the new transaction service-account Secret references.
4. Implement all seven PostSync E2E cases, an independent failed-rollout
   watcher (PostSync does not run when rollout never becomes healthy), and
   authenticated failure dispatch carrying the exact promotion commit.
5. Exercise Git rollback in a disposable repository including concurrent
   promotions; create the incident issue and preserve test logs. Configure
   DEPLOY_BOT_TOKEN / environment controls after review, never silently bypass
   protected-main requirements.
6. Validate JWT renewal during the 34-minute k6 profile and calibrated phase
   measurements (p95/errors), implement C9 through a Git promotion, integrate
   load/chaos/Prometheus/SQL collection, cleanup and `make experiment`.
   Add recovery reconciliation for HPA and process termination before allowing
   any chaos execution. Do not report the draft scenario as validated load.
7. Run capacity, main scenario and C1–C9 three times only in approved windows
   with monitoring and a second load-generator machine. No measurements or
   videos have been produced by this change.

MLflow migration remains a documented successful rehearsal (D58); reuse its
results. Outstanding provenance, champion-loading and rollback evidence is
tracked in the December 6 audit. No ML/security suites were repeated here.

## Actual validation this session

- Docker Desktop started using the installed executable. Engine 29.9.2 became
  reachable; the three existing kind clusters were preserved. Shared nodes are
  Ready and all eight application Deployments recovered to their expected
  available replicas after startup probes initially failed during warmup.
- Metrics Server is 1/1 and `kubectl top nodes` returns CPU/memory for all nodes.
  PostgreSQL and RabbitMQ PVCs remain Bound, with their existing volume names.
  Shared images are still e9a57d9…, so deployment of recent main is unverified.
- Lab API host port was unavailable. Internal kubectl through docker exec
  successfully queried its Ready node and Synced/Healthy fintech-pilot.
- Created only a new empty fintech namespace and p4-ownership-fixture
  Deployment with replicas=0 in kind-fintech-gitops-lab. Client-side apply
  changed the fixture CPU from 100m to 200m and preserved its UID and replicas.
  No force-conflicts, replacement, pod or shared resource change was used.
  This proves the adoption technique on the fixture, not on shared Deployments.
- Kustomize render of HA, ML-HA, network and root succeeded. The HA resources
  and root project/Application passed server dry-run through internal lab
  kubectl. No HA workload was applied; no two-worker scheduling test performed.
- Six rollback tests now pass, including a real revert/push to a LOCAL bare
  repository and rejection of a repeated rollback. Compatibility approval is
  required by a commit trailer before rollback. No GitHub push was tested.
  JavaScript syntax check and `git diff --check` passed.
- Experiment C4 dry-run prints only its plan; no injection was executed.
- Additional evidence files under output/p4-audit-20261206 include recovery-live,
  recovery-events and rendered manifests. They are local untracked output.

Verdict: draft only, NO-GO for deployment/pushing as a completed P4 feature.
The independent remaining implementation is listed above; operational E2E
validation also needs current image inventory, approved accounts/payloads,
monitoring and sufficient lab memory (Docker currently has about 7.6 GiB).

## Follow-up validation from the expanded request

Read docs/p4-pr150-pr151-sizing-review.md for exact PR HEADs and evidence levels.
PR150: 17 checks successful, GO for code review. PR151: 19 checks successful,
GO for code review. Both open and mergeable/clean when inspected; neither merged.
The difference is the path-filtered Python CI jobs. Reviews do not authorize
the shared migration. PR150 is a prerequisite to include in its approved rollout.

Monitoring preparation is in docs/p4-monitoring-handoff.md. Existing P5 chart
values rendered successfully against official kube-prometheus-stack 94.5.0;
10 existing monitoring tests passed. Full installation was not attempted because
current Docker headroom is insufficient. ServiceMonitor CRD is absent in shared
kind-fintech. Do not enable two identical ML-service scrape definitions.

Read-only HPA diagnostics were added in deploy/bootstrap/hpa_diagnostics.py and
run against kind-fintech. Output explicitly records ML deployment unavailable;
Metrics Server works, node metric windows are 10–20 seconds. No causal claim
about Omar's HPA is made. Limits remain unchanged; a 3/4-replica sizing decision
requires his comparable raw runs and whole-environment memory budget.

ML-HA now copies each existing ConfigMap data field into Deployment pod-template
annotations using Kustomize replacements. The new test renders a disposable
copy and proves exact model version 1 -> 2 changes the template. One test passed.
New ConfigMap data keys must be added to this replacement list when introduced.
All network policies must allow the JWKS flow to Auth as well as explicit data
flows; the prepared policies include Java-service JWKS and monitoring ports.
Actual network enforcement remains unproven and must be tested with a capable CNI.

Omar's migration bundle location is now known as a REMOTE home-relative path:
~/mlflow-rehearsal-20261205.tar.gz. File bytes/hash are not available locally.
No new migration or security dependency validation was rerun. A text request
for his manifest/context/3-and-4-replica results and P5's budget is pending;
no message was sent to teammates automatically.

### Compliance checklist and blockers

| Requirement | Current evidence | Remaining gate |
|---|---|---|
| T8 images/resources/probes | Existing implementations and healthy old shared workloads | Current immutable release inventory; PR150 approved rollout |
| T8 metrics | Metrics Server live; node usage returned | HPA evidence from actual ML environment |
| T8 HPA/PDB/spread/tolerations | Local overlays, schema validation | Two-worker lab behavioral tests and memory budget |
| T8 network isolation | Prepared allowlists including JWKS and telemetry | Real allow/deny tests, CNI decision, no shared CNI changes |
| T11 GitOps | Existing Synced/Healthy pilot; root prepared; zero-replica adoption proven | Target release, RBAC extension, key recovery and reviewed SealedSecrets |
| T11 D20 | Exact version preserved; config/template mutation test passes | Actual rolling update with a loaded model |
| T11 monitoring | P5 assets reused, Helm render and 10 tests pass | Lab RAM, credentials, CRDs, runtime scrape/alerts |
| T11 D24 | Six Git guard/integration tests pass | PostSync E2E, failed-rollout watcher, dispatch and defective lab deployment |
| T9 capacity | Author 2/5-replica numbers documented, no new measurements | Comparable 3/4 runs; C_min/C_max; second generator |
| T9 chaos | C1–C8 draft, HPA reconciliation guard; no injections | C9, durable recovery, metrics/SQL/Grafana collection, x3/videos |

### Prepared commit/PR split (no commits or remote writes performed)

1. `feat(devops): prepare guarded HA overlays and model rollout configuration`
   Include overlays, network, root GitOps and rollout tests; explain release and
   CNI gates. The broad set must remain draft until behavioral checks pass.
2. `feat(devops): guard Git rollback against stale and incompatible promotions`
   Include script/workflow and six tests; explicitly state PostSync/watcher
   integration and bot setup are not complete. Do not market as automatic CD.
3. `feat(devops): add read-only HPA diagnostics and monitoring handoff`
   Include diagnostics and current PR/sizing evidence. No runtime sizing change.
4. `feat(load-tests): prepare transaction profiles and bounded chaos plans`
   Include only reviewed draft tools; no claim of official C1–C9 validation.

All work remains on p4-gitops-ha-rollback with base aabefa6. No push,
merge, shared rollout, shared migration or disruptive experiment was executed.
Local test pushes went exclusively to disposable filesystem remotes.
