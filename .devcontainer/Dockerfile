ARG GO_VERSION=1.25
FROM golang:${GO_VERSION} AS go

FROM eclipse-temurin:21-jdk

ARG USERNAME=dev
ARG GRADLE_VERSION=8.14.3

RUN apt-get update && apt-get install -y --no-install-recommends \
      git curl unzip ca-certificates sudo less jq \
      iptables ipset iproute2 dnsutils aggregate \
    && curl -fsSL https://deb.nodesource.com/setup_22.x | bash - \
    && apt-get install -y --no-install-recommends nodejs \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSL -o /tmp/gradle.zip https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip \
    && unzip -q /tmp/gradle.zip -d /opt && ln -s /opt/gradle-${GRADLE_VERSION}/bin/gradle /usr/local/bin/gradle \
    && rm /tmp/gradle.zip

RUN npm install -g @anthropic-ai/claude-code

# Benchmark tools: opa and a GraalVM CE JDK.
# The build compares each tool with its SHA-256 sum. See bench/README.md.
ARG OPA_VERSION=v1.23.0
ARG GRAALVM_TAG=graal-25.6.5.1
ARG GRAALVM_FILE_VERSION=25i6-25.0.5.1
RUN set -eu; arch=$(dpkg --print-architecture); \
    case "$arch" in arm64) opa_arch=arm64; graal_arch=aarch64;; amd64) opa_arch=amd64; graal_arch=x64;; \
      *) echo "unsupported architecture $arch"; exit 1;; esac; \
    opa_url=https://github.com/open-policy-agent/opa/releases/download/${OPA_VERSION}/opa_linux_${opa_arch}_static; \
    curl -fsSL -o /usr/local/bin/opa "$opa_url"; \
    echo "$(curl -fsSL "$opa_url.sha256" | cut -d" " -f1)  /usr/local/bin/opa" | sha256sum -c -; \
    chmod 755 /usr/local/bin/opa; \
    graal_url=https://github.com/graalvm/graalvm-ce-builds/releases/download/${GRAALVM_TAG}/graalvm-community-jdk-${GRAALVM_FILE_VERSION}_linux-${graal_arch}_bin.tar.gz; \
    curl -fsSL -o /tmp/graalvm.tgz "$graal_url"; \
    echo "$(curl -fsSL "$graal_url.sha256" | cut -d" " -f1)  /tmp/graalvm.tgz" | sha256sum -c -; \
    mkdir -p /opt/graalvm && tar -xzf /tmp/graalvm.tgz -C /opt/graalvm --strip-components=1 && rm /tmp/graalvm.tgz
ENV OPA_BIN=/usr/local/bin/opa GRAALVM_HOME=/opt/graalvm

# Non-root user; may only run the firewall script as root.
RUN (id -u ubuntu >/dev/null 2>&1 && userdel -r ubuntu || true) \
    && useradd -m -s /bin/bash ${USERNAME} \
    && mkdir -p /home/${USERNAME}/.claude /home/${USERNAME}/.gradle \
    && chown -R ${USERNAME}:${USERNAME} /home/${USERNAME}

COPY init-firewall.sh /usr/local/bin/init-firewall.sh
RUN chmod 755 /usr/local/bin/init-firewall.sh \
    && echo "${USERNAME} ALL=(root) NOPASSWD: /usr/local/bin/init-firewall.sh" > /etc/sudoers.d/firewall \
    && chmod 0440 /etc/sudoers.d/firewall

# The Go toolchain comes from the golang stage above.
# GOPATH (the module cache) is a volume. See devcontainer.json.
COPY --from=go /usr/local/go /usr/local/go
ENV PATH=/usr/local/go/bin:/home/${USERNAME}/go/bin:$PATH
RUN mkdir -p /home/${USERNAME}/go && chown ${USERNAME}:${USERNAME} /home/${USERNAME}/go

ENV DEVCONTAINER=true

# Stop `git push` in the container. Push from the host. See block-git-push.sh.
COPY block-git-push.sh /tmp/block-git-push.sh
RUN /tmp/block-git-push.sh && rm /tmp/block-git-push.sh

USER ${USERNAME}
