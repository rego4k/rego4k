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

# Non-root user; may only run the firewall script as root.
RUN (id -u ubuntu >/dev/null 2>&1 && userdel -r ubuntu || true) \
    && useradd -m -s /bin/bash ${USERNAME} \
    && mkdir -p /home/${USERNAME}/.claude /home/${USERNAME}/.gradle \
    && chown -R ${USERNAME}:${USERNAME} /home/${USERNAME}

COPY init-firewall.sh /usr/local/bin/init-firewall.sh
RUN chmod 755 /usr/local/bin/init-firewall.sh \
    && echo "${USERNAME} ALL=(root) NOPASSWD: /usr/local/bin/init-firewall.sh" > /etc/sudoers.d/firewall \
    && chmod 0440 /etc/sudoers.d/firewall

USER ${USERNAME}
ENV DEVCONTAINER=true
