# Issue #40 controller security validation, 9 December 2026

Working branch: `p4-gitops-ha-rollback`, starting at
`6ad689be10b396f7dc41cfd27c8b63a397b8305a`.
This report distinguishes local candidate checks from shared adoption.

## Authorized stop and preservation

Before stopping the laboratory: no active Job or Argo operation; the failure
watch CronJob was suspended, HPA fixture disabled, and no dump, restore, k6 or
build/test process was running in the node. Only the explicitly authorized
`docker stop --timeout 20 fintech-gitops-lab-control-plane` was executed.
The original container ID and both mounts remained unchanged. No container,
cluster, volume, PVC, Secret or application data was deleted.

Before: laboratory working set 1.525 GiB, Docker allocation 7.603 GiB, Windows
free memory 1,519,456 KiB. Immediately after: Windows free 1,546,220 KiB, an
increase of 26,764 KiB (26.1 MiB). Removing 1.525 GiB of container working set
does not imply the same increase in physical free RAM; WSL retains allocation.
Private before/after evidence: `output/issue40-controller-fix-20261209/memory-*.json`.

The subsequent read-only main-cluster check found all three nodes Ready, all
eight business Deployments available, PostgreSQL and RabbitMQ Running and the
same two Bound PVC volume IDs. No Docker, WSL or other cluster was restarted.

## Security corrections and current verified results

Build recipes, immutable source commits and archive hashes are in
`deploy/images/gitops-controllers/`. Go tests/builds use a pinned Go 1.27.3
builder initially limited to 1,200 MiB and two CPUs. The final gomplate build
exceeded that limit while compiling the AWS EC2 SDK; only that compilation was
resumed with 1,800 MiB maximum, one CPU and GOMEMLIMIT=256MiB after checking
capacity, but again ran out of memory. A third compilation attempt keeps the
same hard limit with GOMEMLIMIT=512MiB and disables compiler inlining for only
the generated EC2 SDK. No source function or feature is removed.
OS upgrades use current upstream
Alpine repositories; bit-for-bit image reproducibility is not asserted.

All final scans use Trivy 0.70.0 with `--scanners vuln,secret --severity
HIGH,CRITICAL --exit-code 1`. Images are exported with `docker image save` and
scanned with `--input`; the scanner is not given the Docker socket. No ignores,
VEX exemptions, severity reductions or disabled checks were added.

| Local image candidate | Original HIGH/CRITICAL occurrences | Final scan |
|---|---:|---|
| fintech-argocd:3.6.4-security1 | 8 in official v3.6.4 (24 in v3.6.1) | Exit 0; zero HIGH/CRITICAL and secrets |
| fintech-argocd-redis:8.6.4-security1 | 18 | Exit 0; zero HIGH/CRITICAL and secrets |
| fintech-sealed-secrets:0.41.2-security1 | 1 | Exit 0; zero HIGH/CRITICAL and secrets |
| fintech-dex:2.46.1-security1 | 35 | Exit 0; zero HIGH/CRITICAL and secrets |

Counts are finding occurrences, not unique vulnerabilities. Reports and logs:
`output/issue40-controller-fix-20261209/*-fixed-trivy.json`, and original
reports under `output/issue40-adoption-20261209/`.

Functional evidence obtained so far:

- Sealed Secrets: 105 focused Go tests pass; final image `--help` exits 0.
- Git LFS: 643 focused Go tests pass, including SSH tests; final embedded tool
  completes an offline clean/smudge round trip with identical payload.
- Kustomize: 350 CLI module tests pass. Rendering the tracked team-release
  overlay using upstream and rebuilt tools produces identical file hashes.
- Dex: 360 focused tests pass, including SQLite; four PostgreSQL/MySQL tests
  skip because their dedicated database fixtures are not configured.
- gomplate and x/net HTML: 7,747 tests pass and 1,027 HTML upstream cases skip.
  The final optimized compilation exits 0; the final image renders the template
  `{{ math.Add 1 2 }}` as `3`. Dex reports the expected patched version.
- Argo client reports v3.6.4. Redis runs as UID 999 and returns PONG over an
  isolated UNIX socket; this does not validate production authentication.
- Source archive verification: three tests pass (valid archive, checksum
  rejection and path-escape rejection). Ruff F checks and ShellCheck pass.
- Gitleaks 8.30.1 on the new controller source directory: no leaks found.

Earlier builder attempts failed on incompatible requested Go versions, a
missing external SSH test dependency, and running Kustomize dependency tests
from a module-cache directory without upstream plugin fixtures. These are
preserved in the attempt logs. The corrected targeted suites above completed;
the failing attempts are not described as successful upstream test runs.

## Laboratory rollout and reconciliation

