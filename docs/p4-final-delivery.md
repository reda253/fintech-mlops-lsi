# P4 delivery evidence and acceptance status

The code is integrated at [main 17ed300](https://github.com/reda253/fintech-mlops-lsi/commit/17ed300fbda224cabaee76cb4088486bec5305a7).
The PR passed 23 checks with two dispatch-only jobs skipped. GitHub reports all
18 checks successful on main, including [CI and security scans](https://github.com/reda253/fintech-mlops-lsi/actions/runs/50545783470)
and [SonarCloud](https://github.com/reda253/fintech-mlops-lsi/actions/runs/50545783475).

| Requirement | Verified evidence | Remaining acceptance evidence |
|---|---|---|
| T8 / #41 | Isolated two-worker HA rollout and recovery, enforcing-CNI probes and synthetic CPU HPA/PDB checks. On 19 December the shared cluster had three Ready nodes, eight ready business Deployments and two Bound PVCs. | Validate HPA, PDB, network matrix, rolling update and worker failure on the actual adopted business release. Obtain team demonstration sign-off. |
| T9 / #42–#44 | Calibration, k6 transaction profiles, guarded chaos orchestration and evidence tooling integrated. | Measure C_min and C_max, execute Normal → High → Overload → Recovery three times, then C1–C9 three times with metrics, logs, screenshots and videos. Retain failed attempts and evaluate the hypotheses. |
| T11 / #40 and #42 | Lab Argo/Sealed Secrets evidence, merged controller mirror, PostSync and revision-bound rollback tests. Six candidate Kustomize targets rendered successfully. The 29 shared resources inspected showed zero Argo tracking markers and zero owner references in the inspected fields. | Review the actual Argo diff, adopt approved images, demonstrate automatic sync and Synced/Healthy, and run business PostSync plus protected D24 rollback in an approved environment. |
| #45 | README, operating runbooks and source integration evidence included in the delivery review. | Review these documentation changes and add shared acceptance and campaign receipts as they become available. |

The shared cluster still runs business images from `e9a57d9`. The `fintech`
namespace had no HPA, PDB or NetworkPolicy. The `ml` namespace had no Deployment
and the Argo API group had no resources. The ownership inventory is preliminary.
First sync still requires an exact release inventory, fresh backup evidence,
credential and RBAC checks, and an Argo diff for the approved revision.

The [merged mirror workflow](https://github.com/reda253/fintech-mlops-lsi/actions/workflows/mirror-images.yml)
had zero runs when checked. It blocks pushes until all four images pass Trivy.
Retained local scans for corrected Dex, Redis and Sealed Secrets are clean at the
configured threshold. Argo has 16 HIGH findings across argocd, Helm and Pebble.
The latest stable Argo 3.6.7 and Helm 4.3.3 manifests both still pin x/net 0.62.0,
so moving to those releases alone does not address that finding. See the
[issue #40 correction and acceptance checklist](issue40-argo-correction.md),
[controller scan and bootstrap runbooks](ghcr-controller-mirror.md) and
[namespace-local pull credentials](ghcr-controller-bootstrap.md).

Docker reported 7.60 GiB and 12 CPUs. The three node containers used about
4.51 GiB at the observation. Windows reported 954 MiB free. The previously
rendered minimum request budget was 7,328 MiB and 7,712 MiB with the largest
single surge, before system overhead. These are different measurements and
should not be added. This system is unsuitable for the official full-stack
campaign at the measured headroom. Use an approved sized host and an independent
load generator, with observed startup and steady-state memory from P5.

The GitHub read returned HTTP 404 for the team-rollback environment and enable
variable under the current identity. The visible main rules did not include the
strict required rollback revision check. Reda must confirm configuration through
repository administration before any protected D24 activation.

| Owner | Handoff before execution |
|---|---|
| Reda + P4 | Approve a targeted Argo correction path and verify clean final images before an authorized main-only dispatch. Confirm runtime read-only package access, target context, current release digests, backup window and D24 protections. |
| P5 + P4 | Confirm an adequately sized host, monitored targets, resource observations, and Prometheus/Grafana endpoints for query, remote write and annotations. |
| Omar + P4 | Confirm the exact numeric MODEL_URI, artifact/image hashes, input provenance, warm-up and hardware used for baseline measurements. |
| Team | Authorize fault scope and window after readiness checks and review the evidence before closing issues. |

Private render and inventory evidence is in
`output/p4-mirror-20261218/final-delivery/adoption-preflight.json`.
The baseline also reuses the [isolated HA evidence](p4-delivery-validation-20261216.md),
[monitoring handoff](p4-monitoring-handoff.md) and
[experiment evidence format](../load-tests/README.md).
