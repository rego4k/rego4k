# The commands that we use most. Run `just` to see the list. Each recipe runs ./gradlew in the root of the repository.

# The bundle of the demo with RBAC for an HTTP API.
demo_bundle := justfile_directory() / "demo/src/main/kotlin/rego4k/demo/bundles/default/rego"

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

# Start the default server on a bundle (a directory or a .tar.gz), without signed decisions.
server bundle=demo_bundle port="8181":
    ./gradlew :server-all:run --args="--without=signing {{join(invocation_directory(), bundle)}} {{port}}"

# Install the language server for editors, and print the path of its start script.
lsp:
    #!/usr/bin/env bash
    set -euo pipefail
    ./gradlew :server-lsp:installDist
    # In the devcontainer, Gradle writes the build directories below its own home (see settings.gradle.kts).
    build="modules/server/lsp/build"
    if [ "${DEVCONTAINER:-}" = "true" ]; then build="${GRADLE_USER_HOME:-$HOME/.gradle}/builds{{justfile_directory()}}/$build"; fi
    echo "The start script of the language server: $(cd "$build/install/rego4k-lsp/bin" && pwd)/rego4k-lsp"

# Build rego4k's command line, the commands of opa with rego4k, and print the path of its start script.
# Run it as `opa` runs: `rego4k eval -d policies data.authz.allow`, `rego4k fmt -l policies` or `rego4k test policies`.
cli:
    #!/usr/bin/env bash
    set -euo pipefail
    ./gradlew -q :cli-full:cli
    # In the devcontainer, Gradle writes the build directories below its own home (see settings.gradle.kts).
    build="modules/cli/full/build"
    if [ "${DEVCONTAINER:-}" = "true" ]; then build="${GRADLE_USER_HOME:-$HOME/.gradle}/builds{{justfile_directory()}}/$build"; fi
    echo "The start script of rego4k: $(cd "$build/cli" && pwd)/rego4k"

# Run the Rego tests of policy files with rego4k, as `opa test` does, for example `just test-rego -v policies`.
# The paths are relative to the directory of the shell. The exit code is the exit code of `opa test`.
[positional-arguments]
test-rego +args:
    #!/usr/bin/env bash
    set -euo pipefail
    ./gradlew -q :cli-full:cli
    # In the devcontainer, Gradle writes the build directories below its own home (see settings.gradle.kts).
    build="modules/cli/full/build"
    if [ "${DEVCONTAINER:-}" = "true" ]; then build="${GRADLE_USER_HOME:-$HOME/.gradle}/builds{{justfile_directory()}}/$build"; fi
    script="$(cd "$build/cli" && pwd)/rego4k"
    cd {{quote(invocation_directory())}}
    "$script" test "$@"

# Write the website rego4k.dev, and serve it on http://localhost:<port> with the file server of the JDK.
site port="8000":
    #!/usr/bin/env bash
    set -euo pipefail
    ./gradlew :site:site
    # In the devcontainer, Gradle writes the build directories below its own home (see settings.gradle.kts).
    build="site/build"
    if [ "${DEVCONTAINER:-}" = "true" ]; then build="${GRADLE_USER_HOME:-$HOME/.gradle}/builds{{justfile_directory()}}/$build"; fi
    echo "The site: http://localhost:{{port}}"
    "${JAVA_HOME:+$JAVA_HOME/bin/}java" -m jdk.httpserver -d "$(cd "$build/site" && pwd)" -p {{port}}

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

# Write the dependency lock files again, for example after a change of gradle/libs.versions.toml. The trees go to /dev/null.
lock:
    ./gradlew allDependencies --write-locks > /dev/null

# Run the benchmark of all the engines, and write build/bench/report.html. It takes a long time.
bench:
    ./gradlew bench
