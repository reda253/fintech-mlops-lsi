# Issue #40 publication and shared-adoption approval pack

Prepared on 12 December 2026 from the validated image recipe commit
`998e79767212f35d481388db52be21816b6b8d32`. Preparation does not authorize a
registry write, shared installation, main update, migration or PR152 merge.

## Current review and evidence

No new Omar review was present at this observation. His December 10 Request
Changes remains; the protected-PR implementation response and formal re-review
request are already on PR152. No review was dismissed or marked resolved here.
The 998e797 checks remain historical evidence: 22 successful check runs, two
dispatch-only jobs skipped, SonarCloud/Trivy/Gitleaks green. New preparation
changes require their own CI validation after pushing the feature branch.

The four final controller scans from December 12 are reused, not rerun merely
to make another green report. Their runtime config digests are checked against
the exact OCI archive and local image index. Eight publication-guard tests pass,
including archive-byte corruption and refusal of the review projection as an
execution payload.
No remote digest is claimed before publication and digest-pull verification.

## Publication-only authorization

Authorization payload: `output/issue40-publication-20261212/publication-plan.json`.
SHA256: `4366a5f95248c37f99ad7437d5092c30109278989da4ad4dbac92e18e19ccaaf`.
This is an immutable approval candidate, not a published inventory. Its fields
include local index, platform manifest, runtime config, archive/scan checksums,
scan times and the exact expected remote reference. It explicitly says
`published: false` and `publication_authorization: required`.
The committed review projection `deploy/images/gitops-controllers/publication-candidate.json`
uses normal LF endings (SHA256 862fa89c65a67a7dc91dc3eb4eeecaa39d8b5d905b7c0d9bc0065802237eb67d). It exposes the same
identities/checksums and separates destination repository/tag into distinct OCI
fields. This avoids a generic-key false positive on the public sealed-secrets
package/tag without obfuscation or a scanner exclusion. It is not the execution
payload. Publication uses the original unchanged payload and requested checksum
above; no reconstructed or normalized copy may replace that authorization.
Future generated plans use explicit UTF-8/LF. No Git whitespace check is disabled.

| GHCR package under ghcr.io/reda253/fintech-mlops-lsi/controllers/ | Validated local source | Expected local index prefix |
|---|---|---|
| argocd | fintech-argocd:3.6.4-security2 | 94b04162a113 |
| redis | fintech-argocd-redis:8.6.4-security1 | 143c8c6403c2 |
| dex | fintech-dex:2.46.1-security1 | 845800941adc |
| sealed-secrets | fintech-sealed-secrets:0.41.2-security1 | b1d86e198dce |

Each unique tag contains the full recipe commit and its image-index prefix.
Full digests are in the candidate; these prefixes are not deployment pins.
No `latest` tag or existing business image package is involved. Preserve old
images and archives. Never rebuild only to change labels: doing so would change
the validated identity. Upstream OCI revision labels are not rewritten to
pretend the local recipe commit is the upstream source revision.

Credential checkpoint after authorization: the Docker credential store has no
GHCR entry. The existing GitHub login is ASSIL-Dev1 with gist/repo/workflow
scopes and no write:packages; its token was not used on GHCR or granted new
rights. Publication therefore has not started. The user was asked to complete
`docker login ghcr.io` securely with an authorized publisher account. No token
was printed, saved in Git or requested through chat.
After the user reported login completion, an exact Windows-store check still
returned no GHCR entry (desktop-linux; config file unchanged since December 9).
The terminal/context discrepancy is being clarified. No registry push, tag
overwrite or remote digest verification is claimed.

