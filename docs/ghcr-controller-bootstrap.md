# Private GHCR bootstrap before controller installation

> **D69 supersedes bootstrap for these five images:** use [local kind delivery](local-kind-controller-delivery.md) with configuration-digest tags and `Never`. Do not create controller GHCR packages or credentials. Existing private application packages retain their own authentication requirements. All redistribution/publication guards remain blocked.


This is a reviewed runbook, not authorization to change the shared cluster.
Do not run these mutation steps until shared-cluster adoption is authorized.
Keep existing Secrets, PVCs and controllers. Review context explicitly on every
command. Controller publication and bootstrap credentials have different lifetimes.

## Credential prerequisite

Publication uses only the repository `GITHUB_TOKEN`; it expires and is unsuitable
as a durable Kubernetes pull credential. Outside Actions, GHCR documents classic
PAT authentication. Reda must approve a dedicated machine identity with access
only to the four controller packages and a `read:packages` credential, without
write/delete privileges or unnecessary repository scope. Never send it in chat,
commit it, put it in a PR, pass it in a command-line argument or store it in CI
artifacts. If this separate runtime credential is not approved, private-image
bootstrap is blocked; do not substitute a personal publishing token or make the
packages public. Kubernetes Secret data is base64 encoding, not encryption.

## Namespace placement and manual creation

The imagePullSecret must exist in each Pod's namespace before installing Argo CD
or Sealed Secrets: `argocd` and the current P4 controller namespace `kube-system`.
Confirm the reviewed installation still uses those namespaces. Namespace-local
Secrets are not shared automatically. The example creates a NEW Secret named
`ghcr-pull`; it deliberately fails if that name already exists. Inspect metadata
only and coordinate ownership/rotation rather than replacing an existing Secret.

After authorization, in a private PowerShell session with administrative access
to the explicitly approved context, enter the username and credential via prompts:

```powershell
$pullUser = Read-Host 'Approved read-only GHCR machine username'
$pullSecure = Read-Host 'Read-only package credential (hidden)' -AsSecureString
$pullPtr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($pullSecure)
try {
    $pullPlain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pullPtr)
    $pullAuth = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pullUser + ':' + $pullPlain))
    $pullConfig = @{auths=@{'ghcr.io'=@{auth=$pullAuth}}} | ConvertTo-Json -Depth 6 -Compress
    foreach ($pullNamespace in @('argocd', 'kube-system')) {
        $pullSecret = @{
            apiVersion='v1'; kind='Secret'; type='kubernetes.io/dockerconfigjson'
            metadata=@{name='ghcr-pull';namespace=$pullNamespace}
            data=@{'.dockerconfigjson'=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pullConfig))}
        }
        $pullSecret | ConvertTo-Json -Depth 8 -Compress |
            kubectl --context kind-fintech -n $pullNamespace create -f -
        if ($LASTEXITCODE -ne 0) { throw 'Bootstrap creation stopped; preserve existing resources and inspect metadata only' }
    }
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pullPtr)
    $pullPlain=$null; $pullAuth=$null; $pullConfig=$null; $pullSecret=$null
    $pullSecure.Dispose()
}
```

This avoids token arguments, files and command history. Managed strings may
remain in process memory; close the private session afterwards. Do not enable
shell tracing/transcripts or print variables. The prerequisite namespaces must
already exist under the authorized installation plan. A partial creation is not
rolled back or deleted automatically.

## Installation and validation

Use the published digest receipts, never a locally predicted registry digest.
The reviewed Argo Helm values must set `global.imagePullSecrets` to
`[{name: ghcr-pull}]`; inspect the rendered Pod templates of every component.
Wire Sealed Secrets' Deployment Pod template `spec.imagePullSecrets` to the same
name in its own namespace. Verify rendered manifests and namespace before apply.
RBAC for bootstrap creation must be limited to the operator's required namespaces;
do not give application service accounts general Secret read/list privileges.
The kubelet performs image pulls using the Pod's named Secret.

Do not seal this initial credential using a controller that has not yet started.
Keep bootstrap Secret material outside Git in the approved credential manager.
Sealed Secrets encryption and recovery-key management begin after installation;
any later change in ownership of bootstrap Secrets requires a separate review.

After authorization, prove authentication with a controlled fresh Pod pull for
each private digest, using the reviewed Secret and `imagePullPolicy: Always`.
A running cached Pod alone is not evidence of registry access. Check pull events
without dumping Secret values; collect only status and immutable image references.
Do not restart existing controllers merely to test credentials without approval.

## Rotation

