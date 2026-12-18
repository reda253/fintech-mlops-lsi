# Private controller mirror publication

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
Go manifests pass Trivy filesystem HIGH/CRITICAL scanning. A fresh five-tool
rebuild and its preserved upstream tests are being validated locally; final
runtime image results must be recorded before calling this candidate validated.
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
dispatches publication; this PR stays Draft.

Remote checkpoint: all17 PR checks passed on a113006d6d4a4e00c2aa0643976b7e7620429b74.
This includes SonarCloud and security checks on repository inputs, not execution
of the manual controller publication job. Local runtime scans are separate evidence.
