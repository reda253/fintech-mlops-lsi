# Private controller mirror publication

> **D69 supersedes this publication route:** Reda approved local kind loading for Argo CD, Redis, Dex, Sealed Secrets and PostSync only. Follow [local delivery](local-kind-controller-delivery.md). All redistribution/publication blocks stay intact; application image publication is unchanged. The historical workflow below must not be triggered for this local route.


This change extracts the existing P4 controller security rebuilds into
`.github/workflows/mirror-images.yml`; it does not install controllers or adopt
shared Kubernetes resources. Reda reviews and merges this PR, then explicitly
runs the workflow from the current `main`, with `confirm_publish=true`.
No publication has been performed during PR preparation.

## Inputs and security gates

The four Dockerfiles pin upstream images by SHA256. `sources.lock.json` pins
five source archives and the Go builder. `dependencies.lock.json` pins 84 OS
archives by exact version, HTTPS URL, byte length and SHA256, and ten Go module
manifests by SHA256. The committed `go.sum` files authenticate module contents.
The existing focused upstream tests and patched Go dependencies are retained.
No live `go get`, `go mod tidy`, APT upgrade or APK version resolution occurs
in the publication build. Final Docker builds use `--network none`.
A missing/changed package or source fails closed: refresh locks in a reviewed PR,
never fall back to an available unpinned version. Repository mirrors may remove
old archives, so pinned inputs are integrity guarantees, not availability guarantees.

The native APT/APK resolvers originally downloaded the frozen archives using
signed package indexes. These archives and build outputs are not committed.
The runner downloads only the locked HTTPS objects and checks every hash/size.
The builder installs its locked compiler/tool packages before rebuilding the
five binaries, running their original focused tests and `go mod verify`.
This does not claim bit-for-bit reproducibility of all compiler outputs.

Trivy0.70.0, installed through a SHA-pinned action with the current advisory DB,
scans all four images for vulnerabilities and secrets before the first push.
Any HIGH/CRITICAL finding fails the run. There is no ignore, lowered threshold
or `continue-on-error`. Each pushed image is pulled by manifest digest, matched
to the local image configuration ID, checked private and rescanned. Only
allowlisted scan summaries, locks, recipe/binary hashes and immutable references
are retained; raw secret matches, credentials and image archives are not uploaded.

## Identity, duplicate runs and visibility

Only Reda (`reda253`, also checked as rerun actor) may publish from an exact,
current `main` commit. The job has only `contents: read` and `packages: write`.
The repository's ephemeral `GITHUB_TOKEN` is used for GHCR via stdin; no GitHub
PAT is used for publication. Existing configured Docker Hub read-only credentials
only authenticate public upstream pulls. The workflow never changes visibility.
New GHCR packages default to private; existing non-private packages fail preflight.
An existing package must grant this repository's Actions write access; a403 is
an owner-configuration blocker, not a reason to add another token.

The shared `controller-publication` concurrency group prevents overlapping runs.
Tags are `mirror-<full main SHA>` and all four must be absent before any push.
A rerun for an already published commit is rejected. Deployments consume the
recorded `@sha256:...` references, not mutable tags. GHCR itself does not enforce
immutable tags: this workflow refuses replacement, while owner access remains a
separate trust boundary. Check main again immediately before each push.
If main advances, a post-scan fails or only some images publish, the run fails;
retain the private partial publication and require Reda to review a fresh commit.
Do not delete images or overwrite tags to recover. No workflow can make four
separate registry pushes atomic.

## Local validation scope

The first local build reused the five previously validated P4 binaries and
successfully built four runtime images with frozen OS archives. Fresh Trivy
found Redis clean but rejected Argo, Dex and Sealed Secrets: the older Go1.27.3/
1.27.4 toolchains and x/net0.62.0 now have HIGH advisories. Argo also needed
updated login.defs/passwd packages. Those failures are retained as evidence;
previous clean scans are not current publication approval.

The candidate therefore pins Go1.27.5 (Alpine3.24), ArgoCD3.6.6, x/net0.64.0
and its minimum compatible Go modules, plus the two Ubuntu fixes. The refreshed
Go manifests pass Trivy filesystem HIGH/CRITICAL scanning. The five-tool
rebuild completed successfully. Its focused upstream suites recorded 9247 PASS
and1031 SKIP test/subtest events, with no failures. Existing upstream skips
are not counted as passes. Dex entrypoint adds9 passed tests after the final
image scan exposed that additional Go binary.
The owner workflow rebuilds/scans the exact reviewed commit again before any
publication. PR CI runs offline guards/integrity/archive tests, never publication.

Bootstrap authentication is described in [private controller bootstrap](ghcr-controller-bootstrap.md).

Sources: [GHCR authentication and private defaults](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry),
[workflow concurrency](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/control-workflow-concurrency).

## Publication blocker found during final validation

The pinned Argo3.6.6 upstream image was scanned on18December with the current
Trivy database. It still contains x/net0.62.0 in argocd/Helm and Go1.27.3 in
Pebble / Go1.27.4 in Helm. The existing P4 replacements do not replace those
three binaries. Even the newer stable Argo3.6.7 source still declares x/net0.62.0.
Consequently the four-image publication is NO-GO, irrespective of PR CI passing.
The all-four-before-any-push gate remains active, so no subset is published.

An expanded rebuild needs its own qualified inputs and tests: argocd embeds UI
assets that must be preserved, and Helm's source archive contains intentional
hostile symlink fixtures which the existing extraction filter correctly rejects.
No unsafe extraction exception, reduced scan threshold, binary removal, UI-less
replacement or new unvalidated build path is included here. Exploratory inputs
remain private outside Git. The remaining fix must be validated before Reda
dispatches publication. Code review/merge and publication are separate gates.

