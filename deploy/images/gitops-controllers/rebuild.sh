#!/bin/sh
set -eu
# Run only inside the pinned, resource-bounded Go builder. /work holds verified
# source archives and output artifacts, never shared-cluster credentials.
apk add --no-cache git make ca-certificates build-base
mkdir -p /work/context/bin /work/context/modules
for component in "$@"; do
  echo "Starting $component"
  cd "/work/sources/$component"
  export CGO_ENABLED=0
  case "$component" in
    sealed-secrets)
      go get golang.org/x/net@v0.62.0
      set -- ./pkg/crypto ./pkg/controller ./pkg/kubeseal
      target='./cmd/controller'; binary='controller'; flags='-s -w'
      ;;
    git-lfs)
      # x/net 0.62 requires x/crypto 0.58 and x/text 0.43; let Go resolve
      # those minimum compatible versions rather than forcing older fixes.
      go get golang.org/x/net@v0.62.0
      go get github.com/klauspost/compress@v1.20.2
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
      go get github.com/go-jose/go-jose/v4@v4.1.6 golang.org/x/net@v0.62.0
      set -- ./server ./storage/memory ./storage/sql
      target='./cmd/dex'; binary='dex'; flags='-s -w -X main.version=v2.46.1+fintech.security.1 -extldflags=-static'
      ;;
    gomplate)
      go get golang.org/x/net@v0.62.0
      go get github.com/go-git/go-git/v5@v5.19.2 github.com/go-jose/go-jose/v4@v4.1.6 google.golang.org/grpc@v1.83.2
      set -- ./math ./strings ./regexp golang.org/x/net/html
      target='./cmd/gomplate'; binary='gomplate'; flags='-s -w'
      ;;
    *) echo 'Unknown component' >&2; exit 2 ;;
  esac
  go mod tidy
  if [ "$component" = git-lfs ]; then
    # External SSH unit tests use terminal fixtures not imported at runtime.
    go get golang.org/x/crypto/ssh/terminal@v0.58.0
  fi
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
  go version -m "/work/context/bin/$binary" > "/work/metadata-$component.txt"
  sha256sum "/work/context/bin/$binary" > "/work/sha256-$component.txt"
  echo "Completed $component"
done
