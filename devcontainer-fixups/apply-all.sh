#!/bin/sh
# Applies every fix-up in order. Each is idempotent, so re-running is safe.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
for s in "$here"/0*.sh; do echo "== $(basename "$s")"; sh "$s"; done
echo
echo "Done. Review with: git diff .devcontainer   then rebuild the container."
