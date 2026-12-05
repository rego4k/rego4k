# The commands that we use most. Run `just` to see the list. Each recipe runs ./gradlew in the root of the repository.

# The bundle of the demo with RBAC for an HTTP API.
demo_bundle := justfile_directory() / "demo/src/main/kotlin/rego4k/demo/bundles/default/rego"

# The directory above the build directories. In the devcontainer, Gradle writes the build directories below its own
# home (see settings.gradle.kts).
builds := if env("DEVCONTAINER", "") == "true" { env("GRADLE_USER_HOME", home_directory() / ".gradle") / "builds" + justfile_directory() } else { justfile_directory() }

# The start script of rego4k's command line. `./gradlew :cli-full:cli` writes it.
rego4k := builds / "modules/cli/full/build/cli/rego4k"

# Show the recipes.
default:
    @{{just_executable()}} --list

# Start the demo server and print its URL (default port 8181). Without a directory, the demo shows its built-in
# bundles. With a directory, for example `just demo policies`, it shows the bundles in `<dir>/bundles/`, and its pages
# can change them. Then it listens only on localhost. The path is relative to the directory of the shell.
demo dir="" port="8181":
    ./gradlew :demo:run --args="{{ if dir == "" { "" } else { quote(join(invocation_directory(), dir)) } }} --port {{port}}"

# Build the image of the demo for Heroku with Jib. With Docker, Jib gives the image to Docker: run it with
# `docker run --rm -p 8181:8181 rego4k-demo`. Without Docker, Jib writes `jib-image.tar` to the build directory of
# the demo, and prints its path.
demo-image tag="rego4k-demo":
    #!/usr/bin/env bash
    set -euo pipefail
    if command -v docker > /dev/null; then task=jibDockerBuild; else task=jibBuildTar; fi
    ./gradlew ":demo:$task" -Djib.to.image={{tag}}

# Start the debugger with its example policy on a free port, and open it in the browser.
demo-debugger:
    ./gradlew :server-debugger:runExample

# Start the decision server on a bundle (a directory or a .tar.gz) with `rego4k run --server`, without signed
# decisions. It has OPA's REST API, the docs, the debugger and tree shaking, and it reads the bundle again each second.
# The path is relative to the directory of the shell. The server listens only on localhost.
server bundle=demo_bundle port="8181":
    ./gradlew -q :cli-full:cli
    {{quote(rego4k)}} run --server --addr localhost:{{port}} --watch --with-docs --with-debugger --with-shaking --bundle {{quote(join(invocation_directory(), bundle))}}

# Install the language server for editors, and print the path of its start script.
lsp:
    ./gradlew :server-lsp:installDist
    @echo "The start script of the language server: {{builds / "modules/server/lsp/build/install/rego4k-lsp/bin/rego4k-lsp"}}"

# Build rego4k's command line, the commands of opa with rego4k, and print the path of its start script.
# Run it as `opa` runs: `rego4k eval -d policies data.authz.allow`, `rego4k fmt -l policies` or `rego4k test policies`.
cli:
    ./gradlew -q :cli-full:cli
    @echo "The start script of rego4k: {{rego4k}}"

# Run the Rego tests of policy files with rego4k, as `opa test` does, for example `just test-rego -v policies`.
# The paths are relative to the directory of the shell. The exit code is the exit code of `opa test`.
[positional-arguments]
test-rego +args:
    #!/usr/bin/env bash
    set -euo pipefail
    ./gradlew -q :cli-full:cli
    cd {{quote(invocation_directory())}}
    {{quote(rego4k)}} test "$@"

# Write the website rego4k.dev, and serve it on http://localhost:<port> with the file server of the JDK.
site port="8000":
    #!/usr/bin/env bash
    set -euo pipefail
    ./gradlew :site-content:site
    echo "The site: http://localhost:{{port}}"
    "${JAVA_HOME:+$JAVA_HOME/bin/}java" -m jdk.httpserver -d {{quote(builds / "site/content/build/site")}} -p {{port}}

# Run all the checks: the tests, the OPA conformance suite and the checks of the code.
check:
    ./gradlew check

# Run the fuzz gate: rego4k against OPA on a fixed set of generated cases. It downloads opa if it is not there.
fuzz:
    ./gradlew fetchOpa fuzzGate

# Run fuzzing and mutation testing for a number of hours, or continue a stopped run. It downloads opa if it is not
# there. Ctrl-C stops it. The report is verification/soak/state/report.md. See verification/soak/README.md.
# Without the daemon, the run is in the process group of the terminal, so Ctrl-C gets to it.
soak hours="48":
    ./gradlew --no-daemon fetchOpa soak -Phours={{hours}}

# Run fuzzing and mutation testing of only some targets of verification/fuzz, and of the packages that they examine, for
# a number of hours, or continue a stopped run. The state and the report are in verification/soak/state-focus/.
soak-focus hours="24" targets="partial|shaking":
    ./gradlew --no-daemon fetchOpa soak -Phours={{hours}} '-Ptargets={{targets}}' -Pstate=state-focus

# Write the dependency lock files and the checksums of the dependencies again, for example after a change of
# gradle/libs.versions.toml. The new Gradle home is empty, so Gradle downloads each file that has a checksum. Thus no file
# of an earlier build can hide a missing checksum.
lock:
    #!/usr/bin/env bash
    set -euo pipefail
    home=$(mktemp -d)
    trap 'rm -rf "$home"' EXIT
    # Gradle adds checksums to the list and does not remove old ones. Without its list, it writes a new list.
    sed -i.old '/<components>/,/<\/components>/d' gradle/verification-metadata.xml
    rm gradle/verification-metadata.xml.old
    GRADLE_USER_HOME="$home" ./gradlew --no-daemon allDependencies --write-locks --write-verification-metadata sha256 > /dev/null

# Run the benchmark of all the engines, and write build/bench/report.html. It takes a long time.
bench:
    ./gradlew bench

# Find OPA's bug reports and security advisories that are not in verification/opa-issues/triaged.tsv. Writes
# verification/opa-issues/untriaged.md, and the text of each report to build/opa-issues/ for an agent.
opa-issues:
    python3 -I verification/opa-issues/issues.py
