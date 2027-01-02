#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$PWD"
WORK="$RUNNER_TEMP/controller-validation"
EVIDENCE="$ROOT/controller-evidence"
mkdir -p "$WORK" "$EVIDENCE" "$WORK/bin"
exec > >(tee "$EVIDENCE/build.log") 2>&1
trap 'echo "Build failed at line $LINENO"' ERR


python3 - <<'VERIFY'
import hashlib,json
from pathlib import Path
root=Path('deploy/images/gitops-controllers/validation')
for name, expected in json.loads((root/'inputs.json').read_text())['modules'].items():
    if hashlib.sha256((root/name).read_bytes()).hexdigest()!=expected:
        raise SystemExit('Controller dependency lock mismatch: '+name)
VERIFY
memory_kib=$(awk '/MemAvailable:/ {print $2}' /proc/meminfo)
cpu=$(nproc)
disk_kib=$(df -Pk "$RUNNER_TEMP" | awk 'NR==2 {print $4}')
printf 'Available memory KiB=%s CPU=%s free disk KiB=%s\n' "$memory_kib" "$cpu" "$disk_kib" | tee "$EVIDENCE/resources.txt"
(( memory_kib >= 8388608 && cpu >= 2 && disk_kib >= 15728640 )) || { echo 'Insufficient runner resources'; exit 1; }

fetch() {
  local url="$1" sha="$2" dest="$3"
  curl -fsSL --retry 3 "$url" -o "$dest"
  echo "$sha  $dest" | sha256sum -c -
}
fetch https://codeload.github.com/argoproj/argo-cd/tar.gz/3d73af9026d331c8f939192cf76d7114dd39d8b7 d5ba9c70b132362cdc7e0ee498419102dae8f6c0afb17d08f73caee3ad97418d "$WORK/argocd.tgz"
fetch https://codeload.github.com/helm/helm/tar.gz/cd79a8946f4c14b5c153fe988f14d0b2fe32f11c 17a502a858f54a149149ca6a681b6637626896403540e4b94d01322422f0a6b2 "$WORK/helm.tgz"
fetch https://github.com/canonical/pebble/releases/download/v1.33.5/pebble_v1.33.5_linux_amd64.tar.gz 8cfb6d9cb44f63f30af5bbe662e0d5362f1c7911085e2e351c868fac11ca96f3 "$WORK/pebble.tgz"
fetch https://registry.npmjs.org/pnpm/-/pnpm-12.3.4.tgz 08a3d2d539b377a6b7ea2469b612672255ca71c30a62698530582cb9d35c268f "$WORK/pnpm.tgz"
fetch https://registry.npmjs.org/@pnpm/exe.linux-x64/-/exe.linux-x64-12.3.4.tgz 9b1c95fc413600ca75a51ebe8332d7019dc3568fd4187f5a5f2df4a156efb65c "$WORK/pnpm-native.tgz"
fetch https://codeload.github.com/argoproj/argo-ui/tar.gz/f941b0a3ca094066dd9d5e002f48acdc5fda45a0 b323579fc70bc42dffa9a698d8870ae1bc12f2adb9baa3b59ec4618c82416c6c "$WORK/argo-ui.tgz"

mkdir "$WORK/argocd" "$WORK/helm" "$WORK/pebble" "$WORK/pnpm"
tar -xzf "$WORK/argocd.tgz" --strip-components=1 -C "$WORK/argocd"
tar -xzf "$WORK/helm.tgz" --strip-components=1 --exclude='*/internal/chart/v3/loader/testdata/frobnitz_with_dev_null/null' --exclude='*/internal/third_party/dep/fs/testdata/symlinks/invalid-symlink' --exclude='*/internal/third_party/dep/fs/testdata/symlinks/windows-file-symlink' --exclude='*/pkg/chart/v2/loader/testdata/frobnitz_with_dev_null/null' -C "$WORK/helm"
tar -xzf "$WORK/pebble.tgz" -C "$WORK/pebble"
tar -xzf "$WORK/pnpm.tgz" --strip-components=1 -C "$WORK/pnpm"
tar -xOzf "$WORK/pnpm-native.tgz" package/pnpm > "$WORK/pnpm/pnpm-native"
chmod 755 "$WORK/pnpm/pnpm-native"
pebble=$(find "$WORK/pebble" -type f -name pebble -print -quit)
test -n "$pebble"
echo "419292a1b737055280b5c8e658189f809b0461552a9f52dc8e8498ea39f6b0be  $pebble" | sha256sum -c -
cp "$pebble" "$WORK/bin/pebble"

