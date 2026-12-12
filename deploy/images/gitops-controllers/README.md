# Local controller security rebuilds

These candidates are for isolated issue #40 validation. They are not published
images and do not authorize shared-cluster installation. No scanner exceptions,
severity changes or disabled checks are part of this implementation.

## Sources and scope

`sources.lock.json` records immutable upstream commits and archive SHA256 values.
`prepare_sources.py` verifies archives before extraction and refuses an existing
output directory. Python 3.12+ is required for the archive data extraction filter.
The checksums record the reviewed download; they are not upstream signatures.

`rebuild.sh` uses Go 1.27.3 from the pinned builder image and updates only affected
embedded tooling dependencies. Argo CD itself remains the upstream v3.6.4 binary.
The rebuilt tools retain their upstream source, with updated Go module graphs:

- git-lfs 3.8.1: x/net 0.62.0, compress 1.20.2 and compatible x/crypto/x/text;
- kustomize 5.8.3: rebuilt with the patched Go standard library;
- Sealed Secrets 0.41.2: x/net 0.62.0;
- Dex 2.46.1: go-jose/v4 4.1.6 and x/net 0.62.0, retaining CGO/SQLite;
- gomplate 5.2.0: go-git/v5 5.19.2, go-jose/v4 4.1.6, grpc 1.83.2,
  x/net 0.62.0 and compatible indirect dependencies.

Redis and Dex upgrade available Alpine packages. Those package repositories are
mutable: record the final image identity, package inventory and fresh scan for
each build. A base digest alone does not make these builds reproducible.
Build metadata and resolved go.mod/go.sum are saved in the local output directory.
Do not claim deterministic image reconstruction without a separate comparison.

## Prepare and build (PowerShell, repository root)

Use a new private output directory, for example:

```powershell
python deploy/images/gitops-controllers/prepare_sources.py --output output/controller-rebuild
python deploy/images/gitops-controllers/prepare_sources.py --output output/controller-rebuild --execute
$work = (Resolve-Path output/controller-rebuild).Path
$builder = (Get-Content deploy/images/gitops-controllers/sources.lock.json -Raw | ConvertFrom-Json).builder.image
docker run --name controller-rebuild --memory 1800m --memory-swap 1800m --cpus 1 --mount "type=bind,source=$work,target=/work" -e GOTOOLCHAIN=local -e GOMEMLIMIT=512MiB -e GOMAXPROCS=1 -e GOWORK=off $builder sh /work/rebuild.sh sealed-secrets git-lfs kustomize dex gomplate
```

Stop on any failed build or test. Use only the generated `context` as Docker
build context: never mount shared credentials or include other output files.
The generated EC2 SDK is compiled without function inlining to bound compiler
memory. This package remains fully present; no AWS functionality is excluded.

```powershell
docker build -f deploy/images/gitops-controllers/argocd.Dockerfile -t fintech-argocd:3.6.4-security2 output/controller-rebuild/context
docker build -f deploy/images/gitops-controllers/redis.Dockerfile -t fintech-argocd-redis:8.6.4-security1 output/controller-rebuild/context
docker build -f deploy/images/gitops-controllers/dex.Dockerfile -t fintech-dex:2.46.1-security1 output/controller-rebuild/context
docker build -f deploy/images/gitops-controllers/sealed-secrets.Dockerfile -t fintech-sealed-secrets:0.41.2-security1 output/controller-rebuild/context
```

For each image, export with `docker image save` and run Trivy against `--input`
using the same blocking policy: `--scanners vuln,secret --severity HIGH,CRITICAL
--exit-code 1`. The scanner needs neither the Docker socket nor cluster access.
Keep full JSON reports locally, including the scan timestamp and image identity.
Runtime startup, sealing and GitOps reconciliation must also pass in the lab;
a clean vulnerability scan alone does not prove functional compatibility.

The validated lab upgrade uses the existing chart 10.17.1 and
`lab-values.yaml` with local image pull policy Never. Reuse existing Helm
values and pass `--no-hooks --skip-crds` to avoid rerunning installation hooks
or replacing credentials. Record resource UIDs and secret-data hashes before
and after. This lab values file is unsuitable for a shared installation;
published, reviewed immutable digests are required there.

The focused Go tests are not complete upstream end-to-end suites. SQL tests may
skip PostgreSQL/MySQL when their isolated database fixtures are absent; record
those skips explicitly. No shared database is used by the builder.

Before publication or shared installation: review the resolved module locks and
binary hashes, pass all four final scans, finish lab validation, obtain registry
publication authorization and pin published immutable digests in Git. Keep the
existing Helm credentials, sealing keys and resource identities during adoption.
