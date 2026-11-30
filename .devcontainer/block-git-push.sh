#!/bin/bash
# Stops `git push` in the devcontainer. Fetch and pull still work. Push from the host.
#
# The script changes only the container: /etc/gitconfig and /usr/local/bin. It does not change .git/config,
# because the workspace is a bind mount, and the host also uses .git/config.
#
# How it works:
# 1. The system git config rewrites the push URL of each remote to `push-disabled-in-devcontainer://...`.
# 2. Git then calls the remote helper `git-remote-push-disabled-in-devcontainer`. The helper prints why and fails.
#
# This is a guard against a push by mistake, not a security boundary. `git -c` can override it.
# The real gate is that the container has no credentials that can push.
#
# The Dockerfile runs this script. To apply it to a running container, run it as root:
#   docker exec -u root <container> /workspace/.devcontainer/block-git-push.sh
set -euo pipefail

# The Dockerfile sets DEVCONTAINER=true. On the host, the script must not change the git config.
if [ "${DEVCONTAINER:-}" != true ]; then
  echo "block-git-push.sh: run this script in the devcontainer, not on the host." >&2
  exit 1
fi
if [ "$(id -u)" != 0 ]; then
  echo "block-git-push.sh: run this script as root, for example with 'docker exec -u root'." >&2
  exit 1
fi

scheme=push-disabled-in-devcontainer

cat > "/usr/local/bin/git-remote-$scheme" <<'EOF'
#!/bin/sh
echo "git push is disabled in the devcontainer. Push from the host." >&2
exit 1
EOF
chmod 755 "/usr/local/bin/git-remote-$scheme"

# Remove the old values first, so that the script can run more than one time.
git config --system --unset-all "url.$scheme://.pushInsteadOf" || true
for prefix in git@ ssh:// https:// http:// git://; do
  git config --system --add "url.$scheme://.pushInsteadOf" "$prefix"
done