# pnpm verifies this SHA-512 when fetching the pinned source archive.
UI_SHA512=$(openssl dgst -sha512 -binary "$WORK/argo-ui.tgz" | openssl base64 -A)
export UI_SHA512
python3 - "$WORK/argocd/ui/pnpm-lock.yaml" <<'PY'
from pathlib import Path
import os,sys
p=Path(sys.argv[1]);s=p.read_text()
old='resolution: {tarball: https://codeload.github.com/argoproj/argo-ui/tar.gz/f941b0a3ca094066dd9d5e002f48acdc5fda45a0}'
new=old[:-1]+', integrity: sha512-'+os.environ['UI_SHA512']+'}'
assert s.count(old)==1
p.write_text(s.replace(old,new))
PY
docker run --memory 8g --memory-swap 8g --cpus 2   --mount "type=bind,source=$WORK/argocd/ui,target=/src"   --mount "type=bind,source=$WORK/pnpm,target=/pnpm,readonly"   --workdir /src -e CI=true -e NODE_ENV=production -e NODE_ONLINE_ENV=online   -e NODE_OPTIONS=--max_old_space_size=6144 -e ARGO_VERSION=v3.6.6   mirror.gcr.io/library/node:24.17.0@sha256:032e78d7e54e352129831743737e3a83171d9cc5b5896f411649c597ce0b11ea   bash -ec 'node /pnpm/bin/pnpm.mjs install --frozen-lockfile --child-concurrency=2 && node /pnpm/bin/pnpm.mjs build'
test -s "$WORK/argocd/ui/dist/app/index.html"

for component in argocd helm; do
  cp "$ROOT/deploy/images/gitops-controllers/validation/$component/go.mod" "$WORK/$component/go.mod"
  cp "$ROOT/deploy/images/gitops-controllers/validation/$component/go.sum" "$WORK/$component/go.sum"
done
docker run --memory 7g --memory-swap 7g --cpus 2   --mount "type=bind,source=$WORK,target=/work"   -e CGO_ENABLED=0 -e GOTOOLCHAIN=local -e GOMAXPROCS=2 -e GOMEMLIMIT=5GiB -e GOWORK=off   mirror.gcr.io/library/golang:1.27.5-alpine3.24@sha256:73ccbb50bd7aee45389a12248d61e76f144a841429551fd6208201b535b09868   sh -ec 'cd /work/helm; sha256sum go.mod go.sum > /work/helm-manifests; go mod download; go mod verify; go build -p 2 -mod=readonly -trimpath -ldflags "-X helm.sh/helm/v4/internal/version.version=v4.3.3 -X helm.sh/helm/v4/internal/version.gitCommit=cd79a8946f4c14b5c153fe988f14d0b2fe32f11c -X helm.sh/helm/v4/internal/version.gitTreeState=dirty" -o /work/bin/helm ./cmd/helm; sha256sum -c /work/helm-manifests; cd /work/argocd; sha256sum go.mod go.sum > /work/argocd-manifests; go mod download; go mod verify; go build -p 2 -mod=readonly -trimpath -ldflags "-X github.com/argoproj/argo-cd/v3/common.version=3.6.6 -X github.com/argoproj/argo-cd/v3/common.gitCommit=3d73af9026d331c8f939192cf76d7114dd39d8b7 -X github.com/argoproj/argo-cd/v3/common.gitTreeState=dirty" -o /work/bin/argocd ./cmd; sha256sum -c /work/argocd-manifests; go version -m /work/bin/argocd; go version -m /work/bin/helm' | tee "$EVIDENCE/go-build.log"

python3 -B deploy/images/gitops-controllers/prepare_sources.py --execute --output "$WORK/validated"
builder=$(python3 -c "import json;print('mirror.gcr.io/library/'+json.load(open('deploy/images/gitops-controllers/sources.lock.json'))['builder']['image'])")
docker run --memory 1800m --memory-swap 1800m --cpus 1   --mount "type=bind,source=$WORK/validated,target=/work"   -e GOTOOLCHAIN=local -e GOMEMLIMIT=512MiB -e GOMAXPROCS=1 -e GOWORK=off   "$builder" sh /work/rebuild.sh git-lfs kustomize
sudo chown -R "$(id -u):$(id -g)" "$WORK/validated/context" "$WORK/validated/tests-git-lfs.jsonl" "$WORK/validated/tests-kustomize.jsonl"
cp "$WORK/bin/"* "$WORK/validated/context/bin/"
docker build --network none -f "$ROOT/deploy/images/gitops-controllers/argocd.Dockerfile" -t argocd-validation:local "$WORK/validated/context"

docker image inspect argocd-validation:local > "$EVIDENCE/image.json"
sha256sum "$WORK/bin/"* "$WORK/validated/context/bin/git-lfs" "$WORK/validated/context/bin/kustomize" > "$EVIDENCE/binaries.sha256"
docker run --network none --entrypoint argocd argocd-validation:local version --client | tee "$EVIDENCE/argocd-version.txt"
docker run --network none --entrypoint helm argocd-validation:local version | tee "$EVIDENCE/helm-version.txt"
docker run --network none --entrypoint /usr/bin/pebble argocd-validation:local version | tee "$EVIDENCE/pebble-version.txt"
# Check the UI embedded in the rebuilt Go binary.
grep -a -q '<!doctype html>' "$WORK/bin/argocd" || grep -a -q '<!DOCTYPE html>' "$WORK/bin/argocd"
cp "$WORK/validated/tests-git-lfs.jsonl" "$WORK/validated/tests-kustomize.jsonl" "$EVIDENCE/"
docker save argocd-validation:local -o "$WORK/argocd.tar"