Remote checkpoint: all17 PR checks passed on a113006d6d4a4e00c2aa0643976b7e7620429b74.
This includes SonarCloud and security checks on repository inputs, not execution
of the manual controller publication job. Local runtime scans are separate evidence.

## Final integration checkpoint — 19 December2026

| Candidate | Existing final validation | Remaining publication blocker |
|---|---|---|
| Redis8.6.4 | Offline build; Trivy HIGH/CRITICAL+secret exit0 | None found in retained scan |
| Sealed Secrets0.41.2 | Rebuilt controller, help smoke and final Trivy exit0 | None found in retained scan |
| Dex2.46.1 | Rebuilt dex/gomplate AND original docker-entrypoint; inherited-entrypoint version/help smoke; final Trivy exit0 | None found in retained scan |
| ArgoCD3.6.6 | Offline build and client smoke exit0; final Trivy exit1 |16 HIGH findings across argocd, Helm and Pebble |

The16 findings cover CVE-2026-97044, -97047, -97048, -97049, -97050 and
-97053. argocd/Helm still embed x/net0.62.0 (fixed in0.64.0); Pebble embeds
Go1.27.3 and Helm Go1.27.4 (fixed in1.27.5). The updated Ubuntu shadow/libc
packages and rebuilt git-lfs/Kustomize no longer appear in that final finding
list. All retained final image scans report zero secrets. Dex's earlier six
stdlib findings in its inherited entrypoint are resolved in candidate-v3.

Evidence is preserved privately under output/p4-mirror-20261218/:
candidate-validation.json, dex-v3-result.json, dex-v3-scan.json, the existing
Redis/sealed scan reports, entrypoint-v3/ and their build/functional logs.
These are local validation results; no GHCR manifest digest, remote pull or
post-publication scan is claimed. The downloaded Node image and exploratory
inputs are preserved; no UI rebuild or further dependency upgrade is started.

Code can move to Ready for review after its exact HEAD passes normal CI and
required reviews. The main-only owner dispatch defaults to false and all four
strict pre-scans precede any push, so merging this guarded implementation
does not publish images or deploy resources. Argo's remaining findings block
publication of ALL four images, not integration of disabled code. Reda must
not dispatch a known-failing full rebuild; further corrective rebuilds require
the user's separate authorization. Shared adoption, private-pull bootstrap and
capacity/chaos campaigns remain separate authorized operations. No shared
experiment is required solely to merge code whose activation gates stay closed.


## Exact PR #166 Argo evidence and publication checkpoint (26 December)

PR166 HEAD f0c9b50f61a2899f198836946850b3a164e843dc, merge a650cfeb4186ec832ef1d86d8918ef2f852203c4.
Successful job: https://github.com/reda253/fintech-mlops-lsi/actions/runs/50626162250/job/156214648963
Artifact controller-rebuild-50626162250-1 (126693 bytes, available when inspected): https://github.com/reda253/fintech-mlops-lsi/actions/runs/50626162250/artifacts/17366451842
Exact trivy-summary.json: created2026-12-20T12:51:02.327362136Z; image_config_id sha256:6d21e83f65934d8a4fece296f2a083f3c0efe1731de2708d87c6d3c3dad0faf9; vulnerabilities=[], secret_findings=0. scan-status.txt records Trivy exit code0. ui-result.txt confirms UI HTML and referenced local JS/CSS HTTP200. Evidence was downloaded/read, not rebuilt; this does not establish live shared adoption or waive fresh publication scans.

mirror-images.yml inspected at main376fc6853990eb721b2a061064924a104a20ca92 reuses validated Argo/UI tools and locked inputs, requires four blocking pre-push scans, and verifies private digest pulls/config IDs plus post-pull scans. Reda must confirm current reviewed main, package write access, private visibility and conflict-free commit tags, then manually dispatch from main with confirm_publish=true:

```sh
gh workflow run mirror-images.yml --repo reda253/fintech-mlops-lsi --ref main -f confirm_publish=true
```

Instruction only: no dispatch performed. Retain controller-mirror-<run>-<attempt> with all four real digest refs and clean post-pull scans. Stop on partial failure; never force an existing tag, make packages public or use a local config ID as a published manifest digest. Adoption needs separate authorization and an exact Git diff.

### Separate application release

publish-images.yml/registry_release.py targets eleven modules: api-gateway, auth-service, customer-service, transaction-service, risk-service, notification-service, audit-service, frontend, ml-service, simulator and postgres. Current team-release source64b1d7d predates recent application/security/JWT changes. Obtain a complete current compatible registry-release.json, reusing existing validated matching-source receipts when available rather than rebuilding just to retag.

The business stack needs reviewed seven-Java/frontend/real-ML digests; simulator stays stopped in campaigns. Postgres publication is not permission to upgrade the existing data instance. The existing application workflow produces the complete eleven-target inventory. RabbitMQ, MLflow and the four controllers are not those application targets and need their separate approved identities. PostSync is published separately by p4-validation.yml after this PR is reviewed and merged. No security threshold or manifest is relaxed by these instructions.


## Superseding public policy approved by Reda

Only validation/postsync and controllers/{argocd,redis,dex,sealed-secrets} are approved public. Older private-only instructions above are historical. See ../THIRD_PARTY_LICENSES.md for exact scope, source/notices blockers and first-publication staging procedure. Automated guards require an existing public package and reject404/private/internal; they never change visibility. Public images require no imagePullSecret; other private packages and all database/Git/dispatch/application credentials remain private. Fresh empty Docker client config pulls the published digest anonymously after push, with unchanged content/provenance and security scans. Anonymous validation is PENDING until publication. Redistribution approval/source receipt is a separate blocking guard; public visibility approval alone does not clear GPL/AGPL obligations.
