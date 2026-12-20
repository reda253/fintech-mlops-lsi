# Issue #40 — Argo controller correction and acceptance

The retained Argo 3.6.6 runtime scan reports 16 HIGH findings and zero secrets.
Redis, Dex (including its rebuilt entrypoint) and Sealed Secrets passed their
retained HIGH/CRITICAL image scans. Keep the four-image pre-publication gate.

| Binary | Findings in the retained runtime image | Minimum correction |
|---|---|---|
| /usr/local/bin/argocd | 2 from x/net 0.62.0, CVE-2026-97044 and CVE-2026-97047 | Keep Argo 3.6.6 and its Go 1.27.5 toolchain. Use the resolved x/net 0.64.0 module lock and build the complete multicall binary with its official UI bundle. |
| /usr/local/bin/helm | 2 from x/net 0.62.0 and 6 from Go 1.27.4 | Keep Helm 4.3.3. Build with Go 1.27.5 and the resolved x/net 0.64.0 lock. |
| /usr/bin/pebble | 6 from Go 1.27.3 | Use official Pebble 1.33.5 for linux/amd64 after compatibility and final-image validation. |

The six stdlib CVEs are CVE-2026-97044, CVE-2026-97047, CVE-2026-97048,
CVE-2026-97049, CVE-2026-97050 and CVE-2026-97053. These are 16 binary/package
findings across six distinct CVE IDs. The latest stable Argo 3.6.7 and Helm
4.3.3 source manifests still declare x/net 0.62.0. Existing resolved candidates
use x/net 0.64.0 and the compatible Go dependency set selected by the resolver.
Versions of the other three controller images, the Ubuntu package lock,
git-lfs and Kustomize remain the same in this correction proposal.

The official [Pebble release](https://github.com/canonical/pebble/releases/tag/v1.33.5)
archive was downloaded and matched the release SHA-256
`8cfb6d9cb44f63f30af5bbe662e0d5362f1c7911085e2e351c868fac11ca96f3`.
The extracted binary SHA-256 is
`419292a1b737055280b5c8e658189f809b0461552a9f52dc8e8498ea39f6b0be`.
The cached Go tool verified the binary metadata reports Pebble 1.33.5,
Go 1.27.5 and x/net 0.64.0. This verifies the replacement input.
Final image and runtime compatibility remain pending.

## Bounded build and verification

1. Reuse SHA-pinned Argo 3.6.6 and Helm 4.3.3 sources and their locally
   resolved module manifests. Preserve the source extraction confinement.
   Helm contains intentional external-symlink test fixtures. Treat these as
   fixtures in isolated tests and keep the normal archive filter strict.
2. Build the upstream Argo UI from its frozen pnpm lock and pinned Node builder.
   Supply the resulting ui/dist/app to the upstream multicall build, with
   the existing app/version metadata. Pin and verify the pnpm distribution
   and commit-pinned UI tarball before the extended build. Preserve the
   embedded asset tree and every existing controller entrypoint symlink.
3. Replace only argocd, Helm and Pebble in the Argo candidate. Preserve runtime
   user, entrypoint, image layout and current locked OS packages. Build and scan
   the final Argo image at HIGH/CRITICAL, including secret scanning. Validate
   server startup, login page and referenced JS/CSS loads, renderer behavior,
   repo/controller roles and the existing Pebble command contract.
4. Attach final image and test evidence to a reviewed correction. After
   authorization Reda dispatches the existing mirror from main. Verify all
   four immutable published digests and successful post-pull scans.

The extended Argo UI/Go and Helm build awaits authorization. The previous host
measurement of roughly 954 MiB free RAM favors a suitably sized isolated runner.
No publication job can serve as the test vehicle for the candidate.

## Shared bootstrap after adoption authorization

Use the [private pull credential procedure](ghcr-controller-bootstrap.md)
with approved read-only package access and `ghcr-pull` in `argocd` and
`kube-system`. Record only Secret name/type, namespaces and pull results.
Before first sync, review fresh backup receipts, exact application images,
target-context RBAC and ownership diff. Begin with the approved manual sync
with pruning disabled. Verify original PVC identity and business readiness.
Then authorize one controlled Git change and verify that the expected revision
was applied automatically, that managed Applications reach Synced/Healthy
and that application health is maintained. Retain timestamps, operation logs
and screenshots. Keep issue #40 open until the team demonstration is done.
