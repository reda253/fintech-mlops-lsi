# P4 delivery evidence and acceptance status

The original delivery baseline was integrated at [main 17ed300](https://github.com/reda253/fintech-mlops-lsi/commit/17ed300fbda224cabaee76cb4088486bec5305a7).
The PR passed 23 checks with two dispatch-only jobs skipped. GitHub reports all
18 checks successful on main, including [CI and security scans](https://github.com/reda253/fintech-mlops-lsi/actions/runs/50545783470)
and [SonarCloud](https://github.com/reda253/fintech-mlops-lsi/actions/runs/50545783475).

| Requirement | Verified evidence | Remaining acceptance evidence |
|---|---|---|
| T8 / #41 | Isolated two-worker HA rollout and recovery, enforcing-CNI probes and synthetic CPU HPA/PDB checks. On 19 December the shared cluster had three Ready nodes, eight ready business Deployments and two Bound PVCs. | Validate HPA, PDB, network matrix, rolling update and worker failure on the actual adopted business release. Obtain team demonstration sign-off. |
| T9 / #42–#44 | Calibration, k6 transaction profiles, guarded chaos orchestration and evidence tooling integrated. | Measure C_min and C_max, execute Normal → High → Overload → Recovery three times, then C1–C9 three times with metrics, logs, screenshots and videos. Retain failed attempts and evaluate the hypotheses. |
| T11 / #40 and #42 | Lab Argo/Sealed Secrets evidence, local delivery under D69, PostSync and revision-bound rollback tests. Six candidate Kustomize targets rendered successfully. The 29 shared resources inspected showed zero Argo tracking markers and zero owner references in the inspected fields. | Review the actual Argo diff, adopt approved images, demonstrate automatic sync and Synced/Healthy, and run business PostSync plus protected D24 rollback in an approved environment. |
| #45 | README, operating runbooks and source integration evidence included in the delivery review. | Review these documentation changes and add shared acceptance and campaign receipts as they become available. |

The December inventory recorded business images from `e9a57d9`. The `fintech`
namespace had no HPA, PDB or NetworkPolicy. The `ml` namespace had no Deployment
and the Argo API group had no resources. The ownership inventory is preliminary.
First sync still requires an exact release inventory, fresh backup evidence,
credential and RBAC checks, and an Argo diff for the approved revision.

## Delivery status on 1 January 2027

[PR #182](https://github.com/reda253/fintech-mlops-lsi/pull/182) merged at
`6c92c96e405445560fca064c68b4f3759915c5b6`. Its 22 successful checks included
[isolated HA and PostSync export/import](https://github.com/reda253/fintech-mlops-lsi/actions/runs/52146238141).
The [main frontend audit](https://github.com/reda253/fintech-mlops-lsi/actions/runs/52531213474/job/164626846431)
reported two HIGH and three MODERATE findings. The other 15 checks passed.

- **Local Compose.** All 11 containers were healthy. The browser test returned
  HTTP 200 for login and profile. Gateway reads returned 999 customers, four
  transactions, 18 audit events and three notifications, matching PostgreSQL.
  Risk statistics returned HTTP 200. ML reported mode and version `mock`.
  See the [Compose procedure](local-platform.md).
- **#40.** [D69 local delivery](local-kind-controller-delivery.md) covers four
  controllers and PostSync. The [PR #166 scan](https://github.com/reda253/fintech-mlops-lsi/actions/runs/50626162250/artifacts/17366451842)
  reported zero findings for Argo configuration `6d21e83f…`. The retained
  candidate archive has configuration `22754729…`. Recover the exact export
  or rebuild once on a runner with 8 GiB available. Verify fresh scans and all
  15 image/node pairs before the separately authorized adoption.
  PostSync used signed Alpine sqlite-libs 3.54.1-r2 to address
  CVE-2026-154739 and CVE-2026-154740. Trivy 0.70.0 found zero HIGH/CRITICAL
  vulnerabilities and zero secrets on the private archive. Its configuration
  SHA256 was `916286ee1ae98b74c381b881a95489ef745daf610b95c3aae877a4e296bc532b`.
  Archive SHA256 was `71ba76a8f36aea15bc70b8cc5fdf2dcd865ede9ff0d4b19a3aee63f85fc882e8`.
  Refresh scans within 24 hours of node verification.
- **#41 and #42.** [Lab recovery and D24](p4-d24-validation-report.md) and
  [HA](p4-delivery-validation-20261216.md) cover isolated fixtures. Actual
  service tests, protected rollback and the team demonstration remain pending.
- **#43 and #44.** The recorded admission check rejected the Gateway image
  because it lacked a reviewed immutable GHCR reference. The official profile
  requires `models:/fraud-detector/1` in real mode, an independent generator,
  monitoring and approved capacity and fault windows. Follow the
  [measurement protocol](../load-tests/README.md).
- **#45.** All six issues remain open. Record the team demonstration and the
  actual campaign results alongside these operating instructions.

The three kind nodes and both labs were stopped. Windows had 2.65 GiB free
and Docker reported 7.60 GiB total. After the authorized transition, all 11 Compose containers were stopped.
WSL now uses a 10 GiB limit and 2 GiB swap. Docker retained all 143 container
IDs, 103 image entries and 25 volumes. The guest reported 8.85 GiB available
while Windows reported 1,107 MiB available. The Argo recipe can allocate
8 GiB for the UI alone. Recheck host headroom before the single rebuild.
The previous request estimate was 7,328 MiB, rising to 7,712 MiB with one
surge. Measure actual overhead before admitting experiments.

The GitHub read returned HTTP 404 for the team-rollback environment and enable
variable under the current identity. The visible main rules did not include the
strict required rollback revision check. Reda must confirm configuration through
repository administration before any protected D24 activation.

| Owner | Handoff before execution |
|---|---|
| Reda + P4 | Review D69 receipts and authorize adoption. Confirm application pull access, target context, current release digests, backup window and D24 protections. |
| P5 + P4 | Confirm an adequately sized host, monitored targets, resource observations, and Prometheus/Grafana endpoints for query, remote write and annotations. |
| Omar + P4 | Verify the confirmed champion v1 against artifact/image hashes, input provenance, warm-up and hardware used for baseline measurements. |
| Team | Authorize fault scope and window after readiness checks and review the evidence before closing issues. |

Private render and inventory evidence is in
`output/p4-mirror-20261218/final-delivery/adoption-preflight.json`.
The baseline also reuses the [isolated HA evidence](p4-delivery-validation-20261216.md),
[monitoring handoff](p4-monitoring-handoff.md) and
[experiment evidence format](../load-tests/README.md).