Create `ghcr-pull-next` in both namespaces with a newly approved read-only
credential, update reviewed Pod templates and validate fresh authorized pulls.
Only after successful rollout should Reda revoke the old credential. Retain old
Secrets until an explicit cleanup decision; no automated deletion is included.
Record credential owner, expiry and rotation date without recording its value.
A revoked credential or denied package grant is a deployment blocker.

Sources: [GHCR credentials](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry),
[Kubernetes private image pulls](https://kubernetes.io/docs/tasks/configure-pod-container/pull-image-private-registry/).


## PostSync validation image — separate publication

The existing `.github/workflows/p4-validation.yml` now supports a manual, confirmed main-only publication by `reda253`. Pull requests only build/test/scan; they never receive package write permission. After reviewed merge, Reda can select this workflow on main and explicitly confirm publication. Do not dispatch it before that approval.

The build uses the existing allowlisted source context, pinned Python base and checksummed offline APK lock. The actual non-root image runs the isolated HTTP/business fixture tests. HIGH/CRITICAL vulnerability scans and all-severity secret scans block publication. The publication job loads the successful same-run artifact rather than rebuilding it, verifies source hashes and local image config ID, refuses an existing commit tag and nonprivate packages, then pushes `ghcr.io/reda253/fintech-mlops-lsi/validation/postsync:postsync-<full-main-sha>` with only the ephemeral repository GITHUB_TOKEN. Main is rechecked immediately before the push.

After push it extracts the manifest digest, pulls the digest reference, verifies that its config matches the tested image and that package visibility is private, then repeats vulnerability/secret scans on the pulled archive. Evidence artifacts: `postsync-pre-scans-<run>-<attempt>`, `postsync-image-<run>-<attempt>` and `postsync-publication-<run>-<attempt>`. Scan exports are sanitized; credentials and raw secret matches are not uploaded. A failed post-push scan leaves a published candidate which must NOT be adopted; no automatic deletion or tag overwrite is performed.

No deployment reference is changed by publication. Only after all post-pull checks and review, propose a distinct digest-reference update to `deploy/gitops/validation/postsync.json`, with the reviewed private imagePullSecret and appropriate pull policy in the namespace executing the hook. Keep the existing local `imagePullPolicy: Never` configuration lab-only until then. Prepare namespace-local read-only credentials out of band as described above; do not include a token in Git, PR comments, workflow inputs or command arguments.


### PR181 runner/storage review follow-up

Both PostSync jobs use ubuntu-24.04. Runner labels alone do not establish storage equivalence: containerd's local .Id can describe an index while overlay2 exposes a config digest. The receipt now retains local_image_id for diagnostics and requires image_config_sha256, calculated from the exact config JSON bytes in docker-save manifest.json. The publication guard re-exports the imported/pulled image and compares that config digest plus all frozen source identities; missing config identity, a changed config or source, wrong platform or ambiguous export fails closed. No fallback to index equality is used.

A separate read-only CI job downloads the same-run image artifact onto a fresh runner, docker-loads it, exercises the real verify_receipt via postsync_publish.py artifact, and re-exports it. postsync-offline-import-<run>-<attempt> preserves its receipt, config digest and importer storage-driver diagnostics. This does not publish images or prove GHCR post-pull behavior before publication.

### Visibility decision remains pending

Reda proposed public PostSync/controller packages; this is not yet final approval. Existing private-only policy is unchanged. Do NOT dispatch either publisher until the policy and first-publication procedure are approved: current absent-package404 preflight is not proof of private visibility on first push. No package was published or visibility changed.

After explicit approval, changes would be required together in postsync_publish.py and mirror_images.py visibility guards, related tests, workflow step labels/post-push checks, and this bootstrap/controller documentation. For public policy require known approved package identities, a controlled staging/publication procedure that prevents exposing unreviewed bytes, clean secret/data/license/redistribution review (Trivy does not establish redistribution rights), and anonymous pull-by-digest verification alongside unchanged provenance/vulnerability/secret/config guards. Private DB/Git/dispatch credentials remain private; imagePullSecrets remain necessary only for packages still private. Do not automatically flip a package's visibility or treat a public repository as authorization to expose packages.


## Superseding public policy approved by Reda

Only validation/postsync and controllers/{argocd,redis,dex,sealed-secrets} are approved public. Older private-only instructions above are historical. See ../THIRD_PARTY_LICENSES.md for exact scope, source/notices blockers and first-publication staging procedure. Automated guards require an existing public package and reject404/private/internal; they never change visibility. Public images require no imagePullSecret; other private packages and all database/Git/dispatch/application credentials remain private. Fresh empty Docker client config pulls the published digest anonymously after push, with unchanged content/provenance and security scans. Anonymous validation is PENDING until publication. Redistribution approval/source receipt is a separate blocking guard; public visibility approval alone does not clear GPL/AGPL obligations.
