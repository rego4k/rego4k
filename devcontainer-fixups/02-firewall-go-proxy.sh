#!/bin/sh
# Allows the Go module proxy and checksum database through the devcontainer firewall, so
# `go mod download` works (e.g. for github.com/open-policy-agent/opa). Nothing else Go-related is opened:
# with the default GOPROXY all modules come through proxy.golang.org.
# Note: the firewall pins the IPs these names resolve to when the container starts. They are Google
# front ends; if downloads start failing mid-session, re-run `sudo /usr/local/bin/init-firewall.sh`.
# Idempotent. Run on the host; then rebuild (or restart) the container.
set -eu
DIR=${DEVCONTAINER_DIR:-$(cd "$(dirname "$0")/.." && pwd)/.devcontainer}
FW="$DIR/init-firewall.sh"

if grep -q 'proxy\.golang\.org' "$FW"; then
  echo "init-firewall.sh: Go proxy already allowed"
else
  perl -0pi -e 's{^(\s*codeload\.github\.com[^\n]*\n)}{$1  proxy.golang.org sum.golang.org\n}m' "$FW"
  grep -q 'proxy\.golang\.org' "$FW" || { echo "init-firewall.sh: couldn't find the ALLOWED_DOMAINS list" >&2; exit 1; }
  echo "init-firewall.sh: allowed proxy.golang.org and sum.golang.org"
fi
