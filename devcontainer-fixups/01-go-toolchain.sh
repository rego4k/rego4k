#!/bin/sh
# Adds a Go toolchain to the devcontainer image (copied from the official golang image) and a
# persistent volume for the Go module/build cache. Lets the benchmark time native OPA in-process
# through OPA's Go API instead of via `opa run --server`.
# Idempotent. Run on the host from anywhere; then rebuild the container.
set -eu
DIR=${DEVCONTAINER_DIR:-$(cd "$(dirname "$0")/.." && pwd)/.devcontainer}
DF="$DIR/Dockerfile"; DJ="$DIR/devcontainer.json"

if grep -q '^FROM golang:.* AS go$' "$DF"; then
  echo "Dockerfile: Go stage already present"
else
  # A named stage for the Go toolchain, ahead of the main image.
  perl -0pi -e 's{\AFROM eclipse-temurin}{ARG GO_VERSION=1.25\nFROM golang:\${GO_VERSION} AS go\n\nFROM eclipse-temurin}' "$DF"
  # Copy it in, put it on PATH, and pre-create GOPATH so the cache volume is owned by the user.
  perl -0pi -e 's{^USER \$\{USERNAME\}$}{# Go toolchain from the golang stage above; GOPATH (module cache) is a volume, see devcontainer.json.\nCOPY --from=go /usr/local/go /usr/local/go\nENV PATH=/usr/local/go/bin:/home/\${USERNAME}/go/bin:\$PATH\nRUN mkdir -p /home/\${USERNAME}/go && chown \${USERNAME}:\${USERNAME} /home/\${USERNAME}/go\n\nUSER \${USERNAME}}m' "$DF"
  echo "Dockerfile: added Go toolchain"
fi

if grep -q 'rego4k-go-cache' "$DJ"; then
  echo "devcontainer.json: Go cache volume already present"
else
  perl -0pi -e 's{("source=rego4k-gradle-cache,target=/home/dev/\.gradle,type=volume")}{$1,\n    "source=rego4k-go-cache,target=/home/dev/go,type=volume"}' "$DJ"
  grep -q 'rego4k-go-cache' "$DJ" || { echo "devcontainer.json: couldn't find the gradle cache mount to add the Go cache after" >&2; exit 1; }
  echo "devcontainer.json: added Go module cache volume"
fi
