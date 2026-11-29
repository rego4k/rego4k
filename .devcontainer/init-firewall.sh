#!/bin/bash
# Default-deny egress firewall: only the hosts needed to build rego4k and run Claude Code.
set -euo pipefail
IFS=$'\n\t'

ALLOWED_DOMAINS=(
  api.anthropic.com statsig.anthropic.com statsig.com sentry.io
  registry.npmjs.org
  repo1.maven.org repo.maven.apache.org
  plugins.gradle.org plugins-artifacts.gradle.org services.gradle.org downloads.gradle.org
  codeload.github.com objects.githubusercontent.com release-assets.githubusercontent.com
  proxy.golang.org sum.golang.org
)

# Keep Docker's embedded DNS NAT rules across the flush.
DOCKER_DNS_RULES=$(iptables-save -t nat | grep "127\.0\.0\.11" || true)
iptables -F; iptables -X
iptables -t nat -F; iptables -t nat -X
iptables -t mangle -F; iptables -t mangle -X
ipset destroy allowed-domains 2>/dev/null || true
if [ -n "$DOCKER_DNS_RULES" ]; then
  iptables -t nat -N DOCKER_OUTPUT 2>/dev/null || true
  iptables -t nat -N DOCKER_POSTROUTING 2>/dev/null || true
  echo "$DOCKER_DNS_RULES" | xargs -L 1 iptables -t nat
fi

# DNS, SSH, loopback
iptables -A OUTPUT -p udp --dport 53 -j ACCEPT
iptables -A INPUT  -p udp --sport 53 -j ACCEPT
iptables -A OUTPUT -p tcp --dport 22 -j ACCEPT
iptables -A INPUT  -p tcp --sport 22 -m state --state ESTABLISHED -j ACCEPT
iptables -A INPUT  -i lo -j ACCEPT
iptables -A OUTPUT -o lo -j ACCEPT

ipset create allowed-domains hash:net

# GitHub publishes its IP ranges.
gh_ranges=$(curl -s https://api.github.com/meta)
echo "$gh_ranges" | jq -r '(.web + .api + .git)[]' | grep -v ':' | aggregate -q | while read -r cidr; do
  ipset add -exist allowed-domains "$cidr"
done

for domain in "${ALLOWED_DOMAINS[@]}"; do
  ips=$(dig +short A "$domain" | grep -E '^[0-9.]+$' || true)
  [ -z "$ips" ] && { echo "WARN: could not resolve $domain"; continue; }
  while read -r ip; do ipset add -exist allowed-domains "$ip"; done <<< "$ips"
done

# Host network (for IDE port forwarding)
HOST_IP=$(ip route | awk '/default/ {print $3; exit}')
HOST_NET=$(echo "$HOST_IP" | sed 's/\.[0-9]*$/.0\/24/')
iptables -A INPUT  -s "$HOST_NET" -j ACCEPT
iptables -A OUTPUT -d "$HOST_NET" -j ACCEPT

iptables -P INPUT DROP; iptables -P FORWARD DROP; iptables -P OUTPUT DROP
iptables -A INPUT  -m state --state ESTABLISHED,RELATED -j ACCEPT
iptables -A OUTPUT -m state --state ESTABLISHED,RELATED -j ACCEPT
iptables -A OUTPUT -m set --match-set allowed-domains dst -j ACCEPT
iptables -A OUTPUT -j REJECT --reject-with icmp-admin-prohibited

if curl --connect-timeout 5 -s https://example.com >/dev/null 2>&1; then
  echo "Firewall check FAILED: example.com reachable"; exit 1
fi
curl --connect-timeout 5 -s https://repo1.maven.org >/dev/null || echo "WARN: Maven Central not reachable"
echo "Firewall configured."
