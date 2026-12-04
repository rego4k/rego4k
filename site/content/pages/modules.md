# Modules

rego4k is a group of modules. Each module is a Maven artifact in the group `dev.rego4k`, and the BOM
`rego4k-bom` gives each module the same version. Choose the modules with the dependencies of your application. Each
module has a README in the repository that explains its bounded context.

| Module | Artifact | Contents |
|---|---|---|
| [`modules/core`](modules/core/README.md) | `rego4k-core` | Values, the AST, the parser, the compiler, the evaluator and `Rego`. It has no builtins, and its only dependency is parser4k. |
| [`modules/builtins/stdlib`](modules/builtins/stdlib/README.md) | `rego4k-builtins-stdlib` | All the builtins of OPA's library that rego4k has: `Builtins.stdlib.all(regex)`. It depends on the modules of the pure, provided, impure and `yaml.*` builtins. |
| [`modules/builtins/stdlib-pure`](modules/builtins/stdlib-pure/README.md) | `rego4k-builtins-stdlib-pure` | The pure builtins of OPA's standard library: `Builtins.stdlib.pure(regex)`, with the regex engine that you give. No dependencies except core. |
| [`modules/builtins/stdlib-provided`](modules/builtins/stdlib-provided/README.md) | `rego4k-builtins-stdlib-provided` | The provided builtins of OPA's standard library: `Builtins.stdlib.provided`. `time.now_ns`, the `time.*` builtins with the time zone data, the expiry checks of JWTs and x509 certificates, and `opa.runtime`. |
| [`modules/builtins/stdlib-impure`](modules/builtins/stdlib-impure/README.md) | `rego4k-builtins-stdlib-impure` | The impure builtins of OPA's standard library: `Builtins.stdlib.impure`. `http.send`, `net.lookup_ip_addr`, `rand.intn`, `uuid.rfc4122` and the `ES*` and `PS*` signatures of a JWT. |
| [`modules/builtins/yaml`](modules/builtins/yaml/README.md) | `rego4k-builtins-yaml` | The `yaml.*` builtins: `Builtins.yaml`. The only module that uses snakeyaml. |
| [`modules/builtins/re2`](modules/builtins/re2/README.md) | `rego4k-builtins-re2` | `Re2Engine`: the regex engine of OPA (RE2, with re2j), for `Builtins.stdlib.pure(Re2Engine)`. The only module that uses re2j. |
| [`modules/builtins/http4k-send`](modules/builtins/http4k-send/README.md) | `rego4k-builtins-http4k-send` | `Builtins.httpSend(handler)`: `http.send` on an http4k `HttpHandler`, with the results of OPA. |
| [`modules/http4k-json`](modules/http4k-json/README.md) | `rego4k-http4k-json` | Conversion between the nodes of an http4k `Json` (Moshi, Kondor, Gson, ...) and Values. |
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
| [`modules/cli/opa`](modules/cli/opa/README.md) | `rego4k-cli-opa` | The commands of `opa` with rego4k: `eval`, `check`, `fmt`, `parse`, `test` and `build`, with OPA's flags, output and exit codes. A test runs 216 command lines through `opa` and `rego4k`, and compares them. |
| [`modules/cli/decision-signing`](modules/cli/decision-signing/README.md) | `rego4k-cli-decision-signing` | The commands of signed decisions: `sign-decision`, `verify-decision`, `reproduce-decision` and `sign-input`. |
| [`modules/cli/shaking`](modules/cli/shaking/README.md) | `rego4k-cli-shaking` | `rego4k shake`: the tree shaking of a bundle for its entrypoints, its dry run, and with `--wasm`, the build of its wasm modules by `opa build -t wasm`. |
| [`modules/cli/server`](modules/cli/server/README.md) | `rego4k-cli-server` | `rego4k run --server`: the decision server, with the flags of `opa run --server` that it can honour, and flags for the debugger, tree shaking, the docs and signed decisions. A test compares its Data API with `opa run --server`. |
| [`modules/cli/full`](modules/cli/full/README.md) | `rego4k-cli-full` | `rego4k` (`just cli`): the commands of each module in `modules/cli`, with OPA's builtins, in one runnable jar. |
| [`modules/formatter`](modules/formatter/README.md) | `rego4k-formatter` | A formatter for Rego v1 modules. Its output is the output of `opa fmt` of OPA 1.23.0, byte for byte. |
| [`modules/server/lsp`](modules/server/lsp/README.md) | `rego4k-server-lsp` | A language server for Rego (LSP, with lsp4j): the diagnostics of the parser and the compiler, go to definition, references, hover, the outline and formatting. |
| [`modules/server/debugger`](modules/server/debugger/README.md) | `rego4k-server-debugger` | A policy debugger in the browser: it steps through the Rego while the evaluator evaluates it, and shows the bindings, the part of the input that each step reads, and the output document as the rules make it. `./gradlew :server-debugger:run`. It can also run on the decision server, below a path such as `/debugger`, behind its authentication filter, with the bundles of the server. |
| [`modules/server/signing`](modules/server/signing/README.md) | `rego4k-server-signing` | The signed decisions of the decision server, with a key and its certificate chain. Each signed decision names the principal that the authentication filter of the application gives. |
| [`modules/server/shaking`](modules/server/shaking/README.md) | `rego4k-server-shaking` | The dry run of tree shaking for the bundles of the decision server: for a bundle and its entrypoints, the lines that tree shaking keeps, deletes and adds in each file, as JSON (`/v1/shaking`) and as a page in the browser below `/shaking`, with the explorer and the code view of the debugger. |
| [`modules/bom`](modules/bom/README.md) | `rego4k-bom` | A Maven BOM that names the same version for each module in `modules`. The build makes the list from the modules. |
| [`verification/benchmark`](verification/benchmark/README.md) | | The benchmark against native OPA and OPA's WebAssembly build. |
| [`verification/fuzz`](verification/fuzz/README.md) | | Differential testing against native OPA, with generated and mutated cases (`./gradlew fuzz`). |
| [`verification/capabilities`](verification/capabilities/README.md) | | The contract tests of the capabilities of OPA: one suite of cases for each capability, against each engine. |
| [`verification/mutation`](verification/mutation/README.md) | | Mutation testing with PIT (`./gradlew pitest`), to find the gaps in the tests. |
| [`verification/soak`](verification/soak/README.md) | | The long run of fuzzing and mutation testing on one machine (`./gradlew soak -Phours=48`). |
| [`verification/unused-code`](verification/unused-code/README.md) | | The check that fails the build if a declaration has no use. |
