#!/bin/sh
set -eu
# Run only inside the pinned, resource-bounded Go builder. /work holds verified
# source archives and output artifacts, never shared-cluster credentials.
apk --no-network add --no-cache --upgrade /work/context/os-packages/builder/*.apk
mkdir -p /work/context/bin /work/context/modules
for component in "$@"; do
  echo "Starting $component"
  cd "/work/sources/$component"
  export CGO_ENABLED=0
  case "$component" in
    sealed-secrets)
      set -- ./pkg/crypto ./pkg/controller ./pkg/kubeseal
      target='./cmd/controller'; binary='controller'; flags='-s -w'
      ;;
    git-lfs)
      # Security module versions are frozen in the committed manifests.
      set -- ./config ./filepathfilter ./lfshttp ./tq golang.org/x/crypto/ssh
      target='.'; binary='git-lfs'; flags='-s -w'
      ;;
    kustomize)
      cd kustomize
      # Run the CLI module from its source tree. Dependency-module tests from
      # the Go cache do not have the repository's plugin source fixtures.
      set -- ./...
      target='.'; binary='kustomize'
      flags='-s -w -X sigs.k8s.io/kustomize/api/provenance.version=v5.8.3'
      ;;
    dex)
      # Match the upstream image: SQLite support requires CGO.
      export CGO_ENABLED=1
      set -- ./server ./storage/memory ./storage/sql ./cmd/docker-entrypoint
      target='./cmd/dex'; binary='dex'; flags='-s -w -X main.version=v2.46.1+fintech.security.1 -extldflags=-static'
      ;;
    gomplate)
      set -- ./math ./strings ./regexp golang.org/x/net/html
      target='./cmd/gomplate'; binary='gomplate'; flags='-s -w'
      ;;
    *) echo 'Unknown component' >&2; exit 2 ;;
  esac
  manifests=$(sha256sum go.mod go.sum)
  go mod download
  go mod verify
  printf '%s\n' "$manifests" | sha256sum -c -
  mkdir -p "/work/context/modules/$component"
  cp go.mod go.sum "/work/context/modules/$component/"
  go test -p 1 -mod=readonly -json "$@" > "/work/tests-$component.jsonl" 2>&1
  if [ "$component" = gomplate ]; then
    # The generated EC2 SDK exceeds this workstation's compile memory budget.
    # Disable compiler inlining for that package only; retain all functions.
    go build -p 1 -mod=readonly -trimpath -gcflags 'github.com/aws/aws-sdk-go-v2/service/ec2=-l' -ldflags "$flags" -o "/work/context/bin/$binary" "$target"
  else
    go build -p 1 -mod=readonly -trimpath -ldflags "$flags" -o "/work/context/bin/$binary" "$target"
  fi
  if [ "$component" = dex ]; then
    CGO_ENABLED=0 go build -p 1 -mod=readonly -trimpath -ldflags '-s -w' -o /work/context/bin/docker-entrypoint ./cmd/docker-entrypoint
    go version -m /work/context/bin/docker-entrypoint > /work/metadata-dex-entrypoint.txt
    sha256sum /work/context/bin/docker-entrypoint > /work/sha256-dex-entrypoint.txt
  fi
  printf '%s\n' "$manifests" | sha256sum -c -
  go version -m "/work/context/bin/$binary" > "/work/metadata-$component.txt"
  sha256sum "/work/context/bin/$binary" > "/work/sha256-$component.txt"
  echo "Completed $component"
done
