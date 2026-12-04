# <img src="site/content/design-system/assets/logo.svg" alt="rego4k" height="56">

[![build](https://github.com/rego4k/rego4k/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/rego4k/rego4k/actions/workflows/build.yml?query=branch%3Amain)
[![Maven Central](https://img.shields.io/maven-central/v/dev.rego4k/rego4k-core?label=Maven%20Central)](https://central.sonatype.com/namespace/dev.rego4k)

Kotlin-native Rego as a hackable toolkit.

A JVM application can run [Rego](https://www.openpolicyagent.org) via a sidecar, a remote server, or wasm in
[GraalWasm](https://www.graalvm.org/webassembly/).

rego4k is a Kotlin library that evaluates [Rego](https://www.openpolicyagent.org/docs/latest/policy-language/)
(v1 syntax) in the JVM process of the
application, with the same results as OPA. It passes all 2538 cases of OPA's v1 conformance suite (OPA v1.23.0).

rego4k is a set of modules that you choose from: the engine, the builtins, the bundles, the servers, the debugger, the
command line and the JUnit runner. Each component is an interface, so you can replace or decorate it. The tables of
modules in [Modules](#modules) list the parts.

The website https://rego4k.dev has the guides and the reference. The demo is https://demo.rego4k.dev.

```kotlin
val policy = Rego.standard(Re2Engine).compile(Path.of("policies")) // each .rego file below the directory

val input = Moshi.parseValue(requestBody)                          // rego4k-http4k-json
val allowed = policy.allowed("data.authz.allow", input)
```

`allowed` is true only when the decision's value is `true`, as `ResultSet.Allowed()` is in OPA's Go API. Use it, or
`eval` for any other value. Do not count the solutions of `query`: as in OPA, a decision whose value is `false` still
gives one solution.

## What rego4k adds for a JVM codebase

- [A step-through debugger for your web app](https://rego4k.dev/why/#a-step-through-debugger-for-policies): Datastar
  routes that you mount in your own http4k application, or run as a server of their own. The browser shows the part of
  the input that each step of the Rego reads.
- [A small attack surface](https://rego4k.dev/why/#a-small-attack-surface): `rego4k-core` depends only on parser4k
  and tuples4k, and each external library is in a module that you choose.
- [The AST in Kotlin](https://rego4k.dev/why/#the-ast-in-kotlin): the parser and the compiler give typed Kotlin data
  for your own static analysis.
- [Tree shaking](https://rego4k.dev/why/#tree-shaking): `Bundle.shake` keeps only the rules and the data that the
  entrypoints of a bundle can reach.
- [Reproducible decisions, by choice](https://rego4k.dev/builtins/#a-builtin-is-pure-provided-or-impure): restrict an
  engine to pure and provided builtins, so that a policy cannot call `http.send` or `rand.intn`. A query records the
  provided values that it reads, such as the time, so that you can get the same result again.
- [Signed decisions](https://rego4k.dev/signed-decisions/): an in-toto statement in a DSSE envelope for each
  decision, which cosign can verify.
- [Hackable, composable, pluggable](https://rego4k.dev/why/#hackable-composable-pluggable): each part of the engine is
  an interface, and `Rego` gets its parts by constructor injection.
- [Partial evaluation](https://rego4k.dev/why/#partial-evaluation-for-data-filtering): `Policy.partial` gives OPA's
  residual queries for data filtering, as `opa eval --partial` does.
- [http4k and Datastar integrations](https://rego4k.dev/guides/server/): OPA's REST API, signed decisions, the
  debugger and the API docs as http4k modules, and `http.send` on an http4k `HttpHandler`.

[Why rego4k](https://rego4k.dev/why/) also describes the Rego tests in JUnit, the command line `rego4k` with the
commands of `opa`, and why a deep policy does not overflow the stack.

## Get started

Nothing is on Maven Central yet. The first release will put each module there in the group `dev.rego4k`, with the BOM
`rego4k-bom`, which gives each module the same version. Until then, run `./gradlew publishToMavenLocal` in a clone of
this repository, and add `mavenLocal()` to the repositories of your build.

```kotlin
dependencies {
    implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
    implementation("dev.rego4k:rego4k-core")
    implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
    implementation("dev.rego4k:rego4k-builtins-re2")            // the regex engine of OPA (RE2)
    implementation("dev.rego4k:rego4k-http4k-json")             // only to convert the JSON of http4k
    implementation("org.http4k:http4k-format-moshi")            // your JSON library, for example Moshi or Kondor
}
```

The guides start from the system that you run today:
- [Use rego4k in an existing application](https://rego4k.dev/guides/library/), in place of an OPA sidecar.
- [Build a custom decision server](https://rego4k.dev/guides/server/), with OPA's REST API on http4k.
- [Test your Rego with JUnit](https://rego4k.dev/guides/junit/), so that the Rego tests run in your build.
- [The debugger and the demo](https://rego4k.dev/guides/debugger/), to step through a policy.

## Modules

Each module has a README that explains its bounded context. [`modules/README.md`](modules/README.md) shows the main
packages of each module.

### [`modules`](modules/README.md)

The engine, and the modules outside a group.

| Module | Artifact | Contents |
|---|---|---|
| [`core`](modules/core/README.md) | `rego4k-core` | Values, the AST, the parser, the compiler, the evaluator and `Rego`. It has no builtins, and its only dependency is parser4k. |
| [`http4k-json`](modules/http4k-json/README.md) | `rego4k-http4k-json` | Conversion between the nodes of an http4k `Json` (Moshi, Kondor, Gson, ...) and Values. |
| [`formatter`](modules/formatter/README.md) | `rego4k-formatter` | A formatter for Rego v1 modules. Its output is the output of `opa fmt` of OPA 1.23.0, byte for byte. |
| [`bom`](modules/bom/README.md) | `rego4k-bom` | A Maven BOM that names the same version for each module in `modules`. The build makes the list from the modules. |

### [`modules/builtins`](modules/builtins/README.md)

The builtins of OPA, in sets. Each set is a module, so an application gets only the dependencies of the builtins that it uses.

| Module | Artifact | Contents |
|---|---|---|
| [`stdlib`](modules/builtins/stdlib/README.md) | `rego4k-builtins-stdlib` | All the builtins of OPA's library that rego4k has: `Builtins.stdlib(regex)`. It depends on the modules of the pure, provided, impure and `yaml.*` builtins. |
| [`stdlib-pure`](modules/builtins/stdlib-pure/README.md) | `rego4k-builtins-stdlib-pure` | The pure builtins of OPA's standard library: `Builtins.Pure.stdlib(regex)`, with the regex engine that you give. No dependencies except core. |
| [`stdlib-provided`](modules/builtins/stdlib-provided/README.md) | `rego4k-builtins-stdlib-provided` | The provided builtins of OPA's standard library: `Builtins.Provided.stdlib`. `time.now_ns`, the `time.*` builtins with the time zone data, the expiry checks of JWTs and x509 certificates, and `opa.runtime`. |
| [`stdlib-impure`](modules/builtins/stdlib-impure/README.md) | `rego4k-builtins-stdlib-impure` | The impure builtins of OPA's standard library: `Builtins.Impure.stdlib`. `http.send`, `net.lookup_ip_addr`, `rand.intn`, `uuid.rfc4122` and the `ES*` and `PS*` signatures of a JWT. |
| [`yaml`](modules/builtins/yaml/README.md) | `rego4k-builtins-yaml` | The `yaml.*` builtins: `Builtins.yaml`. The only module that uses snakeyaml. |
| [`re2`](modules/builtins/re2/README.md) | `rego4k-builtins-re2` | `Re2Engine`: the regex engine of OPA (RE2, with re2j), for `Builtins.Pure.stdlib(Re2Engine)`. The only module that uses re2j. |
| [`http4k-send`](modules/builtins/http4k-send/README.md) | `rego4k-builtins-http4k-send` | `Builtins.httpSend(handler)`: `http.send` on an http4k `HttpHandler`, with the results of OPA. |

### [`modules/bundles`](modules/bundles/README.md)

OPA bundles: read, write, sign and shake them.

| Module | Artifact | Contents |
|---|---|---|
| [`core`](modules/bundles/core/README.md) | `rego4k-bundles-core` | OPA bundles: read a `.tar.gz` or a directory, write a deterministic `.tar.gz`, and tree shaking (`Bundle.shake`), with the list of the builtins that the shaken bundle needs, and its dry run (`Bundle.shakeDryRun`): the lines of each file that tree shaking keeps, deletes and adds. |
| [`signing`](modules/bundles/signing/README.md) | `rego4k-bundles-signing` | The verification and the signing of OPA bundles, with the same algorithms and options as OPA. |

### [`modules/opa`](modules/opa/README.md)

The capabilities of OPA as interfaces, with OPA or rego4k as the engine.

| Module | Artifact | Contents |
|---|---|---|
| [`core`](modules/opa/core/README.md) | `rego4k-opa-core` | The capabilities of OPA as interfaces, for example `Evaluation` and `WasmBuilding`, and the sets `Toolchain` and `Opa`. Write against them, and choose OPA or rego4k as the engine. `WasmModules.rebuiltBy(opa)` gives a shaken bundle new wasm modules. |
| [`command-line`](modules/opa/command-line/README.md) | `rego4k-opa-command-line` | `Opa.cli()`: all the capabilities, with the `opa` binary and the JDK's `ProcessBuilder`. |
| [`server`](modules/opa/server/README.md) | `rego4k-opa-server` | `OpaServer`: the capabilities of OPA's REST API (evaluation and partial evaluation), through an http4k `HttpHandler`, for OPA's server or rego4k's server. |
| [`embedded`](modules/opa/embedded/README.md) | `rego4k-opa-embedded` | `Toolchain.embedded(rego)`: the capabilities that rego4k shares with OPA, with rego4k in the process. |

### [`modules/signing`](modules/signing/README.md)

Signed decisions, and the JWS and keys that they share with bundle signing.

| Module | Artifact | Contents |
|---|---|---|
| [`utils`](modules/signing/utils/README.md) | `rego4k-signing-utils` | The JWS, the signature algorithms and the PEM keys of OPA, and the canonical JSON form of a value. Bundle signing and decision signing use them. |
| [`verifier`](modules/signing/verifier/README.md) | `rego4k-signing-verifier` | The verification of a signed decision by its signature, for a system that receives decisions. No engine, bundles or builtins. |
| [`signer`](modules/signing/signer/README.md) | `rego4k-signing-signer` | Signed decisions: the output of a query as an in-toto attestation in a DSSE envelope, and its verification by a new evaluation. |

### [`modules/server`](modules/server/README.md)

The decision server on http4k. Each module is a part that an application mounts, or leaves out.

| Module | Artifact | Contents |
|---|---|---|
| [`core`](modules/server/core/README.md) | `rego4k-server-core` | The base of the decision server on http4k: `DecisionServer` and its modules, the hosted bundles, and the plumbing of OPA's REST API. See [`modules/server`](modules/server/README.md). |
| [`policies`](modules/server/policies/README.md) | `rego4k-server-policies` | OPA's Data API, Query API and health check for the bundles of the server. |
| [`lsp`](modules/server/lsp/README.md) | `rego4k-server-lsp` | A language server for Rego (LSP, with lsp4j): the diagnostics of the parser and the compiler, go to definition, references, hover, the outline and formatting. |
| [`debugger`](modules/server/debugger/README.md) | `rego4k-server-debugger` | A policy debugger in the browser: it steps through the Rego while the evaluator evaluates it, and shows the bindings, the part of the input that each step reads, and the output document as the rules make it. `./gradlew :server-debugger:run`. It can also run on the decision server, below a path such as `/debugger`, behind its authentication filter, with the bundles of the server. |
| [`signing`](modules/server/signing/README.md) | `rego4k-server-signing` | The signed decisions of the decision server, with a key and its certificate chain. Each signed decision names the principal that the authentication filter of the application gives. |
| [`shaking`](modules/server/shaking/README.md) | `rego4k-server-shaking` | The dry run of tree shaking for the bundles of the decision server: for a bundle and its entrypoints, the lines that tree shaking keeps, deletes and adds in each file, as JSON (`/v1/shaking`) and as a page in the browser below `/shaking`, with the explorer and the code view of the debugger. |

### [`modules/testing`](modules/testing/README.md)

Rego tests, as `opa test` runs them.

| Module | Artifact | Contents |
|---|---|---|
| [`core`](modules/testing/core/README.md) | `rego4k-testing-core` | The Rego tests of policies, as `opa test` runs them: `TestRunner`, the results of the tests and test cases, and the text of `opa test` (`PrettyReport`). |
| [`junit`](modules/testing/junit/README.md) | `rego4k-testing-junit` | `RegoTests.junit`: the Rego tests as JUnit 5 dynamic tests, with the file and the line of each test rule. |

### [`modules/cli`](modules/cli/README.md)

The command line `rego4k`. Each module adds commands, and `full` puts them in one jar.

| Module | Artifact | Contents |
|---|---|---|
| [`core`](modules/cli/core/README.md) | `rego4k-cli-core` | The base of the command line: `Command`, `Flags` (read as OPA reads them) and `Cli`, the dispatch to the commands. |
| [`opa`](modules/cli/opa/README.md) | `rego4k-cli-opa` | The commands of `opa` with rego4k: `eval`, `check`, `fmt`, `parse`, `test` and `build`, with OPA's flags, output and exit codes. A test runs 205 command lines through `opa` and `rego4k`, and compares them. |
| [`decision-signing`](modules/cli/decision-signing/README.md) | `rego4k-cli-decision-signing` | The commands of signed decisions: `sign-decision`, `verify-decision`, `reproduce-decision` and `sign-input`. |
| [`shaking`](modules/cli/shaking/README.md) | `rego4k-cli-shaking` | `rego4k shake`: the tree shaking of a bundle for its entrypoints, its dry run, and with `--wasm`, the build of its wasm modules by `opa build -t wasm`. |
| [`server`](modules/cli/server/README.md) | `rego4k-cli-server` | `rego4k run --server`: the decision server, with the flags of `opa run --server` that it can honour, and flags for the debugger, tree shaking, the docs and signed decisions. A test compares its Data API with `opa run --server`. |
| [`full`](modules/cli/full/README.md) | `rego4k-cli-full` | `rego4k` (`just cli`): the commands of each module in `modules/cli`, with OPA's builtins, in one runnable jar. |

### [`verification`](verification/README.md)

The checks of rego4k against OPA, and of its tests. The build does not publish these modules.

| Module | Contents |
|---|---|
| [`benchmark`](verification/benchmark/README.md) | The benchmark against native OPA and OPA's WebAssembly build. |
| [`fuzz`](verification/fuzz/README.md) | Differential testing against native OPA, with generated and mutated cases (`./gradlew fuzz`). |
| [`capabilities`](verification/capabilities/README.md) | The contract tests of the capabilities of OPA: one suite of cases for each capability, against each engine. |
| [`mutation`](verification/mutation/README.md) | Mutation testing with PIT (`./gradlew pitest`), to find the gaps in the tests. |
| [`soak`](verification/soak/README.md) | The long run of fuzzing and mutation testing on one machine (`./gradlew soak -Phours=48`). |
| [`unused-code`](verification/unused-code/README.md) | The check that fails the build if a declaration has no use. |

The [demo](demo/README.md) is the application at https://demo.rego4k.dev, and [`site`](site/README.md) is the website.

## Build and test

The build needs JDK 21. The `justfile` at the root holds the commands that we use most. Install
[`just`](https://github.com/casey/just), and run `just` to see the list. Each recipe runs `./gradlew`.

```sh
./gradlew check            # the tests (with the conformance suite), the warnings, and the static checks
just check                 # the same
just fuzz                  # the fuzz gate; it downloads opa if .bench-tools has none
just demo                  # the demo server with its policies: http://localhost:8181
just demo-debugger         # the debugger with its example policy, in your browser
just cli                   # build rego4k's command line, and print the path of its start script
just test-rego ./policies  # the Rego tests of the policies, as `opa test ./policies` runs them
just site                  # the website: http://localhost:8000
```

The pre-commit hook runs `./gradlew check fuzzGate`. [`AGENTS.md`](AGENTS.md) has the rules for the code, the
commits and the prose, and [`HANDOFF.md`](HANDOFF.md) has the layout and the current status.
[Build and contribute](https://rego4k.dev/project/) has the other commands, the publishing to Maven Central and the
ideas that are not designed yet.

## Verification

Coding agents wrote most of the engine code of rego4k. The verification compares rego4k with OPA: OPA's conformance
suite, about 2400 more cases with results from the OPA binary, and differential fuzzing against the OPA binary before
each commit. Mutation testing finds the gaps in the tests. A soak run of 48 hours on an Apple M2 Max compared 33 million
generated cases with OPA, and ran [PIT](https://pitest.org) on each package of the library. The build runs a fuzz gate of 25,642 cases on
each commit, and each night it runs 50,000 more programs and a part of the mutation tests. Benchmark thresholds fail the build when rego4k gets much
slower than native OPA. The modules are in
[`verification`](verification/README.md). [Testing and verification](https://rego4k.dev/verification/) describes each
layer, when it runs, the GitHub Actions build, and how to update the pinned version of OPA.

Each day, the workflow `opa-latest` tests rego4k against the latest release of OPA, if it is not the pinned version.
It records each tested version, and writes each difference from the pinned version, with a command that shows it, to
[`site/content/pages/opa-latest.md`](site/content/pages/opa-latest.md) ([on the site](https://rego4k.dev/opa-latest/)).
Give that page to a coding agent to fix the differences. The workflow fails until each difference is fixed or
documented in [`verification/opa-latest/documented-differences.tsv`](verification/opa-latest/documented-differences.tsv).
See [`verification/opa-latest`](verification/opa-latest/README.md).

## Reference

The website has the reference. Its Markdown is in [`site/content/pages`](site/content/pages). Change a page in the same commit as the
code that it describes.
- [Divergences from OPA](https://rego4k.dev/divergences/) ([`site/content/pages/divergences.md`](site/content/pages/divergences.md)):
  each case where rego4k gives a different result from OPA on purpose, and the faults of OPA that rego4k does or does
  not copy. The known differences of the fuzz gate have their reasons on this page.
- [Gaps](https://rego4k.dev/gaps/): the features of OPA that rego4k does not have, on purpose.
- [Builtins: pure, provided and impure](https://rego4k.dev/builtins/): how an engine gets its builtins, how a query
  result can be reproduced, and how rego4k reads JSON and YAML.
- [Signed decisions](https://rego4k.dev/signed-decisions/) and
  [the format of a signed decision](https://rego4k.dev/decision/v1/) (the predicate type
  `https://rego4k.dev/decision/v1`).
- [Modules](https://rego4k.dev/modules/): the table above, on the site.

## Licence

rego4k is under the Apache License, Version 2.0. See [`LICENSE`](LICENSE).
