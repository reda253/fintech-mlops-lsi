# Third-party licenses for the five approved GHCR packages

Scope: validation/postsync and controllers/{argocd,redis,dex,sealed-secrets} under ghcr.io/reda253/fintech-mlops-lsi ONLY. Public visibility is approved by Reda. This file is NOT a legal clearance, source offer or a declaration that all binary redistribution obligations are satisfied. Publication stays blocked by deploy/images/gitops-controllers/redistribution.json until corresponding source, notices and the exact final-image inventory are reviewed. No other package visibility is changed.

## Verified upstream components

License texts are copied without modification under third_party/licenses/, with their source URLs, exact commits and SHA256 in sources.json. Retain the complete files, disclaimers and any applicable upstream NOTICE; the table does not replace them. The absence of a repository-root NOTICE is not evidence that dependency/per-file notices do not exist.

| Component | Exact version | Verified upstream license | Official source / pinned reference | Retained license |
|---|---|---|---|---|
| git-lfs | v3.8.1 | MIT, with included Go BSD notice | [a662a6dbfedf706cfa9fc7a5b7bcc7ba2e2c8a65](https://github.com/git-lfs/git-lfs/tree/a662a6dbfedf706cfa9fc7a5b7bcc7ba2e2c8a65) | [third_party/licenses/git-lfs.txt](third_party/licenses/git-lfs.txt) |
| kustomize | kustomize/v5.8.3 | Apache-2.0 | [6e4452f7b136fb9a261afe60830867a875183a71](https://github.com/kubernetes-sigs/kustomize/tree/6e4452f7b136fb9a261afe60830867a875183a71) | [third_party/licenses/kustomize.txt](third_party/licenses/kustomize.txt) |
| sealed-secrets | v0.41.2 | Apache-2.0 | [51799eb6dd970239e356c1ccffd354fe74408700](https://github.com/bitnami-labs/sealed-secrets/tree/51799eb6dd970239e356c1ccffd354fe74408700) | [third_party/licenses/sealed-secrets.txt](third_party/licenses/sealed-secrets.txt) |
| dex | v2.46.1 | Apache-2.0 | [75eb19238e10fc4750e7efb05a4031b254b04029](https://github.com/dexidp/dex/tree/75eb19238e10fc4750e7efb05a4031b254b04029) | [third_party/licenses/dex.txt](third_party/licenses/dex.txt) |
| gomplate | v5.2.0 | MIT | [117c916d306b2239081656622f00b802c82c16a0](https://github.com/hairyhenderson/gomplate/tree/117c916d306b2239081656622f00b802c82c16a0) | [third_party/licenses/gomplate.txt](third_party/licenses/gomplate.txt) |
| argocd | v3.6.6 | Apache-2.0 | [3d73af9026d331c8f939192cf76d7114dd39d8b7](https://github.com/argoproj/argo-cd/tree/3d73af9026d331c8f939192cf76d7114dd39d8b7) | [third_party/licenses/argocd.txt](third_party/licenses/argocd.txt) |
| helm | v4.3.3 | Apache-2.0 | [cd79a8946f4c14b5c153fe988f14d0b2fe32f11c](https://github.com/helm/helm/tree/cd79a8946f4c14b5c153fe988f14d0b2fe32f11c) | [third_party/licenses/helm.txt](third_party/licenses/helm.txt) |
| pebble | 1.33.5 | GPL-3.0 (version 3 in source headers) | [d9e4c1981bc1b299324b46e29c34d60d2b4574eb](https://github.com/canonical/pebble/tree/d9e4c1981bc1b299324b46e29c34d60d2b4574eb) | [third_party/licenses/pebble.txt](third_party/licenses/pebble.txt) |
| redis | 8.6.4 | AGPL-3.0 option selected for proposed distribution; tri-license upstream | [554429ff13371da49a534a39d2328754f49efd0b](https://github.com/redis/redis/tree/554429ff13371da49a534a39d2328754f49efd0b) | [third_party/licenses/redis.txt](third_party/licenses/redis.txt) |
| cpython | 3.12.15 | PSF license and historical notices in upstream LICENSE | [e848e4b09ca4bc67c0041c9ce7526dae471d4c36](https://github.com/python/cpython/tree/e848e4b09ca4bc67c0041c9ce7526dae471d4c36) | [third_party/licenses/cpython.txt](third_party/licenses/cpython.txt) |
| argo-ui | f941b0a | Apache-2.0 | [f941b0a3ca094066dd9d5e002f48acdc5fda45a0](https://github.com/argoproj/argo-ui/tree/f941b0a3ca094066dd9d5e002f48acdc5fda45a0) | [third_party/licenses/argo-ui.txt](third_party/licenses/argo-ui.txt) |
| go-runtime | 1.27.5 | BSD-3-Clause | [f5502b774a978526436e7e00b1ddcdd37467d183](https://github.com/golang/go/tree/f5502b774a978526436e7e00b1ddcdd37467d183) | [third_party/licenses/go-runtime.txt](third_party/licenses/go-runtime.txt) |

## Notices and redistribution duties

- Git LFS: retain the full MIT notice, including `Copyright (c) 2014- GitHub, Inc. and Git LFS contributors`, and its additional Go/dependency notices.
- Gomplate: retain its MIT permission/disclaimer and `Copyright (c) 2016-2023 Dave Henderson`.
- Go standard runtime: retain `Copyright 2009 The Go Authors.` and the BSD conditions/disclaimer. Embedded third-party modules have their own licenses; go.sum authenticates content but is not a license inventory.
- Argo, Argo UI, Helm, Kustomize, Dex and Sealed Secrets: retain Apache2 texts, applicable NOTICE and per-file copyright/attribution; identify modifications and retain patent/license notices. Do not invent copyright years from the license template. Upstream authors' and dependency notices must travel with the distributed image/source bundle.
- Python: retain the entire historical/PSF LICENSE and third-party stdlib notices; the cached PostSync candidate reports Python3.12.15, Alpine3.24.3 and a stdlib LICENSE file. Its final CI image must be inventoried before clearing distribution.

## Redis 8.6.4 — AGPLv3 option and modules

Official upstream LICENSE.txt at commit554429ff13371da49a534a39d2328754f49efd0b provides RSALv2 / SSPLv1 / AGPLv3 alternatives. The proposed distribution uses the AGPLv3 option, not the obsolete blanket BSD classification. Preserve REDISCONTRIBUTIONS.txt (`Copyright (c) 2006-Present, Redis Ltd. and Contributors`) and its BSD3 notice for the applicable portions.

Actual existing locked Redis candidate fintech-mirror-redis:locked-20261218 was inspected read-only with network disabled: redis-server reports8.6.4, jemalloc5.3.0; modules present are redisbloom.so, redisearch.so, redistimeseries.so and rejson.so. Core license verification does NOT clear those modules or their bundled libraries. The upstream8.6.4 README warns that optional Intel LeanVec/LVQ optimisations are incompatible with the AGPL/SSPL options. Their absence/build flags and all module source identities must be established for the exact final bytes; file names alone cannot establish this. Do not publish this binary bundle under an assumed AGPL-only interpretation before that review.

For object-code distribution, satisfy applicable AGPL/GPL section6 Corresponding Source requirements, including modifications, module/dependency source and necessary build/install scripts, by an appropriate compliant method. Prefer equivalent-access, no-charge source download accompanying each immutable binary digest, with source SHA256 and retained license texts; a generic upstream homepage or this table is insufficient. Modified AGPL network deployments also need applicable section13 source-access compliance. A lawyer/authorized license reviewer must resolve uncertain combined-work/module boundaries; do not assert that all surrounding FinTech services automatically inherit AGPL or that no obligations apply.

## Pebble in Argo — Canonical, not the unrelated Let's Encrypt project

The locked binary is canonical/pebble v1.33.5, release archive SHA2568cfb6d9cb44f63f30af5bbe662e0d5362f1c7911085e2e351c868fac11ca96f3. The tag resolves to d9e4c1981bc1b299324b46e29c34d60d2b4574eb; COPYING is GPLv3 and cmd/pebble/main.go says GNU GPL version3, with `Copyright (c) 2014-2020 Canonical Ltd`. Do not use the license of letsencrypt/pebble.

Redistributing the embedded executable requires retaining GPL text/notices and satisfying its Corresponding Source obligations for the precise released binary and linked dependencies/build scripts. The release tarball checksum establishes binary identity, not source completeness. Preserve upstream source plus the exact build/dependency recipe and local changes, and an accessible source delivery mechanism. A GPL executable aggregated with other programs does not by itself settle every component's license compatibility; review the actual distribution boundaries. Missing source availability is a publication blocker.

## OS/image contents and unresolved completeness

Recipe bases are pinned in the five Dockerfiles: Argo v3.6.6 image f9e5538c04b2939ba54b4b880af4eeefd5cd8a87b4c64c8eb7bafb2e7fa057dc; Redis8.6.4 image2cc044fc5a07c9b701f8f1255a309ae9ad7856e694ac03513bf3648c01e40763; Dex2.46.1 image65b72ca0f4b0bf6d4ada84ec21da8851782563404ac7b8f926923d27ceced9ab; Sealed Secrets0.41.2 imagee63ec6ec2b12a471bf781081bd370a93ca7b7b3999e5b9243341379aeb801d0b; Python baseb658b05ce9c4eb97ec6fc19424818a1f31993659c2b505a532f470e83807815d. These base image digests are not source-code receipts or final publication digests.

The inspected Redis APK database includes: alpine-baselayout/data3.7.2-r0 GPL2-only; apk-tools/libapk3.0.13-r0 GPL2-only; busybox/busybox-binsh/ssl_client1.37.0-r34 GPL2-only; scanelf1.3.8-r2 GPL2-only; setpriv2.41.6-r1 GPL2-or-later; musl1.2.5-r24 MIT and musl-utils with additional BSD/GPL components; libcap-ng0.8.5-r0 GPL/LGPL; libgcc/libstdc++15.2.0-r2 GPL/LGPL as declared by APK (verify applicable runtime exceptions, not inferred from this label); libcrypto3/libssl3 3.5.10-r0 Apache2; zlib1.4-r0 Zlib; alpine-keys2.6-r0 MIT; alpine-release3.23.8-r0 MIT; ca-certificates-bundle20261020-r0 MPL2/MIT; tzdata2026f-r0 public-domain declaration. Retain each package's original notices and resolve source/relinking obligations where applicable. The local candidate is evidence, not certification of future runner images.

Argo's Debian/Ubuntu base, Dex/Sealed Secrets bases, updated OS archives, static Go dependencies and JavaScript bundles also require exact final-image package/license inventories and notices. Upstream base layers are redistributed by a derivative image even when unchanged. The full transitive inventory and corresponding-source delivery are NOT yet complete. Fresh Trivy vulnerability/secret scans do not prove copyright/license compliance or absence of private data outside their coverage.

## Publication clearance checklist (currently blocked)

1. Inventory final image-by-digest files/packages/modules and link each to pinned source, license, copyright/NOTICE and redistribution method; include base layers, OS updates, Go/JS libraries and local patches.
2. Retain full applicable license/notice texts with binary distribution; publish complete corresponding-source/build material with equivalent access for covered GPL/AGPL/LGPL components and review exceptions/relinking needs.
3. Verify exact source bytes/checksums and source URL availability; review Redis module/Intel build flags and Pebble release source completeness. No private keys, test credentials, customer data or non-redistributable code may enter the image/source archive.
4. Reda/license reviewer approves a committed redistribution receipt containing the exact five-package scope, reviewed revision, accessible source URL and SHA256. Only then may redistribution.json move to reviewed-ready; no such receipt is fabricated here.
5. First-publication bootstrap is separately controlled by Reda: reviewed candidate scans/source/notices first, private staging in the APPROVED package names, then deliberate public visibility change only after clearance. Existing automated production publishers require the package already PUBLIC and reject404/private/internal before push. They cannot create or flip a package or modify other packages; Reda must authorize bootstrap operations separately. If compliant staging/source availability cannot be established, publication remains blocked.
6. After actual publication, fresh empty Docker config performs anonymous pull by immutable digest; verify content/provenance and final vulnerability/secret reports. This validation is PENDING until real publication.

Authoritative obligations: https://www.gnu.org/licenses/gpl-3.0.html (sections4-6), https://www.gnu.org/licenses/agpl-3.0.html (sections6,13); Redis upstream LICENSE.txt and README at the pinned commit. This is an engineering compliance inventory, not an assertion of legal compatibility.


## Verified source-material follow-up

Tracked source-evidence/materials.json identifies the available immutable archives, local build inputs and unresolved mappings; modifications.json records fourteen upstream-versus-frozen Go manifest pairs with exact hashes. Twelve changed manifests are retained as six go.mod patches in source-evidence/patches/ and original/frozen standard go.sum pairs in source-evidence/manifests/. The checksum files preserve their exact bytes; they are not API keys and no secret-scanner exclusions were added. The retained rebuild.sh/validation/run.sh supply the actual compiler flags, code-generation/build commands, pinned builder and UI integrity change; they are part of the required source material, not optional documentation.

The cached Argo archive d5ba9c70b132362cdc7e0ee498419102dae8f6c0afb17d08f73caee3ad97418d, Helm17a502a858f54a149149ca6a681b6637626896403540e4b94d01322422f0a6b2 and Argo UI b323579fc70bc42dffa9a698d8870ae1bc12f2adb9baa3b59ec4618c82416c6c were rehashed against the locks: MATCH. An unpublished partial source kit was assembled locally from those archives, recipes, locks, modifications and retained licenses; its status is INCOMPLETE and it is not the required final corresponding-source delivery.

Redis core554429ff13371da49a534a39d2328754f49efd0b actually declares these module references (small upstream Makefiles/common.mk retained under third_party/source-evidence/redis-8.6.4):

| Module binary | Declared source tag | Exact resolved source commit |
|---|---|---|
| redisearch.so | v8.6.8 | 03edbf8abd587b8e11731dcc23f9e6ae97ee45b9 |
| rejson.so | v8.6.0 | 107144fd2c0a6b325108352bf83ed6e6f731a20f |
| redisbloom.so | v8.6.2 | 60c96b3f11dcf71d4707137a3452bbb6941493dd |
| redistimeseries.so | v8.6.2 | 5d7c61c9f861b5cb83989463595c2c9f6b2bfe63 |

The four upstream license texts are retained and hashed in sources.json. They retain per-file exceptions and offer licensing alternatives; these core-declared references are not independently proven build commits of the measured .so files. Actual module binary hashes and the cached Redis image identity are in materials.json. No matching build attestation or Intel optimisation flags were available. Do not replace this gap with a version-name assumption.

Exact external inputs still required: the final controller OCI image(s) or equivalent complete filesystem/SBOM/build-source attestations; PR166 artifact retained scan/config/UI/binary summaries but not a full OCI image, and its image config6d21e83f65934d8a4fece296f2a083f3c0efe1731de2708d87c6d3c3dad0faf9 is not in the local daemon. Also required are corresponding source/build manifests for the exact inherited and updated APK/DEB packages, Redis module linkage/flags, canonical Pebble release build/dependency mapping, and the actually shipped transitive Go/JS/Rust source/notices. Known public dependencies can be collected once these image/build identities are established; blindly collecting similarly named source archives is not proof of correspondence.

No legal clearance or gate state was changed. A new image build is not required merely to generate this documentation; if the exact final OCI bytes have not been retained anywhere, the owner must provide a retained export/source receipt or authorize the minimum necessary recovery/rebuild. Do not silently replace the approved image with a different local candidate.

### First-publication procedure check

The normal publishers cannot bootstrap an absent package: 404/private/internal all fail before push, and their least-privilege tokens never change visibility. Therefore simply clicking the normal workflow is NOT a first-publication procedure. After corresponding-source clearance, Reda must separately authorize controlled bootstrap under these same five names: verify candidate bytes, notices and source delivery, seed the reviewed candidate privately with an appropriate owner-controlled tool, inspect its actual state, then deliberately make only that reviewed package public. Do not reuse production commit tags during seeding. The standard workflow can subsequently verify the existing public package, refuse tag conflicts, publish reviewed bytes and perform credential-free digest pulls/scans. If owner-controlled bootstrap cannot establish this state, remain blocked; never relax absent-package rejection or expose unreviewed bytes to break the cycle. No bootstrap, visibility change or source publication was executed here.
