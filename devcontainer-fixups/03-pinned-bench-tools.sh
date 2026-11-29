#!/bin/sh
# Bakes the benchmark's tools into the image: the opa binary (same version as the conformance suite)
# and a GraalVM CE JDK (for GraalWasm), both checked against their published SHA-256 sums.
# Sets OPA_BIN and GRAALVM_HOME, which `./gradlew fetchBenchTools` links into .bench-tools/ instead of
# downloading. `opa` is also on PATH.
# Keep OPA_VERSION in step with opaVersion in gradle.properties, and GRAALVM_* with graalVersion in
# build.gradle.kts.
# Idempotent. Run on the host; then rebuild the container.
set -eu
DIR=${DEVCONTAINER_DIR:-$(cd "$(dirname "$0")/.." && pwd)/.devcontainer}
DF="$DIR/Dockerfile"

if grep -q 'OPA_VERSION' "$DF"; then
  echo "Dockerfile: benchmark tools already present"
  exit 0
fi
perl -0pi -e 's{^(RUN npm install -g \@anthropic-ai/claude-code\n)}{$1
# Benchmark tools: opa and a GraalVM CE JDK, checksummed. See src/bench/README.md.
ARG OPA_VERSION=v1.23.0
ARG GRAALVM_TAG=graal-25.6.5.1
ARG GRAALVM_FILE_VERSION=25i6-25.0.5.1
RUN set -eu; arch=\$(dpkg --print-architecture); \\
    case "\$arch" in arm64) opa_arch=arm64; graal_arch=aarch64;; amd64) opa_arch=amd64; graal_arch=x64;; \\
      *) echo "unsupported architecture \$arch"; exit 1;; esac; \\
    opa_url=https://github.com/open-policy-agent/opa/releases/download/\${OPA_VERSION}/opa_linux_\${opa_arch}_static; \\
    curl -fsSL -o /usr/local/bin/opa "\$opa_url"; \\
    echo "\$(curl -fsSL "\$opa_url.sha256" \| cut -d" " -f1)  /usr/local/bin/opa" \| sha256sum -c -; \\
    chmod 755 /usr/local/bin/opa; \\
    graal_url=https://github.com/graalvm/graalvm-ce-builds/releases/download/\${GRAALVM_TAG}/graalvm-community-jdk-\${GRAALVM_FILE_VERSION}_linux-\${graal_arch}_bin.tar.gz; \\
    curl -fsSL -o /tmp/graalvm.tgz "\$graal_url"; \\
    echo "\$(curl -fsSL "\$graal_url.sha256" \| cut -d" " -f1)  /tmp/graalvm.tgz" \| sha256sum -c -; \\
    mkdir -p /opt/graalvm && tar -xzf /tmp/graalvm.tgz -C /opt/graalvm --strip-components=1 && rm /tmp/graalvm.tgz
ENV OPA_BIN=/usr/local/bin/opa GRAALVM_HOME=/opt/graalvm
}m' "$DF"
grep -q 'OPA_VERSION' "$DF" || { echo "Dockerfile: couldn't find the claude-code install line to add the tools after" >&2; exit 1; }
echo "Dockerfile: added opa and GraalVM CE (OPA_BIN, GRAALVM_HOME)"
