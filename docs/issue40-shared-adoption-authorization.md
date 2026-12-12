# Issue40: shared GitOps adoption readiness and authorization

12 December update: the current publication/adoption pack is
`issue40-publication-adoption.md`. Publication of its original four-image
payload was explicitly authorized by the user. Windows Docker login is now
verified, but the first Argo push was refused with permission_denied:
create_package for ASSIL-Dev1 in the reda253 namespace. The other three pushes
were not attempted, and all four planned manifests read back as HTTP404. Shared installation remains separately unauthorized. The
observations below retain the historical 9 December readiness context.

Prepared on 9 December 2026, branch p4-gitops-ha-rollback at
6ad689be10b396f7dc41cfd27c8b63a397b8305a. This is an authorization/readiness
record, not an instruction to install the currently failing image candidates.
No shared Kubernetes resource or main branch was modified by this audit.

## Actual shared state

- kind-fintech has three Ready nodes and all eight business Deployments
  available. PostgreSQL/RabbitMQ are Running; the original PVCs are Bound.
- Argo CD and Sealed Secrets CRDs/controllers are absent. There are therefore
  no shared Argo Applications to demonstrate as Synced/Healthy yet.
- Deployments still use local e9a57d9 images. team-release contains reviewed
  GHCR digests for 64b1d7d, not a fresh complete release of current main.
- Required auth-signing, auth-bootstrap-admin, customer-hmac and
  p4-e2e-accounts Secret names are absent. Only names were inspected; no Secret
  value was displayed or exported. Existing DB/TLS/broker Secrets are preserved.
- Current managers include kubectl-create, kubectl-client-side-apply and
  kube-controller-manager. No existing Argo tracking owner was found.
- The P4 root and team Applications currently have manual sync policies.
  Their new paths are in PR152, not yet merged into main. Installing the
  controller alone will not establish continuous deployment.

Sanitized identity/ownership/PVC baseline:
output/issue40-adoption-20261209/shared-readonly-snapshot.json.

## New infrastructure image preflight: NO-GO

These are new infrastructure-image findings, separate from the successful
application/validation-image checks on PR152. No scan threshold or ignore was
changed. Counts are HIGH/CRITICAL finding occurrences, not unique CVE totals.

| Candidate | Finding count | Result |
|---|---:|---|
| Argo CD v3.6.1, lab version | 24 | Blocked |
| Argo CD v3.6.4, latest official release resolved during audit | 8 | Blocked |
| Redis 8.6.4-alpine from the chart | 18 | Blocked |
| Dex v2.46.1 from the chart | 35 | Blocked |
| Sealed Secrets controller 0.41.2, latest official release resolved | 1 | Blocked |

Argo v3.6.4 findings are in embedded git-lfs dependencies (x/crypto, x/net,
x/text) and the kustomize binary's Go standard library. Sealed Secrets reports
CVE-2026-78661 in x/net v0.60.0, fixed in v0.62.0. Redis/Dex also include
outdated OS packages. Reports and logs are retained privately under
output/issue40-adoption-20261209/. Images were scanned sequentially in bounded
512Mi containers; no shared workload was restarted to run them.

A corrected image or safely removed unused optional component must pass the
same preflight. Any private rebuild needs pinned sources/checksums, functional
tests, provenance, an immutable published digest and review before installation.
No automatic exemption or controller-image publication is authorized here.

Update after authorized local correction: all four rebuilt candidates passed
the unchanged Trivy HIGH/CRITICAL and secret policy, and were functionally
validated in the preserved laboratory. All five lab Applications are now
Synced/Healthy. See `issue40-controller-validation.md` for the exact images,
tests, resource/key preservation and limitations. The original upstream
findings above remain valid for those original images; corrected local
candidates do not authorize registry publication or shared installation.

## Memory and candidate bootstrap scope

Docker reports about 7.60GiB. Four active kind nodes used approximately
1.52 + 0.82 + 1.80 + 1.57 GiB; Windows free RAM was about 1GiB at sampling.
The restoration node remains stopped with both mounts retained.

The existing GitOps lab uses about 1.52GiB. Its Jobs are completed, no active
operation was reported and the HPA load is off. It could be paused temporarily
to free headroom, preserving its container/volumes. This additional cluster
stop needs explicit authorization; only the restore stop was authorized before.

Local-only proposed Helm values reserve 596Mi and cap 1088Mi for Argo
components; Sealed Secrets adds 32Mi request /128Mi limit. These are review
bounds based on the small lab, not measured peaks of a shared installation.
Rendered candidates and RBAC inventory are local artifacts, not applied files.
The chart creates cluster-scoped CRDs/RBAC as well as namespaced resources;
approval must cover that privileged bootstrap explicitly.

## Separate authorization gates

### Gate0: local infrastructure security preparation

Authorized by the user on 9 December: temporarily stop ONLY
fintech-gitops-lab-control-plane after rechecking that no operation is active,
preserve its container/mounts/data, correct and scan controller candidates, and
restart this laboratory when capacity permits for functional validation.
No shared installation, image publication, main merge or Docker/WSL restart is
included. The stop was completed after checking Jobs, Application operations,
the suspended watcher and disabled HPA fixture; see the controller report.

### Gate1: controller installation, still blocked

After clean scans, review the exact chart/image digests and rendered RBAC.
Request authorization to install only Argo CD in argocd and Sealed Secrets in
kube-system, with private ClusterIP services and no Argo ingress. No business
Application or automatic sync is registered in this gate. Back up the newly
created target sealing key securely outside Git; do not copy a laboratory key.
Validate only a uniquely named synthetic strict-scope sealing check after
approval. Do not uninstall or delete any existing resource as recovery.

### Gate2: controlled manual adoption

Requires a current validated release inventory, reviewed Git revision available
at the intended source, full database recovery evidence/fresh backup, stable
signing/HMAC material, approved accounts/fixtures and a maintenance window.
No migration or writer shutdown is authorized by Gate1.

Compare full desired/live identities, selectors, ClusterIPs, owner references,
managed fields, replicas and resources. Adopt by ordinary client-side apply
without Force/Replace/force-conflicts; keep pruning disabled. Do not delete and
recreate Deployments/Services to solve ownership. Compare original Deployment,
Service and PVC UIDs afterward. Data StatefulSets/PVCs and ingress-test remain
outside application adoption. Stop at any unreviewed migration or diff.

### Gate3: prove GitHub -> Argo -> Kubernetes CD

Only after the approved manual rollout is Healthy, request authorization for
the reviewed Git change enabling automated sync/selfHeal with prune=false and
allowEmpty=false. Preserve HPA replica ignore rules; do not auto-apply untested
network policies. Promote an approved immutable image digest via reviewed Git,
not a mutable tag or direct kubectl image change. A main merge is a separate
owner/CODEOWNER approval, never implied by bootstrap authorization.

Collect every managed Application's exact revision, sync status, health and
operation result independently; a Healthy root alone is insufficient. Record
rollout and read-only external availability observations, stable PVC/resource
identities, timestamps and real Argo dashboard screenshots after login. No
shared Synced/Healthy screenshot exists yet because the controllers are absent.

## Current verdict

Issue40 remains open. Shared adoption, automatic deployment and shared
Synced/Healthy demonstration are NOT validated. No shared write has been made.
Gate0 is in progress under explicit authorization. Gate1 requires all final
controller candidates to pass security and laboratory checks, followed by
separate shared-installation authorization. Existing successful lab evidence
is retained and not presented as shared-cluster evidence.
