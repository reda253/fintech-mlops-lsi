# Local kind delivery — Argo CD, Redis, Dex, Sealed Secrets and PostSync

Reda approved replacing GHCR publication for **these five images only** (D69).
This is not shared-adoption authorization, a scan waiver or redistribution clearance.
Application images, their GHCR digests, pull policies and existing pull Secrets do
not change. Never run a load, Helm installation, Argo sync or apply on the shared
cluster without the separately approved window.

## Reuse first; bounded builds only when necessary

Reuse PR #166 functional/UI/Trivy evidence and the frozen sources, Go manifests,
OS locks and verified Pebble archive. The historical publication projection and
old Argo 3.6.4 lab tags are **not** a final-image inventory. The final corrected
Argo OCI image was not retained in PR #166's summary artifact. Recover an existing
private export if available; otherwise perform **one** locked targeted rebuild,
only after a measured resource admission check and when Hakima no longer needs
the preserved Compose environment. Do not rebuild Redis, Dex, Sealed Secrets or
PostSync merely because transport changed. Do not start a kind lab on this PC
while Compose plus the build exceed the measured Windows/WSL budget.

For the authorized rebuild use the existing
`deploy/images/gitops-controllers/validation/run.sh` and focused functional/UI
checks on an adequately sized isolated runner. They retain resource checks,
single-worker compilation, locked inputs and the embedded UI. They are not
automatically dispatched by this follow-up. PostSync retains its existing
`python deploy/bootstrap/postsync_image.py --build --receipt PRIVATE_RECEIPT`
recipe, only if its validated image/export cannot be reused.

Retain the final image archive, source/config receipts, notices and full raw scan
reports **privately**, outside Git and public Actions artifacts, with restricted
filesystem permissions and SHA256. A local load is not permission to circulate
the archive. `redistribution.json`, all GHCR publication guards and their blocked
state remain unchanged. No package seeding, visibility change or credentials are
needed for these five locally loaded images.

## Identity and blocking scans

Use the exact exported image configuration bytes, not Docker `.Id`, a manifest
list or `repoDigest`, as the cross-engine identity. The existing
`postsync_image.image_config_digest(IMAGE)` / `archive_config_digest(ARCHIVE)`
helpers implement that distinction, including the approved save/load test.
For each of the five candidates:

1. Measure its configuration SHA256 with that helper. Construct
   `fintech-local/COMPONENT:config-sha256-FULL_CONFIG_HEX`, where COMPONENT is
   `argocd`, `redis`, `dex`, `sealed-secrets` or `postsync`. If that tag exists,
   compare its exported configuration digest first: reuse an identical tag;
   **abort** on a different digest. Never overwrite it or use `latest`.
2. Tag the verified image with that reference. Run current-DB blocking scans,
   retaining full JSON privately:

   ```sh
   trivy image --scanners vuln --severity HIGH,CRITICAL --exit-code 1 --format json --output "$PRIVATE/vuln.json" "$IMAGE"
   trivy image --scanners secret --severity UNKNOWN,LOW,MEDIUM,HIGH,CRITICAL --exit-code 1 --format json --output "$PRIVATE/secret.json" "$IMAGE"
   docker save "$IMAGE" --output "$PRIVATE/image.tar"
   sha256sum "$PRIVATE/image.tar"
   ```

   Do not continue if either command fails; never add ignores, change thresholds
   or upload raw secret findings. The receipt verifier also refuses stale scans
   (over 24h), wrong configuration identity, HIGH/CRITICAL/unknown vulnerabilities
   or any secret finding. Existing old scans prove historical results only.
3. Prepare one private JSON spec with `schema: 1`, `cluster: "fintech"`,
   `context: "kind-fintech"`, all three `nodes` (`fintech-control-plane`,
   `fintech-worker`, `fintech-worker2`) and an `images` object containing exactly
   the five COMPONENT keys. Each entry requires `recipe_commit` (full reviewed
   SHA), `archive` (absolute path), `archive_sha256` (64 hex),
   `image_config_digest` (`sha256:...`), `vulnerability_scan` and `secret_scan`
   (absolute private JSON paths). Do not invent missing image identities.

   ```sh
   python deploy/bootstrap/kind_controller_images.py prepare --spec "$PRIVATE/spec.json" --output "$PRIVATE/rendered"
   ```

   This offline step verifies all five exports/scans before rendering exact
   config-tagged Argo Helm values, Sealed Secrets Helm values and PostSync/watcher
   image patches. It does not load, tag, push or deploy anything. Review the
   rendered Helm manifests with the already pinned chart versions and existing
   values; verify every controller/initContainer and hook uses the intended
   reference and `imagePullPolicy: Never`. The watcher remains suspended.

## Authorized load and verification on every node

After separate authorization, explicitly verify the context and complete node
list. Nodes must already be running; do not start them under this runbook's
read-only preparation authorization. For **each** verified private archive:

```sh
kind get nodes --name fintech
kind load image-archive "$PRIVATE/image.tar" --name fintech
python deploy/bootstrap/kind_controller_images.py verify-nodes --spec "$PRIVATE/rendered/plan.json" --output "$PRIVATE/node-receipt.json"
```

Run `verify-nodes` after all five loads, not after the first one. It requires all
15 node/image pairs. It resolves the exact tag in containerd's `k8s.io` namespace,
hashes the raw index/manifest/config blobs, selects Linux/amd64 and compares the
**configuration** digest to the reviewed archive. A missing node/tag, changed
blob, wrong platform or digest fails. `crictl inspecti` output, tag presence alone
or a Docker index ID are not configuration proofs. This verifier is read-only.
Local tags are operationally immutable, not protected against a host administrator;
reverify immediately before adoption and after node recreation/reimport.

## Shared adoption remains blocked until reviewed

Commit the exact verified local references and rendered image patches in the
reviewed GitOps candidate; no generated placeholder is deployable. Preserve the
source-hash PostSync lab manifest until that reviewed patch is available. Record
the full candidate Git SHA, render with pinned charts/existing values and capture
`argocd app diff` (or equivalent offline rendered/live diff for first adoption)
for that exact SHA. Resolve ownership conflicts without force/pruning/deletion.

Required gates: fresh backup and verified isolated restore including PostgreSQL,
MLflow artifacts and unchanged Sealed Secrets key recovery plan; complete
five-image node receipt; exact Argo diff; reviewed controller/Pod hardening and
resource budget; team authorization/window. Existing private **application**
packages may still need their namespace-local imagePullSecrets. Enabling local
controllers never removes those requirements or activates D24 by itself.

No adoption, node load, image publication or experiment was executed by this PR.
