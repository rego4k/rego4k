#!/bin/bash
# Lets the running devcontainer download the logs and the artifacts of GitHub Actions.
#
# Run this script on the host, not in the devcontainer:
#   ./.devcontainer/allow-github-logs.sh
#
# Why: the API of GitHub Actions answers a request for a log or an artifact with a redirect to GitHub's storage,
# for example productionresultssa14.blob.core.windows.net. The firewall of the devcontainer (init-firewall.sh) does not
# allow these hosts, so a download fails. The user in the devcontainer may run only init-firewall.sh as root, so the
# change must come from the host, with `docker exec -u root`.
#
# What it changes: it adds the IP addresses of GitHub's storage hosts productionresultssa0 to productionresultssa31 to
# the set `allowed-domains` of the running container. Nothing else changes.
# - The change lasts until the container starts again, because init-firewall.sh makes the set again at each start.
# - These addresses belong to Azure Storage, and other storage accounts can share them. Thus the container can reach
#   some other Azure storage too while the change lasts.
# - If a download fails again later, the addresses can have changed: run the script again.
set -euo pipefail

if [ "${DEVCONTAINER:-}" = true ]; then
  echo "allow-github-logs.sh: run this script on the host, not in the devcontainer." >&2
  exit 1
fi

repo=$(cd "$(dirname "$0")/.." && pwd)
container=$(docker ps -q --filter "label=devcontainer.local_folder=$repo" | head -1)
if [ -z "$container" ]; then
  echo "allow-github-logs.sh: no running devcontainer for $repo." >&2
  exit 1
fi

docker exec -u root "$container" bash -c '
set -euo pipefail
added=0
for n in $(seq 0 31); do
  host="productionresultssa$n.blob.core.windows.net"
  for ip in $(dig +short A "$host" | grep -E "^[0-9.]+$" || true); do
    ipset add -exist allowed-domains "$ip"
    echo "$host $ip"
    added=$((added + 1))
  done
done
echo "Added $added addresses. They last until the container starts again."
'