After the builder exited, the lab was restarted with its original container
and mounts. The four scanned images were loaded using `kind load docker-image
--name fintech-gitops-lab`. A Helm server dry run confirmed the identical set
of 56 resources, with no addition or removal. Actual upgrade command:

```powershell
helm upgrade argocd oci://ghcr.io/argoproj/argo-helm/argo-cd --version 10.17.1 --kube-context kind-fintech-gitops-lab -n argocd --reuse-values --no-hooks --skip-crds -f deploy/images/gitops-controllers/lab-values.yaml --wait --timeout 4m
kubectl --context kind-fintech-gitops-lab -n kube-system set image deployment/sealed-secrets-controller sealed-secrets-controller=fintech-sealed-secrets:0.41.2-security1
kubectl --context kind-fintech-gitops-lab -n kube-system rollout status deployment/sealed-secrets-controller --timeout=180s
```

Helm revision 2 is deployed; all seven Argo components and Sealed Secrets are
available. All 35 original Deployment/StatefulSet/Service/PVC UIDs compared
remain unchanged. All three original secret-data hashes (Argo, Redis and the
sealing key) are identical; no secret values were displayed or written.

A new synthetic strict-scope SealedSecret in `issue40-controller-check` reached
Synced and produced the exact expected fictitious value. The test resources
are retained. No old key or secret was deleted.

Four read-only Git fixture servers were resumed. One legacy static HTTP server
needed the already-tested smart Git HTTP helper on port 8001 and its current
container address. Its Application and Project source allowlist were changed
to that one exact local URL only after confirming the remote HEAD equals its
last successful operation. No test repository history or main was changed;
no new fault injection or rollback test was run.

All five laboratory Applications have no reported conditions and are
Synced/Healthy at the following exact revisions:

| Application | Revision |
|---|---|
| fintech-pilot | 3c6fe6703f2c52f6182f7d8a0ebf6229ec1ad974 |
| p4-d24-954c9566 | 9b0ff22e7c433612fc22907119980e3fa4ba730f |
| p4-d24-a8f81ee6 | 1a2879603e0f79e788b39dac8cf6fd823cf6bb25 |
| p4-d24-c4bf7401 | 3f8835b29158c6a75cee7633986fb84ec00739b7 |
| p4-d24-dd17f5c2 | b84809a22b1a792015ecc1513101a0efd5e14124 |

Machine-readable evidence and image identities remain under
`output/issue40-controller-fix-20261209/`. These are command/API observations,
not dashboard screenshots. The separate restoration laboratory remains stopped. The main
cluster was checked again: three Ready nodes, original data pods Running and
the same Bound PVCs; no shared deployment was performed.

## Remaining authorization boundary

No new image has been published, installed in the shared cluster or validated
by PR152 remote CI. These controller changes remain local; the existing remote
checks on 6ad689b do not validate them. PR152 is not merged.

The final observed laboratory working set was approximately 1.73 GiB; all
running containers together used approximately 5.94 GiB of the 7.603 GiB Docker
allocation. Windows reported 1,245,696 KiB free at that observation. These
are transient measurements, not a guaranteed budget for another deployment.
The feature branch and original main ref are preserved; no commit or push was
made for these new controller changes. The existing readiness comment on
PR152 was updated with these local results and the outstanding shared gates.

Issue #40 remains open: shared Argo CD/Sealed Secrets installation, adoption,
automatic deployment and shared Synced/Healthy evidence require the separate
gates in `issue40-shared-adoption-authorization.md`. Laboratory evidence is not
evidence that the shared environment has been adopted.

## 12 December security refresh

The December 9 results above are historical observations. A fresh vulnerability
DB reports CVE-2026-136270 in three glibc packages and CVE-2026-116591 in the
embedded compress module of the old Argo security1 image. It is no longer an
acceptable publication candidate. The new `fintech-argocd:3.6.4-security2`
upgrades libc to 2.43-2ubuntu2.8 and compress to 1.20.2; Git LFS's 643 focused
tests pass again, client/startup and offline LFS round trip pass, and the
final Trivy scan exits 0 with no HIGH/CRITICAL or secrets. Fresh Redis, Dex
and Sealed Secrets scans also exit 0 under the unchanged policy. No image was
published. Logs and JSON reports: output/p4-review-20261212/.

Current review, activation and publication status supersedes the earlier
local-only checkpoint; see p4-omar-review-resolution.md and PR152. The archive,
image tests and successful historical lab results were preserved, not discarded.

The security2 laboratory rollout also passed: seven Argo components ready and
all five Applications Synced/Healthy at their prior revisions. Original resource
UIDs and Argo/Redis/sealing-key hashes are unchanged. Main deployments, PostgreSQL,
RabbitMQ and PVCs remain healthy and unchanged. The actual check normalizes the
Docker library prefix in kubelet image names; no image check was skipped.
