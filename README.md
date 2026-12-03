# rego4k

rego4k is an implementation of [Rego](https://www.openpolicyagent.org/docs/latest/policy-language/), the policy
language of the Open Policy Agent (OPA), in Kotlin. It runs Rego (v1 syntax) in the JVM, without a Go binary,
sidecar process or WebAssembly runtime. It passes all 2538 cases of OPA's v1 conformance suite (OPA v1.23.0).

The website is https://rego4k.dev, with the guides to get started. The demo is https://demo.rego4k.dev.

```kotlin
val rego = Rego(Builtins.stdlib + Builtins.yaml)                // the pure builtins of OPA's library
val policy = rego.compile(mapOf(RegoFileName("authz.rego") to RegoFile(source)))

val input = Jackson.toValue(Jackson.parse(requestBody))        // rego4k-http4k-json
val allowed = policy.allowed("data.authz.allow", input)
```

`allowed` is true only when the decision's value is `true`, as `ResultSet.Allowed()` is in OPA's Go API. Use it, or
`eval` for any other value. Do not count the solutions of `query`: as in OPA, a decision whose value is `false` still
gives one solution.

## Why rego4k exists

OPA is the standard engine for Rego, and it is written in Go. A JVM application has these choices to use it:
- Call an OPA server (a sidecar or a service). This adds a process, a network call and a deployment.
- Run OPA's WebAssembly build in a WebAssembly runtime. This needs a runtime, and the WebAssembly build does not
  include all builtins. The application must supply many of them itself.

rego4k is a third choice: a library that evaluates Rego in the same process, with the same results as OPA. An engine
that we control, in a language and runtime that we know, also gives a Kotlin codebase these things.

### A step-through debugger for policies

We want to see how a policy makes its decision: to step through the Rego, and to see which part of the input each
step examines. OPA can step through a policy in an editor, with the debug adapter of
[Regal](https://openpolicyagent.org/projects/regal/debug-adapter). [`rego4k-server-debugger`](modules/server/debugger/README.md)
steps through the Rego in the browser, with no editor: it shows the part of the input that each step reads, steps
back, and shows the output document as the rules make it.

To show it, do these steps:
1. Run `./gradlew :server-debugger:runExample`. It opens the page in your browser, with an example policy: the rule `allow`
   reads the roles of the user, and the rule `deny` reads the price of each item.
2. Press Ctrl+Enter (or click **Debug**) to start a replay of the query `data.app`.
3. Press F11 a few times. The code view marks each step. At `some role in input.user.roles`, the Input panel
   highlights `input.user.roles[0]`, and the Bindings panel shows `role`.
4. Click the line number of `item.price > 100` (line 12) to set a breakpoint, then press F8. The debugger stops for
   each item, and the Input panel highlights `input.items[0].price`, then `input.items[1].price`.
5. Press F8 again. The Output panel shows `deny` as it grows: `"item b costs too much"`.
6. Click **Step back**. Each step evaluates the query again from the start, so the server keeps no state, and a step
   back is as cheap as a step forward.

The first start compiles the modules, so it can take a minute. After that, the page opens in about 3 s.

### A small attack surface

The OPA 1.23.0 binary holds 84 Go modules (`go version -m opa` lists them), for example
gRPC, Protocol Buffers, about 30 OpenTelemetry modules, ORAS and Prometheus, and the Go standard library. A CVE in any of
them is a CVE alert in the image of the application. For example,
[CVE-2022-41717](https://nvd.nist.gov/vuln/detail/CVE-2022-41717) is in `golang.org/x/net`, and OPA
[v0.47.2](https://github.com/open-policy-agent/opa/releases/tag/v0.47.2) was a release only to update that module. OPA
has CVEs of its own too, for example [CVE-2025-46569](https://nvd.nist.gov/vuln/detail/CVE-2025-46569) in its server
and [CVE-2024-8260](https://nvd.nist.gov/vuln/detail/CVE-2024-8260) on Windows. rego4k keeps its dependencies to a
minimum, so that it causes few alerts:
- [`rego4k-core`](modules/core/README.md) depends only on [parser4k](https://github.com/fork-handles/forkhandles) (with its `tuples4k`) and the
  Kotlin standard library. parser4k and tuples4k are small and simple: together about 1070 lines of Kotlin in 24
  files (about 800 lines of code; most of tuples4k is generated tuple types), with no other dependencies. You can read
  all of it in an hour.
- OPA's standard library ([`rego4k-builtins-stdlib-pure`](modules/builtins/stdlib-pure/README.md), [`rego4k-builtins-stdlib-provided`](modules/builtins/stdlib-provided/README.md) and
  [`rego4k-builtins-stdlib-impure`](modules/builtins/stdlib-impure/README.md)), bundles, bundle signing
  and signed decisions add no external dependency. They use the JDK, for example for the cryptography.
- Each module that needs an external dependency is a module that you choose:
  - [`rego4k-builtins-yaml`](modules/builtins/yaml/README.md): [snakeyaml-engine](https://bitbucket.org/snakeyaml/snakeyaml-engine), a YAML 1.2 parser.
    OPA's `yaml.*` builtins, YAML data files in bundles and `# METADATA` blocks need it, and the JDK has no YAML
    parser.
  - [`rego4k-builtins-re2`](modules/builtins/re2/README.md): [re2j](https://github.com/google/re2j), Google's port of the RE2 regex engine to Java. OPA
    uses Go's RE2, so re2j gives OPA's regex syntax and results, and a time that grows linearly with the input.
    Without it, `Builtins.stdlib` uses `java.util.regex`, which differs from RE2 (see
    [Regex with `java.util.regex`](#regex-with-javautilregex)).
  - [`rego4k-http4k-json`](modules/http4k-json/README.md), [`rego4k-builtins-http4k-send`](modules/builtins/http4k-send/README.md), [`rego4k-server-policies`](modules/server/policies/README.md) and [`rego4k-server-debugger`](modules/server/debugger/README.md):
    [http4k](https://www.http4k.org), an HTTP toolkit for Kotlin. [`rego4k-http4k-json`](modules/http4k-json/README.md) converts the JSON of http4k to
    values. [`rego4k-builtins-http4k-send`](modules/builtins/http4k-send/README.md) sends `http.send` to an `HttpHandler`. The decision server and the debugger are web servers. We chose http4k because it has few dependencies and a very good
    record of CVEs.
  - [`rego4k-server-policies`](modules/server/policies/README.md) and [`rego4k-server-debugger`](modules/server/debugger/README.md) also use `http4k-api-openapi` (the typed routes and their OpenAPI
    description) and `http4k-format-kondor-json` (the JSON of that description). They bring only small modules of
    http4k and [Kondor](https://github.com/uberto/kondor-json), a small JSON library for Kotlin with no reflection.
    Kondor depends only on the Kotlin standard library. We did not use Jackson, which has many modules and a long
    record of CVEs. The Rego documents in the bodies of the server stay values, with the JSON of core.
  - [`rego4k-server-debugger`](modules/server/debugger/README.md) also uses `http4k-web-datastar` (the events of [Datastar](https://data-star.dev)), which brings
    `values4k`. The debugger renders its HTML with
    [kotlinx.html](https://github.com/Kotlin/kotlinx.html), which depends only on the Kotlin standard library. It
    serves the Datastar client (one JavaScript file, MIT licence) from its own module, and it has no other JavaScript.
  - [`rego4k-server-docs`](modules/server/docs/README.md) shows the OpenAPI descriptions of the server as an HTML page,
    with kotlinx.html and no JavaScript. We did not use Swagger UI or Redoc: the browser loads them from a CDN, or
    http4k serves them from a webjar of more than 1 MB of JavaScript.
  - [`rego4k-server-lsp`](modules/server/lsp/README.md): [lsp4j](https://github.com/eclipse-lsp4j/lsp4j), the Eclipse implementation of the Language Server
    Protocol for Java. It reads and writes the JSON-RPC messages between the editor and the language server, so that
    [`rego4k-server-lsp`](modules/server/lsp/README.md) holds only the Rego part.

The build locks its dependencies. A lock file (`gradle.lockfile` in each module) pins the version of each dependency,
transitive dependencies included. Thus a build cannot use a new version of a dependency without a commit. If a
dependency has no lock state, the build fails. The lock files also pin the Gradle plugins of the build and the tools of
the build, for example the Kotlin compiler and PIT.

### The AST in Kotlin

The parser and the compiler give typed Kotlin data, not text. An application can do any static analysis that it
needs, for example to find the rules that read a part of the input, or to check a policy against the rules of a team.
[`rego4k-server-lsp`](modules/server/lsp/README.md) is a language server that is built on it.

### Hackable, composable, pluggable

Each component of rego4k is an interface, even when it has only one implementation: `Rego`, the `Parser`, the
`Compiler`, the `TypeChecker`, the `Evaluator` and the `RegoCache`, and so on. `Rego` gets its parts by constructor
injection, so an application can replace or decorate any part and still compose a working system. `ReplaceablePartsTest` runs this
example:

```kotlin
val parser = Parser(Builtins.stdlib)
val rego = Rego(
    builtins = Builtins.stdlib,
    parser = object : Parser by parser {   // a decorator of the default parser
        override fun parseModule(source: String, file: String) = logTime("parse") { parser.parseModule(source, file) }
    },
    cache = RegoCache(maxBytes = 64_000_000),
)
```

rego4k also hides little. A declaration is private only if a use from outside is dangerous. A part that can change
in any release is marked `@Rego4kVolatile`: you can use it, but you must opt in (`@OptIn(Rego4kVolatile::class)`),
so that you know that you depend on it. rego4k is hackable. We want to provide you with a toolkit that allows you to solve problems we did not anticipate by recombining or replacing parts in novel ways- we try to stick to the properties of [CUPID](https://dannorth.net/blog/cupid-for-joyful-coding/).

### Tree shaking

Teams share Rego. A `lib` directory with the rules for roles, change windows and requests goes into the bundle of
each service. The `authz/allow` decision of one service can use 10% of those rules, but the other 90% are in its
bundle too. A reader of the policy must find out which rules the decision can reach, and a review or an audit must
read all of them.

`Bundle.shake` does that work. It follows the references from each entrypoint, and it makes a bundle with only the
rules and the data that the entrypoints can reach:

```rego
# lib/roles.rego                                # The shaken bundle keeps this file without `can_audit`:
package lib.roles

is_admin(user) if user in data.roles.admins     # reachable: authz.allow calls it
can_audit(user) if user in data.roles.auditors  # not reachable
```

```kotlin
val shaken = bundle.shake(rego, "authz/allow")
```

The shaken bundle also keeps its hash stable. Many systems decide from the hash of a bundle that a policy changed:
to start a deployment, to clear a cache of decisions, or to record which policy made a signed decision. If each
bundle holds the whole `lib` directory, a change to any shared rule changes the hash of each bundle, even when no
entrypoint of the bundle reads that rule. A shaken bundle keeps only the source text of the reachable rules. Thus a
change to an unreachable rule does not change its bytes or its hash, and the hash changes only when the behaviour
of an entrypoint can change. The `.manifest` stays as it is, so a change to it still changes the hash. By default,
the shaken bundle has no wasm modules, because rego4k cannot compile Rego to WebAssembly. An application that needs
them gives a `WasmBuilding`, for example `Opa.cli()`, and OPA builds new wasm modules from the shaken Rego. See
[`rego4k-opa-core`](modules/opa/core/README.md).

`Bundle.shake` also lists the builtins that the kept rules call. Give an engine only those builtins, and the policy
cannot call a builtin that its entrypoints do not use, for example `http.send`. See
[`rego4k-bundles-core`](modules/bundles/core/README.md).

To see what tree shaking does before you deploy, `Bundle.shakeDryRun` lists the lines of each file that the shaken
bundle keeps, deletes and adds. The module [`rego4k-server-shaking`](modules/server/shaking/README.md) shows it as JSON
and as a page, with each deleted line struck through. The demo opens that page from the page of each policy.

### A choice of deterministic policies

An application can choose to allow only policies whose results are deterministic and can be reproduced. Each builtin
has one of three kinds:

| Kind | Its result depends on | Examples | Can a query give the same result again? |
|---|---|---|---|
| `Builtin.Pure` | its arguments only | `count`, `sprintf`, `regex.match` | Yes, always. |
| `Builtin.Provided` | its arguments, and a value that the runtime gives to the query | `time.now_ns`, `time.date` with a zone, `opa.runtime` | Yes, if the query gets the same value again. rego4k records each provided value that the query reads, for example the time and the version of the time zone data, so that it can give it again. |
| `Builtin.Impure` | something that nobody can give again | `rand.intn`, `http.send`, `uuid.rfc4122` | No. A random value comes from the algorithm of this version, and a server can answer differently tomorrow. |

A pure `Rego` accepts pure and provided builtins, and rejects each impure builtin. See
[A query result can be reproduced](#a-query-result-can-be-reproduced).

### Signed decisions

[`rego4k-signing-signer`](modules/signing/signer/README.md) signs the output of a query with the hashes of the
policy, the input and the data, as an in-toto statement that cosign can verify. A verifier can evaluate the query again
with the same provided values. [`rego4k-server-signing`](modules/server/signing/README.md) adds to the server, like OPA's, a route that signs each decision
for the principal of the caller. Another system verifies it with only the certificate of an authority. The caller
does not know the provided values before the query, so each signed decision gives them, and the signature covers them.
The plain Data API of the server gives them with `provided=true`.

### `http.send` in memory

A policy that calls `http.send` is hard to test with OPA. Each test needs a server, a free port and the network, so
the tests are slow and can fail for reasons that have nothing to do with the policy.

[`rego4k-builtins-http4k-send`](modules/builtins/http4k-send/README.md) sends each request to an http4k `HttpHandler`,
not to the network. In a test, the handler is a function in memory, so a test of a policy that calls `http.send` is
as fast as any other unit test and needs nothing to be running:

```kotlin
val staffDirectory: HttpHandler = routes(
    "/staff/{id}" bind GET to { Response(OK).header("Content-Type", "application/json").body("""{"manager": "bob"}""") },
)
val rego = Rego(Builtins.stdlib + Builtins.httpSend(staffDirectory))
```

The same policy in production gets an HTTP client, with its own filters for timeouts, retries and authentication.

### Deterministic bundles

A bundle written by rego4k always has the same bytes. `Bundle.hash` can leave out the revision, so that a deployment
changes only when the behaviour can change.

### Rego tests in the build of the application

Teams write Rego tests for their policies: rules whose names start with `test_`. `opa test` runs them. rego4k runs the
same tests without the `opa` binary, with the same outcomes and the same text (see
[`rego4k-testing-core`](modules/testing/core/README.md)). With [`rego4k-testing-junit`](modules/testing/junit/README.md),
each Rego test is a JUnit test, so Gradle and the IDE show it next to the Kotlin tests:

```kotlin
@TestFactory
fun policies() = RegoTests.junit(Rego(Builtins.stdlib), File("policies"))
```

`just test-rego <path>` runs the tests on the command line, with the text and the exit codes of `opa test`. It runs
`rego4k test`, the `test` command of [rego4k's command line](modules/cli/opa/README.md). A test compares the two on 26
directories of policies. The bundles `default`, `expenses` and `orders` of the
[demo](demo/README.md) have tests.

### A command line like `opa`

`rego4k` is the command line of `opa` with rego4k in place of OPA: `eval`, `check`, `fmt`, `parse`, `test` and `build`,
with OPA's flags, output and exit codes. It is one jar, so it runs on each platform that has a JVM, with no Go binary.
Scripts, CI steps and pre-commit hooks that call `opa fmt` or `opa check` can call it with no other change.

```sh
just cli
rego4k eval -d policies -i input.json -f pretty data.authz.allow
```

A test runs the same command lines through `opa` and `rego4k`, and compares the output and the exit codes. Thus a
capability that rego4k does not have shows as a failed command. See [`modules/cli`](modules/cli/README.md) and [`modules/cli/opa`](modules/cli/opa/README.md).

The jar also has the commands of rego4k's other areas:

```sh
rego4k run --server -b bundle.tar.gz --with-debugger --with-shaking      # the decision server, as `opa run --server`
rego4k shake -e authz/allow --wasm -o shaken.tar.gz bundle.tar.gz         # tree shaking, then `opa build -t wasm`
rego4k sign-decision -b bundle.tar.gz -i input.json --signing-key leaf.key --signing-algorithm ES256 authz/allow
rego4k verify-decision --trusted-authority root.pem --trusted-algorithm ES256 decision.json
```

See [`modules/cli/server`](modules/cli/server/README.md), [`modules/cli/shaking`](modules/cli/shaking/README.md) and
[`modules/cli/decision-signing`](modules/cli/decision-signing/README.md).

### No limits from the stack

A long body, a deep rule chain or a deep document does not overflow the stack, and rego4k has no limit on the depth of
JSON or YAML. See [Divergences from OPA](#divergences-from-opa).

## Modules

| Module | Artifact | Contents |
|---|---|---|
| [`modules/core`](modules/core/README.md) | `rego4k-core` | Values, the AST, the parser, the compiler, the evaluator and `Rego`. It has no builtins, and its only dependency is parser4k. |
| [`modules/builtins/stdlib-pure`](modules/builtins/stdlib-pure/README.md) | `rego4k-builtins-stdlib-pure` | The pure builtins of OPA's standard library: `Builtins.stdlib`. No dependencies except core. |
| [`modules/builtins/stdlib-provided`](modules/builtins/stdlib-provided/README.md) | `rego4k-builtins-stdlib-provided` | The provided builtins of OPA's standard library: `Builtins.provided`. `time.now_ns`, the `time.*` builtins with the time zone data, the expiry checks of JWTs and x509 certificates, and `opa.runtime`. |
| [`modules/builtins/stdlib-impure`](modules/builtins/stdlib-impure/README.md) | `rego4k-builtins-stdlib-impure` | The impure builtins of OPA's standard library: `Builtins.impure`. `http.send`, `net.lookup_ip_addr`, `rand.intn`, `uuid.rfc4122` and the `ES*` and `PS*` signatures of a JWT. |
| [`modules/builtins/yaml`](modules/builtins/yaml/README.md) | `rego4k-builtins-yaml` | The `yaml.*` builtins: `Builtins.yaml`. The only module that uses snakeyaml. |
| [`modules/builtins/re2`](modules/builtins/re2/README.md) | `rego4k-builtins-re2` | The builtins that compile a regex, with RE2 (re2j) as the engine: `Builtins.re2`. The only module that uses re2j. |
| [`modules/builtins/http4k-send`](modules/builtins/http4k-send/README.md) | `rego4k-builtins-http4k-send` | `Builtins.httpSend(handler)`: `http.send` on an http4k `HttpHandler`, with the results of OPA. |
| [`modules/http4k-json`](modules/http4k-json/README.md) | `rego4k-http4k-json` | Conversion between the nodes of an http4k `Json` (Jackson, Gson, Moshi, ...) and Values. |
| [`modules/bundles/core`](modules/bundles/core/README.md) | `rego4k-bundles-core` | OPA bundles: read a `.tar.gz` or a directory, write a deterministic `.tar.gz`, and tree shaking (`Bundle.shake`), with the list of the builtins that the shaken bundle needs, and its dry run (`Bundle.shakeDryRun`): the lines of each file that tree shaking keeps, deletes and adds. |
| [`modules/opa/core`](modules/opa/core/README.md) | `rego4k-opa-core` | The capabilities of OPA as interfaces, for example `Evaluation` and `WasmBuilding`, and the sets `Toolchain` and `Opa`. Write against them, and choose OPA or rego4k as the engine. `WasmModules.rebuiltBy(opa)` gives a shaken bundle new wasm modules. |
| [`modules/opa/command-line`](modules/opa/command-line/README.md) | `rego4k-opa-command-line` | `Opa.cli()`: all the capabilities, with the `opa` binary and the JDK's `ProcessBuilder`. |
| [`modules/opa/server`](modules/opa/server/README.md) | `rego4k-opa-server` | `OpaServer`: the capabilities of OPA's REST API (evaluation and partial evaluation), through an http4k `HttpHandler`, for OPA's server or rego4k's server. |
| [`modules/opa/embedded`](modules/opa/embedded/README.md) | `rego4k-opa-embedded` | `Toolchain.embedded(rego)`: the capabilities that rego4k shares with OPA, with rego4k in the process. |
| [`modules/signing/utils`](modules/signing/utils/README.md) | `rego4k-signing-utils` | The JWS, the signature algorithms and the PEM keys of OPA, and the canonical JSON form of a value. Bundle signing and decision signing use them. |
| [`modules/bundles/signing`](modules/bundles/signing/README.md) | `rego4k-bundles-signing` | The verification and the signing of OPA bundles, with the same algorithms and options as OPA. |
| [`modules/signing/verifier`](modules/signing/verifier/README.md) | `rego4k-signing-verifier` | The verification of a signed decision by its signature, for a system that receives decisions. No engine, bundles or builtins. |
| [`modules/signing/signer`](modules/signing/signer/README.md) | `rego4k-signing-signer` | Signed decisions: the output of a query as an in-toto attestation in a DSSE envelope, and its verification by a new evaluation. |
| [`modules/server/core`](modules/server/core/README.md) | `rego4k-server-core` | The base of the decision server on http4k: `DecisionServer` and its modules, the hosted bundles, and the plumbing of OPA's REST API. See [`modules/server`](modules/server/README.md). |
| [`modules/server/policies`](modules/server/policies/README.md) | `rego4k-server-policies` | OPA's Data API, Query API and health check for the bundles of the server. |
| [`modules/testing/core`](modules/testing/core/README.md) | `rego4k-testing-core` | The Rego tests of policies, as `opa test` runs them: `TestRunner`, the results of the tests and test cases, and the text of `opa test` (`PrettyReport`). |
| [`modules/testing/junit`](modules/testing/junit/README.md) | `rego4k-testing-junit` | `RegoTests.junit`: the Rego tests as JUnit 5 dynamic tests, with the file and the line of each test rule. |
| [`modules/cli/core`](modules/cli/core/README.md) | `rego4k-cli-core` | The base of the command line: `Command`, `Flags` (read as OPA reads them) and `Cli`, the dispatch to the commands. |
| [`modules/cli/opa`](modules/cli/opa/README.md) | `rego4k-cli-opa` | The commands of `opa` with rego4k: `eval`, `check`, `fmt`, `parse`, `test` and `build`, with OPA's flags, output and exit codes. A test runs 205 command lines through `opa` and `rego4k`, and compares them. |
| [`modules/cli/decision-signing`](modules/cli/decision-signing/README.md) | `rego4k-cli-decision-signing` | The commands of signed decisions: `sign-decision`, `verify-decision`, `reproduce-decision` and `sign-input`. |
| [`modules/cli/shaking`](modules/cli/shaking/README.md) | `rego4k-cli-shaking` | `rego4k shake`: the tree shaking of a bundle for its entrypoints, its dry run, and with `--wasm`, the build of its wasm modules by `opa build -t wasm`. |
| [`modules/cli/server`](modules/cli/server/README.md) | `rego4k-cli-server` | `rego4k run --server`: the decision server, with the flags of `opa run --server` that it can honour, and flags for the debugger, tree shaking, the docs and signed decisions. A test compares its Data API with `opa run --server`. |
| [`modules/cli/full`](modules/cli/full/README.md) | `rego4k-cli-full` | `rego4k` (`just cli`): the commands of each module in `modules/cli`, with OPA's builtins, in one runnable jar. |
| [`modules/formatter`](modules/formatter/README.md) | `rego4k-formatter` | A formatter for Rego v1 modules. Its output is the output of `opa fmt` of OPA 1.23.0, byte for byte. |
| [`modules/server/lsp`](modules/server/lsp/README.md) | `rego4k-server-lsp` | A language server for Rego (LSP, with lsp4j): the diagnostics of the parser and the compiler, go to definition, references, hover, the outline and formatting. |
| [`modules/server/debugger`](modules/server/debugger/README.md) | `rego4k-server-debugger` | A policy debugger in the browser: it steps through the Rego while the evaluator evaluates it, and shows the bindings, the part of the input that each step reads, and the output document as the rules make it. `./gradlew :server-debugger:run`. It can also run on the decision server, below a path such as `/debugger`, behind its authentication filter, with the bundles of the server. |
| [`modules/server/signing`](modules/server/signing/README.md) | `rego4k-server-signing` | The signed decisions of the decision server, with a key and its certificate chain. Each signed decision names the principal that the authentication filter of the application gives. |
| [`modules/server/shaking`](modules/server/shaking/README.md) | `rego4k-server-shaking` | The dry run of tree shaking for the bundles of the decision server: for a bundle and its entrypoints, the lines that tree shaking keeps, deletes and adds in each file, as JSON (`/v1/shaking`) and as a page in the browser below `/shaking`, with the explorer and the code view of the debugger. |
| [`modules/server/all`](modules/server/all/README.md) | `rego4k-server-all` | The default decision server: its `main` runs all the modules of the server. |
| [`modules/bom`](modules/bom/README.md) | `rego4k-bom` | A Maven BOM that names the same version for each module in `modules`. The build makes the list from the modules. |
| [`verification/benchmark`](verification/benchmark/README.md) | | The benchmark against native OPA and OPA's WebAssembly build. |
| [`verification/fuzz`](verification/fuzz/README.md) | | Differential testing against native OPA, with generated and mutated cases (`./gradlew fuzz`). |
| [`verification/capabilities`](verification/capabilities/README.md) | | The contract tests of the capabilities of OPA: one suite of cases for each capability, against each engine. |
| `verification/unused-code` | | The check that fails the build if a declaration has no use. |

## Decisions

### The engine has no builtins of its own

Core has no builtins, not even `==` or `+`. In Rego, operators are calls of builtins (`a + b` is `plus(a, b)`),
and the engine treats all of them in the same way. You give an engine its builtins as a `Builtins` value:

```kotlin
Rego(Builtins.stdlib)                                                    // the pure builtins of OPA's library
Rego(Builtins.stdlib + Builtins.provided)                                // and the provided builtins (rego4k-builtins-stdlib-provided)
Rego(Builtins.stdlib + Builtins.provided + Builtins.impure)              // and the impure builtins (rego4k-builtins-stdlib-impure)
Rego(Builtins.stdlib + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })   // and one of your own
Rego(Builtins.of(Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }))   // only your own
```

An engine can also get fewer builtins. `Builtins.only` keeps the builtins with the given names. For example, a
shaken bundle lists the builtins that its rules can call (see [`rego4k-bundles-core`](modules/bundles/core/README.md)):

```kotlin
val shaken = bundle.shake(Rego(Builtins.stdlib + Builtins.yaml), "authz/allow")
val rego = Rego((Builtins.stdlib + Builtins.yaml).only(shaken.builtins))
```

The standard library is not privileged. [`rego4k-builtins-stdlib-pure`](modules/builtins/stdlib-pure/README.md) uses only the public API of core. Thus a builtin that you
write can do everything that a standard builtin can do. To change a standard builtin, add one with the same name:
the later builtin replaces the earlier one.

### A builtin is pure, provided or impure

Some builtins read more than their arguments. Compare these three rules:

```rego
expired if time.now_ns() > input.token.exp * 1000000000                  # reads the time of the query
late if time.clock([time.now_ns(), "America/Mexico_City"])[0] >= 18      # also reads the time zone data
ticket := uuid.rfc4122("ticket")                                         # reads a random value
```

A year later, an auditor evaluates `expired` again with the same token, and gets `true`. On the day of the decision,
the token was valid. But the runtime gave the query its time. If the decision recorded that time, the runtime can give
the same time again, and the auditor gets the result of that day.

The time zone data is similar. In 2022 Mexico stopped daylight saving time, and the rules of `America/Mexico_City`
changed in the next release of the data. Thus `late` can give a different result for the same instant. The runtime
cannot give old data again, but it can record the version that it read, for example `2026e`. An auditor with the same
version gets the same result. An auditor with a different version learns why the result can differ.

`ticket` is different. The values that come from a random seed depend on the algorithm and on the order of the calls,
and a new version of rego4k or of the JVM can change both. Thus a recorded seed does not give the same `ticket` again.
The network is different too. `http.send` asks a server, and the server can give another answer tomorrow. The runtime
cannot give that answer again.

Thus each builtin has one of three kinds. The kind is a type, so the compiler shows it to a reader:
- **`Builtin.Pure`** depends only on its arguments. For example `count`, `sprintf`, `regex.match`,
  `time.parse_rfc3339_ns`, `io.jwt.verify_rs256` and `trace`. `test.sleep` waits, but it does not change a result.
  `json.verify_schema` and `json.match_schema` are pure too: OPA can fetch a remote schema, but rego4k reads only a
  `$ref` in the same schema.
- **`Builtin.Provided`** also reads a value that the runtime provides. The query records each value that it reads, and
  the runtime can give the value again:
  - **the time of the query:** `time.now_ns`, and the expiry checks of `io.jwt.decode_verify`,
    `crypto.x509.parse_and_verify_certificates` and `crypto.x509.parse_and_verify_certificates_with_options`;
  - **the time zone data and the local zone:** `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`,
    `time.format`, `time.add_date` and `time.diff` with a named zone, with `"Local"`, or with a zone abbreviation such
    as `MST`. OPA looks for a zone abbreviation in the local zone;
  - **the runtime:** `opa.runtime`.
- **`Builtin.Impure`** depends on something that the runtime cannot give again:
  - **randomness:** `rand.intn`, `uuid.rfc4122`, and the `ES*` and `PS*` signatures of `io.jwt.encode_sign` and
    `io.jwt.encode_sign_raw`, because these signatures use a random value. The `HS*`, `RS*` and `EdDSA` signatures are
    the same each time, so they are pure;
  - **the network:** `http.send` and `net.lookup_ip_addr`.

Each kind is in its own module, so the dependencies of an application show the kinds that it uses:

```kotlin
Rego(Builtins.stdlib)                                         // time.now_ns() fails: add Builtins.provided
Rego(Builtins.stdlib + Builtins.provided)                     // the results can be reproduced
Rego(Builtins.stdlib + Builtins.provided + Builtins.impure)   // OPA's library, without the yaml.* builtins
Rego(Builtins.stdlib + Builtins.provided, pure = true)        // rejects each impure builtin when the builtins are registered
```

`Builtins.stdlib` has a pure version of each builtin that reads a provided value only for some arguments. For example,
`time.date(0)` and `time.parse_ns("RFC3339", "2026-01-15T09:00:00+02:00")` work, because UTC and a fixed offset
need no time zone data. But `time.date([0, "Europe/Paris"])` fails with the message
`time zone "Europe/Paris" needs the time zone data: add Builtins.provided`.

`Rego` takes the providers, so that a test can fix each provided value. The time zone data comes from the JVM. A
`Rego` cannot replace it, because the rules of each zone come from the JVM:

```kotlin
val rego = Rego(
    Builtins.stdlib + Builtins.provided,
    clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z")),   // the time of each query
    localZone = ZoneId.of("Europe/London"),                                     // the zone of "Local"
    runtime = Obj.of("env" to Obj.EMPTY),                                       // the value of opa.runtime
)
val result = rego.compile(modules).prepare("data.authz.late").result(input)
result.provided           // ProvidedValues(time = 2026-01-15T09:00:00Z, zoneData = "2026e")
result.calledImpureBuiltin  // false
```

The version of the time zone data is the version that the JVM gives (`ZoneRulesProvider.getVersions`), for example
`2026e`. We chose it because the JVM supplies the rules of each zone, so its version names exactly the rules that the
query used. The zone abbreviations come from the files of the host, as in Go, and this version does not cover them.

The kinds protect you from mistakes. They cannot stop a builtin that is written to break them. A pure builtin gets a
`PureBuiltinContext`: it has no time, and it can call
only pure builtins. `Builtins` rejects a pure builtin that declares a call of `time.now_ns` (`Builtin.calls`). But
nothing can stop a pure builtin that reads the clock of the JVM on purpose.

### The results are the same as OPA's

A policy must give the same decision in rego4k and in OPA. Teams test policies with `opa test`, and those tests
must prove something about production. Thus rego4k copies the behaviour of Go and OPA where it is visible to a policy:
- Arithmetic is exact for integers, and copies Go's `big.Float` for other numbers.
- `sprintf` copies Go's `fmt`. The time builtins copy Go's time layouts. The URL builtins copy Go's `net/url`.
- Error messages are OPA's, because builtins show them and the conformance tests examine them.

The conformance suite is the test of this. `./gradlew test` downloads it and runs all of its cases, with the full
library `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`. Without `Builtins.provided` and
`Builtins.impure`, a pure builtin fails where OPA's result depends on the time, the time zone data or randomness (see
[A builtin is pure, provided or impure](#a-builtin-is-pure-provided-or-impure)).

### A query result can be reproduced

#### The problem: the same question, a different answer

Six months after a decision, an auditor asks why the policy allowed Alice to read a document. You have the policy,
the input and the data of that day. You evaluate the query again, and the policy now denies her. Nothing is wrong
with the policy. The query read something that is not in the input:

```rego
token_valid if time.now_ns() < input.token.exp * 1000000000             # the clock moved on

on_call if http.send({"method": "GET", "url": "https://rota.example/today"}).body.on_call  # the rota changed

working_hours if time.clock([time.now_ns(), "Europe/London"])[0] < 18   # the time zone data changed
```

A test has the same problem. A test of `token_valid` passes today and fails next month, when the token in the test
has expired. The test did not find a fault. It only ran on a different day. If the same question can give a different
answer, a failed test tells you nothing, and the auditor cannot learn why Alice got access.

#### Some inputs can be given again, and some cannot

The time of a query is an input, like `input` itself. If the application gives the query a fixed time, `time.now_ns`
gives the same value each time, and `token_valid` above is reproducible. OPA already gives each query one time: all
calls of `time.now_ns` in a query give the same value.

`working_hours` reads the time zone data. The runtime cannot give old data again, but the query can record the version
that it read. The local zone of `"Local"` and the value of `opa.runtime` are inputs like the time: the runtime can
give them again. These are the provided values (see
[A builtin is pure, provided or impure](#a-builtin-is-pure-provided-or-impure)).

`on_call` is different. The rota server can give a different body tomorrow, and the runtime cannot give the body of
today again. A random value cannot be given again either: `uuid.rfc4122` gives a different UUID in each query.

#### The query records the provided values that it read

`Prepared.result` gives the solutions, the provided values that the query read, and whether the query called an
impure builtin. A value that the query did not read is null:

```kotlin
val result = policy.prepare("data.authz.token_valid").result(input, data)
result.provided              // ProvidedValues(time = 2026-01-15T09:00:00Z)
result.calledImpureBuiltin   // false
val again = policy.prepare("data.authz.token_valid").result(input, data, timestamp = Instant.parse("2026-01-15T09:00:00Z"))
// the same solutions, on any day
```

A test of `token_valid` gives a `Rego` with a fixed time (`clock = InstantSource.fixed(...)`), and passes on any
day. The x509 builtins also verify a certificate at that time.

#### The conclusion: what to store

To reproduce the result of a query that called no impure builtin, store these items:
- the version of the policy, for example the hash of its bundle (see `Bundle.hash`);
- the input and the data that the query got;
- the provided values that the query read: the time, the version of the time zone data, the local zone and the
  runtime;
- the version of rego4k and of its builtins, because a fix can change a result.

With these items, the auditor gets the same answer six months later. If the JVM of the auditor has other time zone
data, `Decision.reproduce` refuses, and its message names the version that the decision read. [Signed
decisions](#a-decision-can-be-signed) store these items for you, and sign them.

### A decision can be signed

A reader must be able to prove which policy gave which output for which input, and when. [`rego4k-signing-signer`](modules/signing/signer/README.md) signs the
output of a query. A signed decision holds the output, the timestamp, the provided values that the query read, the
hash of the bundle (`Bundle.hash`), the SHA-256 of the input and of the data, the query or the entrypoint, the
principal that sent the input, the version of rego4k, and whether the query called an impure builtin:

```kotlin
val key = SigningKey("decisions-2026", Key(privateKey, SignatureAlgorithm.ES256), certificateChain)
val signed = DecisionSigner(bundle, rego, key).sign(Query.Entrypoint("authz/allow"), input, data, Principal(issuer, subject))
val decision = DecisionVerifier(Trust.Authorities(authorityCertificate, SignatureAlgorithm.ES256)).verify(signed.envelope)
decision.reproduce(bundle, rego, input, data)      // evaluates the query again with the provided values of the decision
```

The input and the data are hashed in the canonical JSON form that bundle signing hashes for a structured file. A
decision uses the same keys and the same 13 algorithms as bundle signing ([`rego4k-signing-utils`](modules/signing/utils/README.md)).

We compared a JWS (as in bundle signing), a DSSE envelope, and an in-toto Statement in a DSSE envelope. We chose the
in-toto Statement in a DSSE envelope. It is the format of software attestations, so a team can verify and store
decisions with the tools that it uses for its other attestations. For example, cosign verifies a signed decision with
its public key, and checks the digest of the input. DSSE has no algorithm field to trust, and it signs the payload with
its type. The envelope names the key with `keyid`, and each signature holds the certificate chain of its key (`x5c`,
as in a JWS). Thus a verifier needs only the certificate of an authority that it trusts. It checks the chain at the
timestamp of the decision. Only the output of a query that called no impure builtin can be reproduced. A
`DecisionSigner` with `pure = true` does not sign an impure decision, and `Decision.reproduce` refuses one.
`Decision.reproduce` also refuses a decision that read another version of the time zone data. See the
READMEs of [`rego4k-signing-signer`](modules/signing/signer/README.md) and
[`rego4k-signing-verifier`](modules/signing/verifier/README.md). A system that only receives decisions
needs only [`rego4k-signing-verifier`](modules/signing/verifier/README.md).

An upstream system can also sign the input that it sends, with its own key (`InputSigner`). Then the signed decision
holds the signed input, and one verifier checks the whole chain: the upstream signed this input, and this policy gave
this output for it. See "The chain of authority" in the README of
[`rego4k-signing-verifier`](modules/signing/verifier/README.md#the-chain-of-authority).

### Documents are Values. JSON is at the edge

The engine works on `Value`s: `Null`, `Bool`, `Num` (an exact `BigDecimal`), `Str`, `Arr`, `Obj` and `SetV`.
It does not read the application's JSON. Convert the documents at the edge of the application. [`rego4k-http4k-json`](modules/http4k-json/README.md) does
this for any http4k `Json`, so the application can keep its JSON library.

[`rego4k-http4k-json`](modules/http4k-json/README.md) takes advantage of http4k, which already abstracts away the JSON implementations. Thus rego4k supports
all the JSON libraries that http4k supports (Jackson, Gson, Moshi, ...), now and in the future. We do not write the
same adapter layer again ourselves.

Rego also reads and writes JSON text inside a policy: `json.unmarshal`, `json.marshal`, JWTs, `http.send` and AWS
signatures. For this text, core has its own `JsonReader` and `JsonWriter`. They copy Go's `encoding/json`: exact
numbers, Go's error messages, Go's escapes, sorted keys, and the exact bytes that a signature covers.

We decided not to let an application put its own JSON library behind these builtins. Then the meaning of a policy
would change with the configuration of the engine. For example, `json.is_valid` could accept JSON that OPA rejects,
and Moshi would change `9007199254740993` to a `Double`. In an authorization engine, that is a security problem.
If an application needs different behaviour, it can replace one builtin by name. That change is explicit and visible.

### YAML is optional

snakeyaml has a large CVE surface, so only [`rego4k-builtins-yaml`](modules/builtins/yaml/README.md) uses it. YAML support is the `yaml.*` builtins. Other code
uses `yaml.unmarshal` if the engine has it:
- The parser reads `# METADATA` annotation blocks with it. Without it, a block is a parse error that names
  [`rego4k-builtins-yaml`](modules/builtins/yaml/README.md). The annotations do not disappear silently.
- `http.send` decodes YAML responses with it. Without it, the body is not decoded.

An application whose policies have `# METADATA` blocks, but do not read them, can parse them as comments:

```kotlin
val rego = Rego(Builtins.stdlib, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))
```

Then the engine needs no YAML. The option is explicit, because a policy that reads its annotations gives a different
result without them: `rego.metadata.rule()` gives `{}`, and `rego.metadata.chain()` gives no annotations. OPA's parser has
the same option (`ProcessAnnotation`). The annotations have no other effect in rego4k: the compiler does not use the
`schemas` of an annotation, and tree shaking keeps a block as a comment.

### `http.send` can run on an http4k `HttpHandler`

The `http.send` of `Builtins.impure` uses `java.net.http`. [`rego4k-builtins-http4k-send`](modules/builtins/http4k-send/README.md) has a replacement that sends each request
to an http4k `HttpHandler` that the application gives. Add it after `Builtins.impure`, so that it replaces the
standard builtin. It is impure, so a pure `Rego` rejects it:

```kotlin
Rego(Builtins.stdlib + Builtins.httpSend(routes("/users/{id}" bind GET to { Response(OK).body("{}") })))   // a test, in memory
Rego(Builtins.stdlib + Builtins.httpSend(ClientFilters.BearerAuth(token).then(JavaHttpClient())))         // production
```

A test then runs a policy that calls `http.send` in the same process, with no network. A production engine gives an
http4k client with its own filters, for example for authentication, time-outs and metrics. The builtin gives the same
results as OPA's `http.send`. The handler has the TLS configuration and the time-outs. See the
[README of `rego4k-builtins-http4k-send`](modules/builtins/http4k-send/README.md).

### The parser uses parser4k

The parser uses [parser4k](https://github.com/fork-handles/forkhandles/tree/trunk/parser4k) combinators, not a
parser generator such as ANTLR. The grammar is Kotlin code that we can read, debug and step through.
If parser4k does not have a feature that we need, we add the feature to parser4k and do not work around the gap.

### The file system shows the domain

A reader must see the concepts of rego4k from the names of its files and packages, before they read a line of code.
- `ast/`, `ast/term/` and `ast/exprkind/` have one file for each AST class. Each class has KDoc with Rego examples
  and the AST that each example gives.
- `parser/` has the same structure as `ast/`: the parser for an AST class is in the file with the same name.
- `compiler/` has the parts of the compiler: `compiled/` (its output), `resolution/` (names, with the same structure as the AST) and `safety/`
  (the order of the expressions in a body).
- `evaluator/` has one file for each part of the evaluator: bodies, terms, documents, rules, calls and unification.

### The code must be obviously correct

> "There are two ways of constructing a software design: One way is to make it so simple that there are
> obviously no deficiencies, and the other way is to make it so complicated that there are no obvious
> deficiencies." — C. A. R. Hoare

Much of rego4k was written by coding agents. This rule applies to them as much as to people. The build enforces part of it:
- The compiler treats all warnings as errors.
- `verification/unused-code` reads the bytecode of the whole build. It fails the build if a declaration has no use in main
  code, tests or the benchmark. The Kotlin compiler does not report such declarations.
- A refactor of the parser or the compiler must give the same results as the old code. We compare the two on
  thousands of inputs, and include inputs that fail.

Prose (KDoc, comments, Markdown, commit messages) is in Simplified Technical English. See [AGENTS.md](AGENTS.md).

## Performance

The benchmark times each conformance case that has a result, on native OPA, on OPA's WebAssembly build in GraalWasm,
and on rego4k. It interleaves the engines over the same span of time and repeats each case, for statistical confidence.
In the last full run (1135 cases, 4 passes), the geometric mean of rego4k's time was 0.27 of native OPA's time
(95% CI 0.265–0.281). Native OPA with `opa build -O=1` and `GOGC=400` was at 0.38. The WebAssembly build was at 0.33,
over the 732 cases that it supports without builtins from the host.

That run was before commit `4e0921c` (2026-11-30), which made rego4k approximately 2.5 times slower: it built the
rule index again for each evaluation. On 2026-12-02, after the fixes, three runs of `benchGate` gave a ratio of 0.23
to 0.25 for rego4k on HotSpot (rego4k 3.4 µs to 3.6 µs, native OPA 13.6 µs to 15.7 µs). Before the fixes, the ratio
was 0.67. See "Finding" in [HANDOFF.md](HANDOFF.md).

These policies are small (microseconds for each evaluation), so the fixed cost of each evaluation is the largest part
of the time. The results do not show the performance of large policies. See [verification/benchmark/README.md](verification/benchmark/README.md) for the method.

## Verification

Coding agents wrote most of the engine code of rego4k. If you doubt code that an agent wrote, we agree: do not trust
it because it passes its own tests. Trust it only as far as independent evidence shows. The oracle for each layer
below is the OPA 1.23.0 binary, or a published specification, not a test that the same agent wrote.

### The layers

1. **OPA's conformance suite.** All 2538 cases of OPA's v1 suite pass, with OPA's expected results and error codes.
   `check` runs the suite again with a tracer on each evaluation, and again with each case shaken to only its
   reachable rules and builtins. The results must not change.
2. **Cases from the OPA binary.** About 2400 more cases in 72 YAML files, in the format of OPA's suite. Each expected
   result or error comes from a run of the OPA binary, not from rego4k. They cover each fault that the other layers
   found. `check` also runs them with the RE2 engine.
3. **Differential fuzzing against the OPA binary.** The fuzzer generates programs from the types of the builtins, with
   adversarial values, and runs each program in rego4k and in OPA. It also runs each program after transformations
   that must not change its result: the same program with different line breaks, with the `with` modifiers in the
   opposite order, in the body of a rule, and with strict builtin errors. It compares the raw JSON, the solutions as
   a multiset, the error codes and the messages.
   - The fuzz gate (4500 programs, about 25000 cases) runs before each commit. It fails for a new difference, and also
     when a known difference disappears. Each of the 32 known differences has a reason: the documented regex engine of
     `Builtins.stdlib`, the exact arithmetic of rego4k, or a fault in OPA (see [Divergences from OPA](#divergences-from-opa)).
   - Each night, a run of 50000 programs uses a new seed.
   - A separate mode (`-Pmode=index`) shows which rules each engine evaluates, to compare the rule index with OPA's.
4. **Ports compared on many inputs.** When rego4k copies a Go library (for example gqlparser, jwx, `crypto/x509`,
   `encoding/json` or gojsonschema), the port is compared with the OPA binary on many inputs. For example, about 4000
   GraphQL schemas, and 193 JSON texts for `json.unmarshal`.
5. **Old against new.** A large refactor of the parser, the compiler or the evaluator must give the same results as
   the code before it, on tens of thousands of inputs, including inputs that fail. For example, the trampolined
   evaluator ran about 68000 fuzz cases on both versions, and the parser changes ran up to 192000 inputs.
6. **External tools.** OPA loads, runs and verifies the bundles that rego4k writes and signs. cosign verifies the
   decisions that [`rego4k-signing-signer`](modules/signing/signer/README.md) signs.
7. **Long and large inputs.** Tests run bodies of 20000 expressions, chains of 10000 rules, 10000 nested brackets and
   collections of 100000 elements on a 512 KB stack. A test fails if the time of size n is more than 30 times the time
   of size n / 10, so a quadratic or exponential step fails it on any machine.
8. **Mutation testing.** PIT changes the code on purpose and checks that a test finds each change. The survivors show
   the gaps in the tests.
9. **Benchmark thresholds.** rego4k must not get much slower than native OPA, measured in the same run.
10. **Static checks.** `check` fails for a warning of the compiler, a declaration that nothing uses, an unused
    import, a package with more than 7 files, and a dependency between packages that the layers do not allow
    (ArchUnit). These keep the code small enough for a person to read.

Each divergence from OPA that is on purpose is in [Divergences from OPA](#divergences-from-opa), with its reason.

### Humans design the API

Agents built the engine: the parser, the compiler, the evaluator and the ports of the builtins. Their correctness
comes from the layers above. A person designs the API that a user calls, because only a person can judge if an API is
easy for a person to use. Examples of these decisions:
- A document is a `Value`, and JSON is only at the edge.
- A module has the types `RegoFileName` and `RegoFile`, not two strings that a caller can exchange by mistake.
- Each builtin is `Builtin.Pure` or `Builtin.Impure`, and an application adds sets of builtins with `+`.
- `RevisionHashTreatment` and `MetadataBlocks` are enums, so each call shows its choice.
- Package names are plural, and the file system shows the concepts of the domain.

### When the layers run

rego4k must give the same results as OPA, and it must not get much slower without a decision. These layers run:

| Layer | Command | When |
|---|---|---|
| The unit tests, the 2538 cases of OPA's conformance suite and the cases of rego4k | `./gradlew check` | each commit (pre-commit hook), each push |
| The fuzz gate: 4500 generated programs, compared with native OPA | `./gradlew fuzzGate` | each commit (pre-commit hook), each push |
| The benchmark thresholds on every 10th case | `./gradlew benchGate` | each push |
| The benchmark thresholds on all the cases | `./gradlew benchNightly` | each night |
| The long fuzz run: 50000 programs with the date as the seed | `./gradlew fuzzNightly` | each night |
| The mutation testing of core and stdlib, against the tests and the fuzz gate | `./gradlew pitest` | each night |
| The tests and the fuzz gate against the latest release of OPA, if it is not the pinned version | the workflow `opa-latest` | each day |
| The soak run: new seeds against `opa eval` and `opa run --server`, and PIT on every package of the library | `./gradlew soak -Phours=48` | by hand, on a machine with no other work |

### Benchmark thresholds

The thresholds in [verification/benchmark/thresholds.txt](verification/benchmark/thresholds.txt) give the maximum
ratio of the time of rego4k to the time of native OPA, for all the cases and for each group of categories, for
example `strings` or `crypto`. The two engines run interleaved on the same machine, so the ratio changes much less
than the times when the machine is slower. The margins find large changes only: on a machine with a low load,
`benchGate` fails if rego4k becomes approximately 1.6 times slower. See "Thresholds" in
[verification/benchmark/README.md](verification/benchmark/README.md).

### Mutation testing

`./gradlew pitest` runs [PIT](https://pitest.org) on the main code of [`rego4k-core`](modules/core/README.md) and [`rego4k-builtins-stdlib-pure`](modules/builtins/stdlib-pure/README.md).
PIT makes small changes (mutants) to the bytecode, for example a changed operator or a removed call. Then it runs the
tests against each mutant. A mutant that no test finds (a survivor) shows a gap in the tests. The report is in
`verification/mutation/build/reports/pitest/`. `-Pmutate=rego4k.values.*` mutates only the classes of one package.
`check` does not run PIT, because it is slow.

All the classes take too long for one night. `rego4k.values` has 322 mutants and 2% of the bytecode, and PIT took
2 h 27 min for it with 2 threads. Thus `-Pshard=k/50` divides the classes, sorted by name, into 50 shards with about the
same size of bytecode. Each night mutates one shard, by the day of the year. Thus the nightly build mutates all the
classes in 50 nights.

The first run, on `rego4k.values`, killed 292 of the 322 mutants (91%). These are the scores of the runs of
2026-12-03 (PIT counts a mutant that it stops at the time limit as killed), and the scores after the tests of the gaps:

| package | mutants | killed | killed after the new tests |
|---|---|---|---|
| `rego4k.values` | 322 | 303 (94%) | 305 (95%) |
| `rego4k.caches` | 61 | 51 (84%) | 55 (90%) |
| `rego4k.builtins.contexts` | 16 | 8 (50%) | 13 (81%) |

All the mutants that stay are equivalent: the change does not change the behaviour. Most of them remove a null check
of the Kotlin compiler on a value that is never null. `HANDOFF.md` gives the reason for each mutant.

PIT runs these layers against each mutant:
- the tests of core, stdlib and impure. The tests of [`rego4k-builtins-stdlib-impure`](modules/builtins/stdlib-impure/README.md) have the conformance suite and the cases
  of rego4k, because only that module has the full library,
- the fuzz gate, as the JUnit test `FuzzGateTest` in `verification/mutation`.

PIT runs the tests that cover a mutant from the fastest to the slowest, and it stops at the first test that fails.
The fuzz gate takes about 30 s, so it runs only for the mutants that the faster tests do not find. A JUnit test is
the simplest way to add this layer: PIT gives it this order with no plugin. The module `verification/mutation` holds
the test, so that `check` does not need the opa binary.

PIT does not run the benchmark against a mutant, for these reasons:
- PIT changes a class only in its own JVM. The benchmark runs rego4k in a separate JVM, interleaved with native OPA.
- A benchmark of one mutant takes minutes, and core and stdlib have thousands of mutants.
- PIT stops a mutant that makes a test much slower. The mutant gets `TIMED_OUT`, and PIT counts it as found. The time
  limit of a test is 1.25 times its normal time, plus 4 s.

Thus a mutant that makes rego4k slower but not wrong, and that stays in this time limit, is not found. `benchNightly`
finds such a change when somebody commits it.

PIT has no support for Kotlin of its own. The Kotlin plugin of Arcmutate needs a paid licence, so the build uses plain
PIT. PIT removes some mutants in the code that the Kotlin compiler generates, but not all. Thus some survivors are in
generated code, for example in the `equals` of a data class.


### The GitHub Actions build

[.github/workflows/build.yml](.github/workflows/build.yml) runs for each push and pull request. It has three jobs that
run in parallel, each on its own runner: `check`, `fuzz-gate` and `benchmark` (`benchPrepare`, then `benchGate`).
Thus the benchmark does not share its runner with the other jobs.
[.github/workflows/nightly.yml](.github/workflows/nightly.yml) runs each night at 02:00 UTC, and when you start it
("Run workflow"). Its jobs are `benchmark` (`benchNightly`), `fuzz` (`fuzzNightly`) and `mutation` (`pitest`). A new difference in the long
fuzz run does not fail the job. Examine its report.
[.github/workflows/opa-latest.yml](.github/workflows/opa-latest.yml) runs each day the checks against the latest
release of OPA. See [The latest release of OPA](#the-latest-release-of-opa).
[.github/workflows/demo.yml](.github/workflows/demo.yml) deploys the demo to Heroku on each push to `main`. Its
comments give the secret and the variable that it needs.

The jobs get the tools with `./gradlew fetchBenchTools` (pinned versions, with checksums). They keep the Gradle caches
and `.bench-tools` between runs.

To see the results, do these steps:
1. Open the "Actions" tab of the repository on GitHub, and select the workflow `build`, `nightly` or `opa-latest`.
2. Select a run. The page shows each job with a mark for success or failure.
3. Select a job to see its log. The log of `benchGate` and `benchNightly` has the table of the ratios and the maximums.
4. Download the files from the "Artifacts" part at the bottom of the page of the run:
   - `benchmark`: `report.html` and the results of the benchmark.
   - `fuzz-nightly`: the report of the long fuzz run, with one YAML file for each group of differences.
   - `mutation-report`: the report of PIT. Open `index.html`.
   - `conformance-report`: the result of each conformance case. The `check` job keeps it only if it fails.
   - `opa-latest`: the summary and the reports of the checks against the latest release of OPA.

### The latest release of OPA

The build uses the pinned version of OPA (`opaVersion` in `gradle.properties`). A new release of OPA can add cases to
the conformance suite, change a builtin or add a builtin. [.github/workflows/opa-latest.yml](.github/workflows/opa-latest.yml)
runs each day at 04:00 UTC, and when you start it. It does not change the pinned version. It has two jobs:
1. `latest` gets the tag of the latest release from the GitHub API. If the tag is the pinned version, the job summary
   says so, and the workflow passes.
2. `compatibility` runs only if the latest release is not the pinned version. It does these steps:
   1. `fetchOpa -PopaVersion=<tag>` downloads the opa binary of the release, and examines its published checksum.
      `OPA_BIN` is this binary in all the later steps.
   2. `tests`: `./gradlew test -PopaVersion=<tag>` runs the conformance suite of the release, and all the other tests.
      These tests also compare rego4k with the new binary, for example `OpaContractTest` (`opa run --server`),
      the contract tests of `verification/capabilities`, `OpaFormatTest` (`opa fmt`), `ParseModuleMessagesTest`, `BuiltinDescriptionsTest` (`opa capabilities`) and
      `HttpSendOpaTest`.
   3. `fuzz-gate`: the fuzz gate with the new binary. It compares the differences with `known-differences.txt` of
      the pinned version. A known difference does not fail it. A new difference, a changed difference and a
      difference that is gone fail it.
   4. `fuzz`: `fuzzNightly`, with the date as the seed. A difference does not fail it.
   5. `report`: [.github/scripts/opa-latest-report.py](.github/scripts/opa-latest-report.py) writes the job summary.
      The summary lists the failed conformance cases (new, changed and unchanged cases), the other failed tests, the
      output of the fuzz gate and the groups of the fuzz run. The step fails if one of the steps 2 to 4 failed.

Thus the workflow fails each day until somebody updates rego4k to the new release. The artifact `opa-latest` holds
the summary, the conformance report, the JUnit results, the output of the fuzz gate and the report of the fuzz run.

To run the same checks locally against a release, do these steps:
1. Download the binary of the release into a directory of your own, and examine its checksum.
2. Set `OPA_BIN` to the binary.
3. Run `./gradlew test fuzzGate -PopaVersion=<tag> --continue`.

### Update the pinned version of OPA

When the workflow `opa-latest` fails for a new release, do these steps:
1. Set `opaVersion` in `gradle.properties` to the tag of the release.
2. Set `OPA_VERSION` in `.devcontainer/Dockerfile` to the same tag. Then build the devcontainer again.
3. Run `./gradlew fetchOpa`, or set `OPA_BIN` to the new binary. The repository has no checksum of the opa binary
   to change: `fetchOpa` and the Dockerfile examine the checksum that OPA publishes with each release. The cache key
   of `.bench-tools` holds `gradle.properties`, so the GitHub Actions build gets the new binary.
4. Run `./gradlew check`. Correct rego4k for each conformance case and each test that fails.
5. Run `./gradlew fuzzGate`. Examine each new, changed and gone difference. Correct rego4k, or document the
   difference in [Divergences from OPA](#divergences-from-opa). Then run `./gradlew fuzzGate -Pupdate`.
6. Run `./gradlew benchGate`. A new release of OPA can be faster or slower.
7. Change the version in the text of `README.md` and `HANDOFF.md`, for example "2538 cases (OPA v1.23.0)".
8. Add a note about the update to the status in `HANDOFF.md`: the version, and what changed for rego4k.

## Build

```sh
./gradlew check       # the tests (with the conformance suite), the warnings, and the unused-code check
./gradlew bench       # the benchmark; then build/bench/report.html
./gradlew benchGate   # the benchmark thresholds on every 10th case (about 6 minutes)
./gradlew pitest      # the mutation testing (slow); -Pmutate=rego4k.values.* for one package
```

The build needs JDK 21. `settings.gradle.kts` finds the modules: each directory with a `build.gradle.kts` is a module.
The convention plugins in `gradle/plugins` hold all the configuration that two or more modules share. Thus most
module build files hold only dependencies. Configuration that only one module needs is in the build file of that module.

### `just`

The `justfile` at the root holds the commands that we use most. Install [`just`](https://github.com/casey/just), for
example with `brew install just`, and run `just` to see the list. Each recipe runs `./gradlew` and needs only JDK 21.

```sh
just demo              # the demo server with 5 policies and their examples: http://localhost:8181
just demo-image        # the image of the demo for Heroku, with Jib
just demo-debugger     # the debugger with its example policy, in your browser
just server ./bundle   # the default server on a bundle, without signed decisions
just lsp               # install the language server, and print the path of its start script
just cli               # build rego4k's command line, and print the path of its start script
just test-rego ./policies  # the Rego tests of the policies, as `opa test ./policies` runs them
just check             # ./gradlew check
just fuzz              # the fuzz gate; it downloads opa if .bench-tools has none
just bench             # the benchmark
```

## Publishing

Nothing publishes today. The build can make the Maven artifacts, but it has no repository to upload them to.

Each module in `modules` has the coordinates `dev.rego4k:rego4k-<module>:<version>`. The demo (`demo/`) is an
application, not a library, so it is not published. `gradle.properties` holds
the group (`group`) and the version (`version`). The group is the domain `rego4k.dev`, in reverse
order. A module publishes its jar, a sources jar, an empty Javadoc jar, a POM
and the Gradle module metadata. Maven Central accepts an empty Javadoc jar. The BOM
[`rego4k-bom`](modules/bom/README.md) names each module. The convention plugin `published` makes the publications.

To make the artifacts in a local Maven repository, run this command:

```sh
./gradlew publishToMavenLocal -Dmaven.repo.local=/path/to/repository
```

The build signs the publications only if the Gradle property `signingInMemoryKey` is set. The value is an
ASCII-armored PGP secret key. `signingInMemoryKeyPassword` is the password of the key. A CI job gives them as the
environment variables `ORG_GRADLE_PROJECT_signingInMemoryKey` and `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword`.
Without a key, the build does not sign.

Use the Central Portal (`central.sonatype.com`). Do not use OSSRH: Sonatype stopped OSSRH on 30 June 2025, and the
Central Portal replaced it. To publish to Maven Central, do these steps:
1. Sign in to the Central Portal and add the namespace `dev.rego4k`. The Portal gives a verification key. Add it as a
   DNS TXT record of the domain `rego4k.dev`, so that the Portal can verify the namespace. Then remove the record.
2. Make a user token in the Portal. Keep its user name and its password as secrets of the CI.
3. Make a PGP key. Send its public key to `keys.openpgp.org`, because Maven Central verifies the signatures with it.
   Keep the secret key and its password as the secrets `ORG_GRADLE_PROJECT_signingInMemoryKey` and
   `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword`.
4. Add an upload to the Central Portal to the plugin `published`, for example with the Gradle plugin
   `com.gradleup.nmcp`. Give it the user token.
5. Set `version` to a release version, without `-SNAPSHOT`. Then run the upload, and publish the deployment in the Portal.

## Licence

rego4k is under the Apache License, Version 2.0. See [`LICENSE`](LICENSE).

## Gaps

These features of OPA are not in rego4k, on purpose.

### Delta bundles

In OPA, a delta bundle is not a complete bundle: it is a set of changes to the data of a bundle that a running OPA
already has. A bundle server sends delta bundles to OPA when the data changes often, so that OPA does not download the
whole bundle again. rego4k is a library, not a server: it has no bundle service and no store of activated bundles. An
application that uses rego4k loads a complete bundle, and it can change its data before the evaluation. Thus delta
bundles have no use in rego4k.

### v0 Rego

rego4k reads only Rego v1. A bundle with `rego_version: 0` causes a `BundleException`.

### Deprecated builtins

rego4k does not have the builtins that OPA marks as deprecated: `any`, `all`, `cast_array`, `cast_boolean`,
`cast_null`, `cast_object`, `cast_set`, `cast_string`, `set_diff`, `re_match` and `net.cidr_overlap`. Use their
replacements, for example `true in xs` for `any(xs)`, `a - b` for `set_diff` and `regex.match` for `re_match`.

## Divergences from OPA

In these cases, rego4k gives a different result from OPA, on purpose.

### Precision of numbers

OPA computes `round`, `floor`, `ceil` and `abs` of a number outside the int32 range, and some divisions of large
numbers, with a Go `big.Float` (`arithmetic.go`). `SetString` gives this `big.Float` a mantissa of 64 bits, so OPA loses
precision. rego4k computes these numbers exactly:

```rego
round(12345678901234567890123)  # OPA: 12345678901234567889920          rego4k: 12345678901234567890123
floor(1e30 + 0.5)               # OPA: 1000000000000000000024696061952  rego4k: 10 to the power 30
ceil(1e28)                      # OPA: 9999999999999999999731564544     rego4k: 10 to the power 28
ceil(1e400)                     # OPA: 10000000000000000000281880683947... (401 digits)
                                # rego4k: exactly 10 to the power 400
```

The two results differ only for a number that a mantissa of 64 bits cannot hold. Such a number has more than 19
significant digits, or an exponent of 28 or more.

### Regex with `java.util.regex`

OPA uses Go's RE2 engine. `Builtins.stdlib` uses `java.util.regex`, because it has no dependencies. Its syntax, its
semantics and its running time are different from RE2:

```rego
regex.is_valid("(?=a)")          # OPA: false  java.util.regex: true (a look-ahead)
regex.match("[[:alpha:]]", "b")  # OPA: true   java.util.regex: false (it reads the characters : a l p h)
regex.match("a$", "a\n")         # OPA: false  java.util.regex: true ($ also matches before a final \n)
regex.match("^(.*a){12}$", x)    # x of 53 characters: OPA takes 10 ms, java.util.regex does not end in 60 s
```

For OPA's behaviour, use [`rego4k-builtins-re2`](modules/builtins/re2/README.md): `Rego(Builtins.stdlib + Builtins.re2)`. See its
[README](modules/builtins/re2/README.md).

### A rule and base data at the same path

OPA rejects this at compile time. rego4k gets the data only when it evaluates a query, so it does not reject it. The
base data wins:

```rego
package p

x := 1   # with the data {"p": {"x": 5}}: OPA gives a compile error, rego4k gives data.p.x == 5
```

If you want OPA's behaviour, do not give base data and rules at the same path.

### The depth of nesting of JSON and YAML

OPA gives an error for JSON or YAML with more than 10000 levels of nesting (`exceeded max depth`). rego4k has no limit
on the depth. It reads, compares and writes values without recursion, so a deep value does not overflow the stack.

### ML-DSA signatures in a certificate chain

`crypto.x509.parse_and_verify_certificates` and `crypto.x509.parse_and_verify_certificates_with_options` use a port
of Go's `Certificate.Verify`. The JDK does the RSA and Ed25519 signature math. Java 21 has no ML-DSA, so rego4k does not
accept a certificate that an ML-DSA key signed. OPA accepts it.

### The order of a set term

When OPA first reads a set that a set term with non-constant items makes, it iterates the items in the order of the
compiled terms. A cached read of the same rule, and every other set, iterates in the order of values. rego4k always
iterates a set in the order of values. The solutions are the same. Only the order of errors can differ, for example
which of two operand errors comes first in strict mode. To copy OPA, a set value would need a second order that each
cache and builtin removes.

### `opa test`

`rego4k test` and `TestRunner` give the outcomes and the text of `opa test`, with some differences: the order of the
tests, no traceback after an error, and no time limit. The [README of `rego4k-testing-core`](modules/testing/core/README.md#differences-from-opa-test)
lists them, with the flags that are not supported, for example `--coverage` and `--bench`.

### The conflict errors

OPA 1.23.0 lists the conflicting values of a conflict, with the location of each rule:

```text
eval_conflict_error: rule data.p.x produced conflicting values:
  1 at policy.rego:3
  2 at policy.rego:4
```

rego4k gives the first line, without the `:` and the list. The conformance suite compares only the start of the message.

### The trace and the explanations

The tracer gives the events of OPA's trace, and `Explanation` gives OPA's text of `opa eval --explain` (see
[`rego4k-core`](modules/core/README.md)). `OpaExplanationTest` compares the forms `full`, `notes` and `fails` with OPA
on its own policies, and the form `full` on each case of OPA's conformance suite. In 2045 of the 2193 cases without an
expected error, the text is the same. `explanations/differences.txt` lists the other cases. These are the differences.

#### The numbers of the vars of the compiler

OPA's compiler gives each var that it makes the name `__localN__`, or `__localqN__` in a query. rego4k's compiler
gives other numbers, and the vars of the traced evaluation have numbers from 1000000. The comparison renames the vars
in the order of their first use.

```rego
count(input.xs) > 1   # OPA: __local0__ = input.xs; count(__local0__, __local1__); gt(__local1__, 1)
                      # rego4k: __local1000000__ = input.xs; count(__local1000000__, __local3__); gt(__local3__, 1)
```

#### Template strings

OPA's compiler makes a template string a call of `internal.template_string`, with a set comprehension for each
placeholder. rego4k evaluates the template string as one term, so its trace has fewer steps.

```rego
x := $"{input.a} {input.b}"   # OPA: Eval internal.template_string([__localq0__, " ", __localq2__], __localq4__)
                              # rego4k: Eval __localq0__ = $"{{...}} {{...}}"
```

#### A collection with calls in the head of a rule

OPA keeps the collection in the head, and evaluates only the calls in the body. rego4k evaluates the collection in an
expression of its own, so its trace has one more `Eval` and `Redo`.

```rego
p := [count(a), count(b)] if { a := "x"; b := "yz" }   # rego4k: Eval __local4__ = [__local2__, __local3__]
```

#### `not` with calls, and `rego.metadata`

For `not` with calls in its expression, OPA's compiler makes a body of `not` with the calls in it. rego4k keeps the
expression. OPA gives the value of `rego.metadata.chain()` and `rego.metadata.rule()` in an expression of its own,
and rego4k puts the value in the expression of the call.

```rego
not plus(input.x, input.y) = input.z   # OPA: Eval not {__local0__ = input.x; __local1__ = input.y; ...}
```

#### `with` that replaces a builtin or a function with a rule

rego4k evaluates the rule when it applies the `with`. OPA evaluates the rule when the expression calls the builtin.
Thus the steps of the rule come at another place.

```rego
p if q with time.now_ns as f   # rego4k: the steps of f before q. OPA: the steps of f in q.
```

#### Rules at constant keys of a ref head

For a ref with a key into rules at constant keys, OPA looks up the rules of each key, and its `Index` has the key.
rego4k looks up all the rules of the ref one time.

```rego
q[1] := 1
q[2] := 1
p := count([x | q[x]])   # OPA: Index data.test.q[1] (matched 1 rule)   rego4k: Index data.test.q (matched 2 rules)
```

#### Unifications in the `debug` explanation

OPA gives a `Unify` event at each step of its unification, also for the keys and the values of a ref with vars. rego4k
gives a `Unify` event for each unification of an expression (`=` and `:=`), and for the args of a function. Thus the
`debug` explanation of rego4k has fewer lines. The other forms have no `Unify` events.

```rego
x := input.xs[i]   # OPA: Unify x = input.xs[i], Unify 0 = i, Unify 1 = x, ...   rego4k: Unify x = input.xs[i]
```

#### An error stops the trace

With `strict-builtin-errors`, OPA keeps an error of a builtin and continues the evaluation as if the call were
undefined. At the end, it gives the first error. rego4k stops at the error, so its trace ends there. After any error,
`opa eval` evaluates the query a second time, and its explanation has the steps of both evaluations. The REST API
gives no explanation with an error, as OPA's.

```rego
p if 1 / 0 == 1   # strict: OPA: Fail div(1, 0, __local0__), then more steps   rego4k: the trace ends at the call
```

#### The JSON form of an explanation

Without `pretty`, the REST API gives the events as JSON objects with the AST of each node. The node of a rule has the
ref of the rule from `data`, and the `index` of each expression is 0. OPA gives the ref in the package and the index in
the body. The names of the vars in a node are the names of the trace, not the names of OPA's compiler.

```rego
allow if input.user == "alice"   # OPA: {"head": {"name": "allow", "ref": [allow], ...}}   rego4k: the ref data.app.allow
```

### Faults in OPA

rego4k does not copy these faults of OPA 1.23.0:

#### A `with` changes the source of another `with`

A `with` on a part of a document that another `with` replaces changes the source of the replacement, and the change
stays after the `with`. In rego4k, a `with` changes only its target.

```rego
x with data.d as data.p.base with data.d.a as {}   # OPA also changes data.p.base
t := 1 with input as data.d with input.a as 2      # after this query expression, data.d has the key a in OPA
```

#### A ref in a `with` value stays a ref

In some places, OPA does not evaluate a ref in a `with` value, and the value holds the ref. rego4k evaluates the ref.

```rego
every v in [1] { v; x := data.d with data.d.a as data.p.r; print(x) }   # OPA prints {"a": data.p.r}
```

If a builtin gets such a value, its result or its error is not correct. For example, `io.jwt.encode_sign` gives
"illegal value: data.p.base" in a comprehension in a `with` value, and a rule error in `data.p.r` does not stop the
query. If OPA gives `eval_internal_error`, the fuzzer counts the case as unsupported. In other cases, the fuzzer finds
a difference, for example the fuzz cases `g13-888` and `g15-5701`.

#### A set term with equal items

A set term with two items that become equal gives each item when OPA iterates over it, but `count` gives 1. In rego4k,
a set has no duplicates.

```rego
x = "p"; some y in {x, "p"}   # OPA: 2 solutions   rego4k: 1 solution
```

#### A var that an object key of its own pattern binds

If OPA reads a var that an object key of its own pattern binds, OPA crashes. rego4k gives no solution for that
expression, as OPA does, and it does not crash later.

```rego
v = {v: 1}   # no solution in both engines; a later read of v crashes OPA
```

#### An object term with equal keys

An object term with two keys that become equal has one key and two values in OPA. In rego4k, the later key wins.

```rego
x = "a"
o := {"a": 1, x: 2}   # both engines: o == {"a": 2} and count(o) == 1
o.a                   # OPA: 1   rego4k: 2
some v in o           # OPA: 1, two times   rego4k: 2, one time
```

#### `print` and a comprehension in a `with` value

If an expression calls `print` and has a `with` value with a comprehension, a local var of the comprehension gets the
argument of `print` in the result of the query. rego4k gives no binding.

```rego
print("p") with input.a as [x | y := 1]   # OPA gives the binding y = ["p"]
```

#### `print` in the domain of `every` in a query

OPA's query compiler does not rewrite a `print` call in the domain of `every`. Its `rewritePrintCalls` does not walk
into the domain of an `every`, and only the rule compiler walks each nested body again (`WalkBodies`). The same body in
a rule has no error. rego4k gives the result of the rule.

```rego
every m in [1 | print(input.x, 0)] { m }   # OPA: "print: arity mismatch"
every m in [1 | print(1)] { m }            # OPA: eval_internal_error
```

#### `every` in the domain of `every` in a query

OPA's query compiler does not rewrite the vars of an `every` in a comprehension in the domain of another `every`. Then
the result of the query has bindings of these vars, with the values of other terms of the query. rego4k gives no
binding.

```rego
every k in [1, 2] { k > 0 }; every e in [true | every i in [3] { i > 0 }] { e }   # OPA gives the binding i = [true]
```

#### Outputs of a call that `every` gets

OPA's safety check keeps the outputs of a call that it cannot order yet in a buffer, and gives them to an `every` that
it examines next (`outputVarsForExpr`). Thus a var can become safe without an expression that binds it. rego4k gives
"var _ is unsafe", as OPA does without the `every`.

```rego
y[s] < sprintf(s, ["a"]); every z in ["p"] { y; z }; y = {"a": "a"}   # OPA accepts it, then eval_internal_error
```

#### `every` before the last call of a body

The same buffer of `outputVarsForExpr` can also make OPA reject a safe body. If a call with an output argument is the
last expression, and an `every` before it reads that var, the buffer still holds the var. OPA reads it as an output of
the `every` ("closure-self"), so it never adds the `every`. rego4k accepts the body, as OPA does if another expression
follows the call.

```rego
every y in [1] { x == y }; abs(1, x)         # OPA: "var x is unsafe"   rego4k: x == 1
every y in [1] { x == y }; abs(1, x); true   # both engines: x == 1
```

#### An unsafe var with a closure

OPA's safety check does not find an unsafe var of an expression with a closure that reads a var of the body. rego4k
gives "var unbound is unsafe".

```rego
q contains x if { x = 1; {"a" | x} > unbound }   # OPA accepts it, then eval_internal_error
```

### Faults in OPA that rego4k copies

rego4k copies a fault of OPA when the fault is deterministic and simple to copy, so that a policy gives the same
result in both engines.

#### `not` and `with` on a call of `rego.metadata.*`

Before it evaluates a body, OPA replaces each call of `rego.metadata.rule()` and `rego.metadata.chain()` with its
value. It then drops the `not` and the `with` modifiers of that expression. rego4k gives the same results.

```rego
not rego.metadata.rule()                             # true, although rego.metadata.rule() always has a value
rego.metadata.rule() with rego.metadata.chain as 1   # the with has no effect
```

A policy has no reason to write `not rego.metadata.rule()`. With no `# METADATA` block, the value is `{}`, not
undefined. In both engines, `not rego.metadata.rule()` is true also for a rule that has a block. To find a rule with no
block, write this:

```rego
rego.metadata.rule() == {}
```

## Ideas to specify

These ideas are not designed yet. They are not part of the current work. The next step for each is a specification.

### Lazy input and data, with a record of the reads

Define an `InputSource<T>`, similar to a JSON converter of Kondor: a property of the source names a property of the
input, and the source reads the value from a Kotlin object only when the policy reads it. An `InputSource` is a special
kind of `Value`. rego4k records each path into an `InputSource` that an evaluation actually reads. The record is the
base for a dirty check of a decision, as in a signals library such as alien-signals: a decision must be evaluated again
only when a value that the policy actually read changes, not when any value in the scope of the input changes.
Questions to answer first: how the record works with the rule cache, `with`, the rule index and builtins that read a
whole value (for example `json.marshal` or `walk`), and how the record works with data as well as input.

### The language server over a WebSocket, for an editor in the browser

The language server runs only on the standard input and output now, because a desktop editor starts it as a process.
An editor in the browser, for example Monaco, cannot start a process. It connects to a language server over a
WebSocket, and lsp4j has a module for this. A WebSocket route in the server would give the debugger's editor
completion, go-to-definition and diagnostics, with the same server as VS Code or IntelliJ. Questions to answer first:
whether the server module or the debugger owns the route, how the server limits the number of sessions and their
memory, how a session sees the files of a bundle, and whether the editor in the debugger stays a plain text area.
