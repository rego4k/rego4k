# Modules

Each module of rego4k is a Maven artifact in the group `dev.rego4k`, and the BOM `rego4k-bom` gives each module the
same version.

## The BOM

### `rego4k-bom`

`rego4k-bom` is a **Maven BOM** (a bill of materials). It names the same version for each module in `modules`.
Import it, and then declare the rego4k modules **without a version**.

- **Maven**: `dev.rego4k:rego4k-bom`
- **Depends on**: each module on this page, as a version constraint.
- **Needs**: no module at run time. It only sets versions. **Leave out**: each module that you do not declare.
- **README**: [modules/bom/README.md](modules/bom/README.md)
- **Used in**: [Publishing](/project/#publishing)

## Core

### `rego4k-core`

`rego4k-core` is the **Rego engine**. It parses, compiles and evaluates Rego (v1 syntax) in the JVM. It has **no
builtins** of its own.

- **Maven**: `dev.rego4k:rego4k-core`
- **Depends on**: parser4k (`dev.forkhandles:parser4k`).
- **Needs**: only parser4k. **Leave out**: all the builtins modules. Then an engine has only the builtins that you give
  it, and `Builtins.NONE` is empty.
- **README**: [modules/core/README.md](modules/core/README.md)
- **Used in**: [Rego and its parts](/docs/engine/), [Use rego4k in an existing application](/guides/library/)

### `rego4k-http4k-json`

`rego4k-http4k-json` converts between the nodes of an **[http4k](https://www.http4k.org) `Json`** and the `Value`s of `rego4k-core`. It works
with each JSON library that http4k supports, for example Moshi, Kondor, Gson and Jackson.

- **Maven**: `dev.rego4k:rego4k-http4k-json`
- **Depends on**: [`rego4k-core`](#rego4k-core), `org.http4k:http4k-format-core`.
- **Needs**: `rego4k-core` and a JSON library of http4k that you add. **Leave out**: the builtins modules.
- **README**: [modules/http4k-json/README.md](modules/http4k-json/README.md)
- **Used in**: [From JSON](/docs/values/#from-json), [Convert the input](/guides/library/#convert-the-input)

### `rego4k-formatter`

`rego4k-formatter` **formats Rego v1 modules**. Its output is the output of `opa fmt` of [OPA](https://www.openpolicyagent.org) 1.23.0, byte for byte.
It is a port of OPA's `v1/format/format.go`.

- **Maven**: `dev.rego4k:rego4k-formatter`
- **Depends on**: [`rego4k-core`](#rego4k-core).
- **Needs**: `rego4k-core`. **Leave out**: the builtins modules and an `opa` binary.
- **README**: [modules/formatter/README.md](modules/formatter/README.md)

## Builtins

### `rego4k-builtins-stdlib`

`rego4k-builtins-stdlib` holds **all the builtins** of OPA's library that rego4k has, in one value:
`Builtins.stdlib(regex)`. It is the sum of the pure, provided, impure and `yaml.*` builtins. The builtins that compile
a regex use the regex engine `regex`.

- **Maven**: `dev.rego4k:rego4k-builtins-stdlib`
- **Depends on**: [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure),
  [`rego4k-builtins-stdlib-provided`](#rego4k-builtins-stdlib-provided),
  [`rego4k-builtins-stdlib-impure`](#rego4k-builtins-stdlib-impure), [`rego4k-builtins-yaml`](#rego4k-builtins-yaml).
- **Needs**: each module of the four sets. **Leave out**: this module if you need only some sets. Then depend on the
  modules of those sets.
- **README**: [modules/builtins/stdlib/README.md](modules/builtins/stdlib/README.md)
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library)

### `rego4k-builtins-stdlib-pure`

`rego4k-builtins-stdlib-pure` holds the **pure builtins** of OPA's standard library: `Builtins.Pure.stdlib(regex)`. A
pure builtin depends only on its arguments. `Rego.standard(regex)` gives an engine with these builtins.

- **Maven**: `dev.rego4k:rego4k-builtins-stdlib-pure`
- **Depends on**: [`rego4k-core`](#rego4k-core).
- **Needs**: `rego4k-core`. **Leave out**: the provided, impure, YAML and RE2 builtins. Without RE2, give
  `JavaRegexEngine` as the regex engine.
- **README**: [modules/builtins/stdlib-pure/README.md](modules/builtins/stdlib-pure/README.md)
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [Make an engine](/docs/engine/#make-an-engine), [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-stdlib-provided`

`rego4k-builtins-stdlib-provided` holds the **provided builtins** of OPA's standard library:
`Builtins.Provided.stdlib`. A provided builtin reads a value that the runtime provides, for example the time of the query. The query records each
value that it reads.

- **Maven**: `dev.rego4k:rego4k-builtins-stdlib-provided`
- **Depends on**: [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure).
- **Needs**: `rego4k-builtins-stdlib-pure`. **Leave out**: `rego4k-builtins-stdlib-impure`.
- **README**: [modules/builtins/stdlib-provided/README.md](modules/builtins/stdlib-provided/README.md)
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-stdlib-impure`

`rego4k-builtins-stdlib-impure` holds the **impure builtins** of OPA's standard library: `Builtins.Impure.stdlib`. An
impure builtin depends on the network or on randomness, for example `http.send` and `rand.intn`.

- **Maven**: `dev.rego4k:rego4k-builtins-stdlib-impure`
- **Depends on**: [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure).
- **Needs**: `rego4k-builtins-stdlib-pure`. **Leave out**: `rego4k-builtins-stdlib-provided`.
- **README**: [modules/builtins/stdlib-impure/README.md](modules/builtins/stdlib-impure/README.md)
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-yaml`

`rego4k-builtins-yaml` holds OPA's **`yaml.*` builtins**: `yaml.unmarshal`, `yaml.marshal` and `yaml.is_valid`. The
parser uses `yaml.unmarshal` to read `# METADATA` blocks.

- **Maven**: `dev.rego4k:rego4k-builtins-yaml`
- **Depends on**: [`rego4k-core`](#rego4k-core), `org.snakeyaml:snakeyaml-engine`.
- **Needs**: `rego4k-core` and snakeyaml-engine. **Leave out**: this module if your modules have no `# METADATA` block
  and your bundles have no YAML data file. Without it, a `# METADATA` block is a parse error.
- **README**: [modules/builtins/yaml/README.md](modules/builtins/yaml/README.md)
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [YAML is optional](/builtins/#yaml-is-optional), [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-re2`

`rego4k-builtins-re2` holds **`Re2Engine`**, the RE2 regex engine, for `Builtins.Pure.stdlib(Re2Engine)`. With it, the
builtins that compile a regex have the regex syntax, the regex semantics and the linear running time of OPA.

- **Maven**: `dev.rego4k:rego4k-builtins-re2`
- **Depends on**: [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure), `com.google.re2j:re2j`.
- **Needs**: `rego4k-builtins-stdlib-pure` and re2j. **Leave out**: this module if `JavaRegexEngine` is sufficient
  for your policies.
- **README**: [modules/builtins/re2/README.md](modules/builtins/re2/README.md)
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library)

### `rego4k-builtins-http4k-send`

`rego4k-builtins-http4k-send` has an **`http.send` builtin** that sends each request to an http4k `HttpHandler`:
`Builtins.httpSend(handler)`. In a test, an in-memory handler lets a policy call `http.send` with no network.

- **Maven**: `dev.rego4k:rego4k-builtins-http4k-send`
- **Depends on**: [`rego4k-core`](#rego4k-core), [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure),
  `org.http4k:http4k-core`.
- **Needs**: `rego4k-builtins-stdlib-pure` and http4k-core. **Leave out**: `rego4k-builtins-stdlib-impure`, if
  `http.send` is the only impure builtin that your policies call.
- **README**: [modules/builtins/http4k-send/README.md](modules/builtins/http4k-send/README.md)
- **Used in**: [`http.send` on an http4k handler](/docs/builtins/#httpsend-on-an-http4k-handler),
  [`http.send` in a test](/docs/testing/#httpsend-in-a-test)

## Bundles

### `rego4k-bundles-core`

`rego4k-bundles-core` **reads and writes OPA bundles**. A bundle holds the policy and the data of one deployment. The
module also does **tree shaking** (`Bundle.shake`) and its dry run (`Bundle.shakeDryRun`).

- **Maven**: `dev.rego4k:rego4k-bundles-core`
- **Depends on**: [`rego4k-core`](#rego4k-core).
- **Needs**: `rego4k-core`. **Leave out**: the builtins modules. A `data.yaml` file needs `rego4k-builtins-yaml`.
- **README**: [modules/bundles/core/README.md](modules/bundles/core/README.md)
- **Used in**: [Bundles](/docs/bundles/), [Compile the policy one time](/guides/library/#compile-the-policy-one-time)

### `rego4k-bundles-signing`

`rego4k-bundles-signing` **verifies and signs OPA bundles**, with the same format and the same options as OPA. OPA can
verify a bundle that it signs.

- **Maven**: `dev.rego4k:rego4k-bundles-signing`
- **Depends on**: [`rego4k-bundles-core`](#rego4k-bundles-core), [`rego4k-signing-utils`](#rego4k-signing-utils).
- **Needs**: `rego4k-bundles-core` and `rego4k-signing-utils`. **Leave out**: the decision signing modules and an `opa`
  binary.
- **README**: [modules/bundles/signing/README.md](modules/bundles/signing/README.md)
- **Used in**: [Signed bundles](/docs/bundles/#signed-bundles)

## Signing

### `rego4k-signing-utils`

`rego4k-signing-utils` holds the **cryptography** that bundle signing and decision signing share: the signature
algorithms, the JWS, the PEM keys and the canonical JSON form. Thus both can use the same keys.

- **Maven**: `dev.rego4k:rego4k-signing-utils`
- **Depends on**: [`rego4k-core`](#rego4k-core).
- **Needs**: `rego4k-core`. **Leave out**: the bundles modules and the builtins modules.
- **README**: [modules/signing/utils/README.md](modules/signing/utils/README.md)
- **Used in**: [What a signed decision holds](/signed-decisions/#what-a-signed-decision-holds)

### `rego4k-signing-verifier`

`rego4k-signing-verifier` is for a system that **receives signed decisions**. It verifies the signature of a signed
decision and gives the `Decision`. It does not evaluate Rego.

- **Maven**: `dev.rego4k:rego4k-signing-verifier`
- **Depends on**: [`rego4k-signing-utils`](#rego4k-signing-utils).
- **Needs**: `rego4k-signing-utils`. **Leave out**: `rego4k-bundles-core`, `rego4k-signing-signer` and the builtins
  modules.
- **README**: [modules/signing/verifier/README.md](modules/signing/verifier/README.md)
- **Used in**: [Verify and reproduce a decision](/docs/signing/#verify-and-reproduce-a-decision),
  [Signed decisions](/signed-decisions/)

### `rego4k-signing-signer`

`rego4k-signing-signer` **signs the output of a query**. A reader can then prove which policy gave which output for
which input, and when. `Decision.reproduce` evaluates the query again and compares the output.

- **Maven**: `dev.rego4k:rego4k-signing-signer`
- **Depends on**: [`rego4k-signing-verifier`](#rego4k-signing-verifier), [`rego4k-bundles-core`](#rego4k-bundles-core).
- **Needs**: `rego4k-signing-verifier`, `rego4k-bundles-core`, and the builtins that your policy calls. **Leave out**:
  the server modules.
- **README**: [modules/signing/signer/README.md](modules/signing/signer/README.md)
- **Used in**: [Sign a decision](/docs/signing/#sign-a-decision), [Sign an input](/docs/signing/#sign-an-input),
  [Signed decisions](/signed-decisions/)

## OPA

### `rego4k-opa-core`

`rego4k-opa-core` declares the **capabilities of OPA as interfaces**, for example `Evaluation` and `Checking`, and the
sets of capabilities `Toolchain` and `Opa`. It has no engine.

- **Maven**: `dev.rego4k:rego4k-opa-core`
- **Depends on**: [`rego4k-bundles-core`](#rego4k-bundles-core).
- **Needs**: `rego4k-bundles-core`. **Leave out**: the implementations that you do not use: `rego4k-opa-embedded`,
  `rego4k-opa-command-line` and `rego4k-opa-server`.
- **README**: [modules/opa/core/README.md](modules/opa/core/README.md)
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-embedded`

`rego4k-opa-embedded` gives the `Toolchain` with **rego4k in the process**: `Toolchain.embedded(rego)`. It has the
capabilities that rego4k shares with OPA, and it needs no OPA.

- **Maven**: `dev.rego4k:rego4k-opa-embedded`
- **Depends on**: [`rego4k-opa-core`](#rego4k-opa-core), [`rego4k-formatter`](#rego4k-formatter).
- **Needs**: `rego4k-opa-core` and `rego4k-formatter`. **Leave out**: an `opa` binary and the other implementations of
  `rego4k-opa-core`.
- **README**: [modules/opa/embedded/README.md](modules/opa/embedded/README.md)
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-command-line`

`rego4k-opa-command-line` gives the `Opa` that runs the **`opa` binary**: `Opa.cli()`. It has all the capabilities of
`rego4k-opa-core`. Each call runs one `opa` command in a temporary directory.

- **Maven**: `dev.rego4k:rego4k-opa-command-line`
- **Depends on**: [`rego4k-opa-core`](#rego4k-opa-core).
- **Needs**: `rego4k-opa-core` and an `opa` binary. **Leave out**: the other implementations of `rego4k-opa-core`.
- **README**: [modules/opa/command-line/README.md](modules/opa/command-line/README.md)
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-server`

`rego4k-opa-server` gives `OpaServer`: the capabilities of **OPA's REST API**, through an http4k `HttpHandler`. It works
with `opa run --server`, and with the OPA-compatible API of the decision server of rego4k.

- **Maven**: `dev.rego4k:rego4k-opa-server`
- **Depends on**: [`rego4k-opa-core`](#rego4k-opa-core), `org.http4k:http4k-core`.
- **Needs**: `rego4k-opa-core`, http4k-core, and an `HttpHandler` of a server with OPA's API. **Leave out**: the other
  implementations of `rego4k-opa-core`.
- **README**: [modules/opa/server/README.md](modules/opa/server/README.md)
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

## Testing

### `rego4k-testing-core`

`rego4k-testing-core` **runs the Rego tests** of policies, as `opa test` does. It gives the outcome of each test, and
the text of `opa test`.

- **Maven**: `dev.rego4k:rego4k-testing-core`
- **Depends on**: [`rego4k-bundles-core`](#rego4k-bundles-core).
- **Needs**: `rego4k-bundles-core`, and the builtins that your policies call. **Leave out**: `rego4k-testing-junit` and
  an `opa` binary.
- **README**: [modules/testing/core/README.md](modules/testing/core/README.md)
- **Used in**: [Run the tests](/docs/testing/#run-the-tests), [Test your Rego with JUnit](/guides/junit/)

### `rego4k-testing-junit`

`rego4k-testing-junit` gives the Rego tests of policies to **JUnit 5** as dynamic tests. Gradle, Maven and an IDE then
show each Rego test with the tests of the application.

- **Maven**: `dev.rego4k:rego4k-testing-junit`
- **Depends on**: [`rego4k-testing-core`](#rego4k-testing-core), `org.junit.jupiter:junit-jupiter-api`.
- **Needs**: `rego4k-testing-core`, JUnit 5, and the builtins that your policies call. **Leave out**: an `opa` binary.
- **README**: [modules/testing/junit/README.md](modules/testing/junit/README.md)
- **Used in**: [In JUnit](/docs/testing/#in-junit), [Test your Rego with JUnit](/guides/junit/)

## Server

### `rego4k-server-core`

`rego4k-server-core` is the **base of the decision server**. `DecisionServer` is an http4k `HttpHandler` that puts the
routes of its modules in one contract. The module also holds the hosted bundles and the plumbing of OPA's REST API.

- **Maven**: `dev.rego4k:rego4k-server-core`
- **Depends on**: [`rego4k-core`](#rego4k-core), [`rego4k-bundles-core`](#rego4k-bundles-core),
  [`rego4k-signing-verifier`](#rego4k-signing-verifier), `org.http4k:http4k-core`, `org.http4k:http4k-api-openapi`,
  `org.http4k:http4k-format-kondor-json`.
- **Needs**: `rego4k-core`, `rego4k-bundles-core`, `rego4k-signing-verifier`, http4k, and the builtins that your
  policies call. **Leave out**: each other server module.
- **README**: [modules/server/core/README.md](modules/server/core/README.md)
- **Used in**: [The decision server](/docs/server/), [Build a custom decision server](/guides/server/)

### `rego4k-server-policies`

`rego4k-server-policies` holds the module `OpaApi`: **OPA's REST API** for the bundles that a decision server hosts.

- **Maven**: `dev.rego4k:rego4k-server-policies`
- **Depends on**: [`rego4k-server-core`](#rego4k-server-core), `org.http4k:http4k-format-kondor-json`.
- **Needs**: `rego4k-server-core`. **Leave out**: the other server modules.
- **README**: [modules/server/policies/README.md](modules/server/policies/README.md)
- **Used in**: [The modules](/docs/server/#the-modules),
  [Start a server with OPA's API](/guides/server/#start-a-server-with-opas-api)

### `rego4k-server-signing`

`rego4k-server-signing` adds **signed decisions** to the decision server. Another system then verifies a signed
decision with only the certificate of an authority that it trusts.

- **Maven**: `dev.rego4k:rego4k-server-signing`
- **Depends on**: [`rego4k-server-core`](#rego4k-server-core), [`rego4k-signing-signer`](#rego4k-signing-signer).
- **Needs**: `rego4k-server-core` and `rego4k-signing-signer`. **Leave out**: the other server modules.
- **README**: [modules/server/signing/README.md](modules/server/signing/README.md)
- **Used in**: [The modules](/docs/server/#the-modules),
  [Signed decisions on the server](/signed-decisions/#signed-decisions-on-the-server)

### `rego4k-server-debugger`

`rego4k-server-debugger` is a **debugger for Rego policies** in the browser. It steps through the evaluation, and shows
the bindings of the vars and the part of the input that each step reads. It is a library, and also an application.

- **Maven**: `dev.rego4k:rego4k-server-debugger`
- **Depends on**: [`rego4k-core`](#rego4k-core), [`rego4k-server-core`](#rego4k-server-core),
  [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure),
  [`rego4k-builtins-stdlib-provided`](#rego4k-builtins-stdlib-provided),
  [`rego4k-builtins-stdlib-impure`](#rego4k-builtins-stdlib-impure), [`rego4k-builtins-yaml`](#rego4k-builtins-yaml),
  `org.http4k:http4k-core`, `org.http4k:http4k-web-datastar`, `org.http4k:http4k-api-openapi`,
  `org.http4k:http4k-format-kondor-json`, `org.jetbrains.kotlinx:kotlinx-html-jvm`.
- **Needs**: `rego4k-server-core` and the four builtins modules of OPA's library, even when the debugger runs alone.
  **Leave out**: the other server modules.
- **README**: [modules/server/debugger/README.md](modules/server/debugger/README.md)
- **Used in**: [The debugger](/docs/debugger/), [The debugger and the demo](/guides/debugger/)

### `rego4k-server-shaking`

`rego4k-server-shaking` shows what **tree shaking** does to a bundle of the decision server, before anybody deploys the
shaken bundle. It gives the dry run as JSON, and as a page in the browser.

- **Maven**: `dev.rego4k:rego4k-server-shaking`
- **Depends on**: [`rego4k-server-core`](#rego4k-server-core), [`rego4k-server-debugger`](#rego4k-server-debugger),
  `org.http4k:http4k-web-datastar`, `org.http4k:http4k-format-kondor-json`.
- **Needs**: `rego4k-server-core` and `rego4k-server-debugger`. **Leave out**: the other server modules.
- **README**: [modules/server/shaking/README.md](modules/server/shaking/README.md)
- **Used in**: [The modules](/docs/server/#the-modules)

### `rego4k-server-docs`

`rego4k-server-docs` serves an **HTML page** with the OpenAPI descriptions of the decision server. It is a separate
module because it renders HTML with kotlinx.html.

- **Maven**: `dev.rego4k:rego4k-server-docs`
- **Depends on**: [`rego4k-server-core`](#rego4k-server-core), `org.jetbrains.kotlinx:kotlinx-html-jvm`.
- **Needs**: `rego4k-server-core`. **Leave out**: the other server modules.
- **README**: [modules/server/docs/README.md](modules/server/docs/README.md)
- **Used in**: [The modules](/docs/server/#the-modules)

### `rego4k-server-lsp`

`rego4k-server-lsp` is a **language server** for Rego v1 files. Each editor with a client for the Language Server
Protocol (LSP) can use it. The editor shows the errors of OPA and the format of `opa fmt` without an `opa` binary.

- **Maven**: `dev.rego4k:rego4k-server-lsp`
- **Depends on**: [`rego4k-core`](#rego4k-core), [`rego4k-formatter`](#rego4k-formatter),
  [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure),
  [`rego4k-builtins-stdlib-provided`](#rego4k-builtins-stdlib-provided),
  [`rego4k-builtins-stdlib-impure`](#rego4k-builtins-stdlib-impure), [`rego4k-builtins-yaml`](#rego4k-builtins-yaml),
  `org.eclipse.lsp4j:org.eclipse.lsp4j`.
- **Needs**: `rego4k-core`, `rego4k-formatter` and the four builtins modules of OPA's library. **Leave out**: all the
  decision server modules and an `opa` binary.
- **README**: [modules/server/lsp/README.md](modules/server/lsp/README.md)
- **Used in**: [The AST in Kotlin](/why/#the-ast-in-kotlin)

## Command line

### `rego4k-cli-core`

`rego4k-cli-core` is the **base of the command line**. Each module in `modules/cli` gives its commands as `Command`s,
and `Cli` runs the command that a command line names. Its flags read a command line as OPA's library pflag does.

- **Maven**: `dev.rego4k:rego4k-cli-core`
- **Depends on**: no other module or library.
- **Needs**: no other module. **Leave out**: all the other modules.
- **README**: [modules/cli/core/README.md](modules/cli/core/README.md)
- **Used in**: [Your own command line](/docs/cli/#your-own-command-line)

### `rego4k-cli-opa`

`rego4k-cli-opa` is the **command line of `opa`**, with rego4k in place of OPA. Its commands are `eval`, `check`,
`fmt`, `parse`, `test` and `build`, with OPA's flags, output and exit codes.

- **Maven**: `dev.rego4k:rego4k-cli-opa`
- **Depends on**: [`rego4k-cli-core`](#rego4k-cli-core), [`rego4k-opa-embedded`](#rego4k-opa-embedded),
  [`rego4k-testing-core`](#rego4k-testing-core), `org.bitbucket.cowwoc:diff-match-patch`.
- **Needs**: `rego4k-cli-core`, `rego4k-opa-embedded`, `rego4k-testing-core`, and the builtins that you give to its
  engine. **Leave out**: an `opa` binary and the other command line modules.
- **README**: [modules/cli/opa/README.md](modules/cli/opa/README.md)
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-decision-signing`

`rego4k-cli-decision-signing` is the **command line of signed decisions**. Its commands are `sign-decision`,
`verify-decision`, `reproduce-decision` and `sign-input`.

- **Maven**: `dev.rego4k:rego4k-cli-decision-signing`
- **Depends on**: [`rego4k-cli-core`](#rego4k-cli-core), [`rego4k-signing-signer`](#rego4k-signing-signer).
- **Needs**: `rego4k-cli-core`, `rego4k-signing-signer`, and the builtins that your policies call. **Leave out**: the
  other command line modules.
- **README**: [modules/cli/decision-signing/README.md](modules/cli/decision-signing/README.md)
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-shaking`

`rego4k-cli-shaking` is the **command line of tree shaking**: the command `shake`. With `--wasm`, it gives the shaken
bundle to `opa build -t wasm`.

- **Maven**: `dev.rego4k:rego4k-cli-shaking`
- **Depends on**: [`rego4k-cli-core`](#rego4k-cli-core), [`rego4k-bundles-core`](#rego4k-bundles-core),
  [`rego4k-opa-command-line`](#rego4k-opa-command-line).
- **Needs**: `rego4k-cli-core` and `rego4k-bundles-core`, and an `opa` binary only for `--wasm`. **Leave out**: the
  other command line modules.
- **README**: [modules/cli/shaking/README.md](modules/cli/shaking/README.md)
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-server`

`rego4k-cli-server` is the **command line of the decision server**: the command `run --server`. A script that starts
`opa run --server` can start `rego4k run --server` with the same flags and the same paths.

- **Maven**: `dev.rego4k:rego4k-cli-server`
- **Depends on**: [`rego4k-cli-core`](#rego4k-cli-core), [`rego4k-cli-opa`](#rego4k-cli-opa),
  [`rego4k-cli-decision-signing`](#rego4k-cli-decision-signing), [`rego4k-server-core`](#rego4k-server-core),
  [`rego4k-server-policies`](#rego4k-server-policies), [`rego4k-server-signing`](#rego4k-server-signing),
  [`rego4k-server-debugger`](#rego4k-server-debugger), [`rego4k-server-shaking`](#rego4k-server-shaking),
  [`rego4k-server-docs`](#rego4k-server-docs).
- **Needs**: all the server modules, `rego4k-cli-opa`, `rego4k-cli-decision-signing`, and the builtins that your
  policies call. **Leave out**: `rego4k-cli-shaking`.
- **README**: [modules/cli/server/README.md](modules/cli/server/README.md)
- **Used in**: [On the command line](/docs/server/#on-the-command-line), [The command line](/docs/cli/)

### `rego4k-cli-full`

`rego4k-cli-full` is the **command `rego4k`**: the commands of each module in `modules/cli`, with OPA's builtins. The
build writes it as one runnable jar, `rego4k.jar`, and a start script.

- **Maven**: `dev.rego4k:rego4k-cli-full`
- **Depends on**: [`rego4k-cli-opa`](#rego4k-cli-opa), [`rego4k-cli-decision-signing`](#rego4k-cli-decision-signing),
  [`rego4k-cli-shaking`](#rego4k-cli-shaking), [`rego4k-cli-server`](#rego4k-cli-server),
  [`rego4k-builtins-stdlib-pure`](#rego4k-builtins-stdlib-pure),
  [`rego4k-builtins-stdlib-provided`](#rego4k-builtins-stdlib-provided),
  [`rego4k-builtins-stdlib-impure`](#rego4k-builtins-stdlib-impure), [`rego4k-builtins-yaml`](#rego4k-builtins-yaml).
- **Needs**: Java 21 or later. The jar holds all its dependencies. **Leave out**: an `opa` binary, except for
  `shake --wasm`.
- **README**: [modules/cli/full/README.md](modules/cli/full/README.md)
- **Used in**: [Run it](/docs/cli/#run-it)