Publication-only authorization for the original checksum above was explicitly
granted by the user in this chat. Shared installation remains unauthorized. It covers these four
packages only, default private visibility, subsequent digest pulls and scans;
it does not cover shared writes or making packages public. GitHub documents
private initial visibility, classic PAT authentication for local clients, and
read:packages/write:packages scopes. An Actions publisher can instead use its
repository GITHUB_TOKEN, but that is not silently borrowed for this local
publication. Do not request delete:packages or unnecessary repo access; the
publisher must actually have permission in the reda253 namespace.
[GitHub Container Registry authentication and visibility](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry).

Keep credentials in the approved Docker credential store/login flow; never
print, commit or ask for a token in a PR/chat. Git credentials are not reused
implicitly for packages. Authorization alone does not prove login or package
creation rights. A credential failure is a blocker, not permission to use a
different namespace or change visibility.

## Procedure after publication is explicitly authorized

1. Verify the approved candidate checksum and all source IDs/checksums again.
   Scans must be no older than 24 hours; if stale, refresh the scan/plan and
   obtain approval for the replacement payload. Do not alter the approved file.
2. Verify namespace credentials and that a destination tag is not occupied by
   another digest. Treat auth/network failures as unresolved, not as proof of
   absence. Stop on conflict; never move existing tags or delete a partial run.
3. Tag **by the approved immutable local index ID**, not by a mutable source
   tag, then push each exact destination tag. Save the actual push exit/digest.
   No push command is run by `controller_release.py`.
4. Pull each `expected_published_ref` by digest from GHCR. A local Docker ID is
   not a remote publication receipt. Save pull exit code, completion UTC and
   filtered inspection containing Id and RepoDigests. A rewritten remote index
   must stop verification rather than being silently accepted.
5. Export each newly pulled image to a new archive and scan with the same
   pinned Trivy and `--scanners vuln,secret --severity HIGH,CRITICAL --exit-code 1`.
   Run bounded sequential containers with no Docker socket; retain all logs and
   JSON. The post-pull report must match the approved runtime config and be
   timestamped after the pull. Do not reuse a pre-publication scan as this proof.
6. Collect all four records in a JSON mapping keyed by controller name. Each
   record requires `pull_exit_code`, `pull_completed_at`, `pulled_ref`,
   `inspection` and the post-pull `scan` file path. Verify complete evidence:

```powershell
python -B deploy/bootstrap/controller_release.py verify --spec output/issue40-publication-20261212/publication-plan.json --evidence output/controller-pull-evidence.json --output output/controller-published-receipts.json
```

The verifier reads recorded evidence; it does not perform publication or a
network pull. Record outputs from real successful commands, never hand-written
success values. Receipt verification does not authorize shared installation.
Only verified remote digests may generate install image overrides; the local
`preview-image-values.UNPUBLISHED.json` is never an installation inventory.

## Shared read-only baseline and ownership

Current kind-fintech: three Ready nodes, all eight business Deployments
available, PostgreSQL/RabbitMQ Running. Original data volume IDs remain
`pvc-90f49cce-39b8-449c-8d29-1679313a4d52` and
`pvc-ab83bed1-d37d-4210-a659-c42d56a30cf8`, both Bound. No Argo or Sealed
Secrets CRD/controller or conflicting bootstrap ClusterRole was found.

All eight Deployment and Service selectors match the rendered candidate;
replicas also match. No ownerReference, Argo tracking or Helm release annotation
was found on these objects. Deployment field managers are kubectl-create and
kube-controller-manager; these are normal field managers, not conflicting
Application owners. There is no current conflict that justifies Force/Replace,
force-conflicts, removing ownership metadata or deleting/recreating objects.
After authorization, use an ordinary reviewed apply/sync with pruning disabled,
keep existing selectors/ClusterIPs, and compare all original UIDs afterward.
Stop if actual future ownership differs from this baseline.

Secret **key names only** were checked; no values were printed or exported.
Existing DB and RabbitMQ Secrets contain username/password; TLS contains
tls.crt/tls.key. Required auth-signing, auth-bootstrap-admin, customer-hmac and
p4-e2e-accounts remain absent. Never generate a replacement HMAC key for
existing fingerprints without the owner's verified recovery procedure.

The registry pull Secret controller-registry is also not provisioned. Private
controller images need pull access in both argocd and kube-system before their
pods can start. Bootstrap this credential only with shared-write authorization;
use a read:packages credential and seal the durable form with the new target
cluster's certificate. Never copy the laboratory sealing key.

## Capacity and privileged controller bootstrap (separate approval)

Observed Docker working sets: lab node about 1.66 GiB, main nodes about
0.78 + 1.78 + 1.53 GiB, plus about 46 MiB of read-only Git fixtures. Docker's
allocation is 7.603 GiB; Windows free memory was 1,140,940 KiB. The restore
laboratory remains stopped. No node/cluster was stopped or restarted here.

Lab controller measurements were Argo 104/34/49/21/8/57/35 MiB and Sealed
Secrets 20 MiB: approximately 328 MiB at that observation, not peak capacity.
Proposed `deploy/gitops/controllers/shared-resource-values.yaml` is partial,
not installable by itself. It reserves 528 MiB for steady Argo components and
caps them at 1,152 MiB; Sealed Secrets adds proposed 32/128 MiB. The one-time
Redis credential hook is separately bounded at 64/128 MiB. Dex's proposal is
64/128 MiB because its observed 49 MiB leaves inadequate margin under 64 MiB.
These are reviewed candidates, not runtime-tested shared limits or a capacity GO.
Any additional lab pause requires authorization and fresh measurements.

Same validated chart: argo-cd 10.17.1, OCI chart digest
sha256:d730f2268e0659a86e73a14ffa18591fe6036f07d05b97255f3a0fb69769e368.
Preview render includes CRDs, cluster RBAC and a Redis-init hook. Controller
and server ClusterRoles contain upstream wildcards; AppProject scope does not
replace Kubernetes RBAC. Installation therefore needs explicit privileged
bootstrap approval, not merely a successful operator `auth can-i` check.
Shared CNI is kindnet; NetworkPolicy enforcement is not demonstrated there.
Keep the separate network Application manual until its enforcement gate passes.

Controller-only bootstrap registers **no business Applications**. Keep the
server ClusterIP/private with no ingress. For a genuinely fresh Helm install,
the Redis-init hook must run (or its Secret be safely provisioned first);
blindly copying the laboratory upgrade's `--no-hooks` would leave Redis without
credentials. Require the namespace/release/hook resources to be absent before
that fresh-install path; retain its resources afterward. Future upgrades reuse
values/credentials and skip hooks, as validated in the lab. Back up the newly
created target sealing key securely outside Git and test a strict synthetic
SealedSecret. No bootstrap/apply command has been executed on kind-fintech.

## Business adoption and controlled automatic-CD proof (later approval)

Do not sync team-cd yet: team-release still pins source 64b1d7d, while shared
pods use e9a57d9; there is no fresh reviewed inventory of the intended release.
The PostSync image still has REPLACE_WITH_COMMIT_SHA. Its target/fixture/trust
ConfigMaps and credentials are absent. Its checks also require ml-service,
but the shared ml namespace has no workloads. These gates cannot be hidden by
skipping the hook, substituting an alias or changing health criteria.

No fresh full-shared-database backup/restore evidence was located in accessible
local output. Omar's remote MLflow-schema-only bundle is not a substitute for
the full fintech backup, owners/ACLs, signing/HMAC material and recovery plan.
Complete and approve those prerequisites and any migration window before the
first real service rollout; controller publication is not migration approval.

After approved manual adoption is Healthy, propose the Git change enabling
only the reviewed team Application's automated sync/selfHeal, prune=false,
allowEmpty=false, retaining HPA replica ignore and refresh rules. Obtain its
own shared activation approval. PR152 must be merged by an authorized
maintainer, or another explicitly approved source revision made available;
this agent does not merge it or write main.

For the controlled proof, use a reviewed Git-only annotation on the existing
frontend Service metadata, not its Pod template, selectors, ports or image.
Example key: fintech.local/gitops-proof, with an approved unique marker. This
avoids a workload restart or schema change. Keep PostSync enabled; its approved
synthetic E2E fixtures/accounts and healthy backends are required before testing.
Do not describe a hook that writes approved synthetic transactions as read-only.
Observe Argo tracking the exact new Git SHA automatically, Service annotation
appearing, continuous frontend health and unchanged Pod/Service/PVC UIDs.
Revert only that marker through reviewed Git after the approved demonstration.

## Evidence and closure

Retain approved payload hash, real push/pull exits, remote digests, post-pull
scans, reviewed RBAC, before/after UIDs/secret-key inventory, capacity samples,
exact Git source/operation revisions, all adopted Application statuses, rollout
and health logs. Take **actual dashboard screenshots** after the authorized
shared installation, with cluster/context/revision identifiable and no secrets.
No shared dashboard screenshot exists while its controllers are absent.

The existing five laboratory Applications remain Synced/Healthy at their prior
revisions; this was observed without replaying fault or migration tests. Lab
evidence does not prove shared adoption. Issue40's documented/tested/team-demo
definition of done remains incomplete; do not add Closes #40 or check off the
team demonstration before an actual approved demonstration and acknowledgement.

Read-only artifacts are private under output/issue40-publication-20261212/;
the committed candidate contains no credentials, data dumps or secret values.

## Later execution checkpoint: registry namespace denial

The user completed Windows Docker login. The Docker account and PAT owner
are ASSIL-Dev1; the existing PAT declares repo and write:packages. This
supersedes the initial missing-login checkpoint above. No token value was
printed, stored in Git or given additional scopes by this agent.

Read-only registry checks returned HTTP404 for all four unique planned tags.
After rechecking the original approved payload checksum and exact images,
only the Argo push was attempted. It exited 1 with the actual registry error
`permission_denied: create_package`. The process stopped before Redis, Dex
and Sealed Secrets. A second authenticated read-back returned HTTP404 for
all four planned manifests. No successfully published digest, visibility change
or shared installation is claimed. The new local Argo tag is not proof of
registry publication. Nothing was deleted as a recovery action.

The remaining publication blocker is namespace creation permission in reda253,
not another publication consent or a failed image security scan. Reda was
asked in issue40 to coordinate an authorized owner/publisher and private handoff
of the exact validated artifacts if needed. Do not publish dummy seed images,
change namespace, rebuild different candidates or bypass package permissions.
The original four-image approval payload remains unchanged. Installation still
needs its separate authorization after successful digest pulls and fresh scans.

Preparation commit 16f73802f2a7cb4cc3bad146908511f80a20d5cd passed its checks
once Transaction's Maven Central HTTP429 was retried at that job only; no
Transaction source or security threshold changed. Final current-HEAD CI is
tracked on PR152, rather than attributing old-HEAD results to a new doc commit.
The shared cluster, PVCs and five Healthy/Synced lab Applications are preserved.

## CI download resilience, 13 December

Maven Central returned HTTP429 before Maven could start tests in two separate
remote runs: Transaction on preparation commit 16f7380, then Notification on
1a7e6f4. The latter HEAD had 21 successful checks, two dispatch-only skips and
one failed image build. Both failures identify the official Maven distribution
ZIP download, not a test or security failure.

The CI Java Docker build commands now use docker_build_retry.py: at most three
attempts, with 10s and 30s waits, only when both the wget HTTP429 signature and
the exact official Maven distribution URL appear. Other failures immediately
preserve their exit code. Docker output stays visible; no security steps,
thresholds, Maven pins, mirrors or application Dockerfiles are changed. Seven
unit tests cover bounded retries, preserved failures and rejected commands.
The final remote result must be read on PR152 at the resulting HEAD.
