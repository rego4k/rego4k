# Modules

Each module of rego4k is a Maven artifact in the group `dev.rego4k`, and the BOM `rego4k-bom` gives each module the
same version.

## The BOM

### `rego4k-bom`

`rego4k-bom` is a **Maven BOM** (a bill of materials). It names the same version for each module in `modules`.
Import it, and then declare the rego4k modules **without a version**.

<!-- module facts -->
- **Needs**: no module at run time. It only sets versions. **Leave out**: each module that you do not declare.
- **Used in**: [Publishing](/project/#publishing)

## Core

### `rego4k-core`

`rego4k-core` is the **Rego engine**. It parses, compiles and evaluates Rego (v1 syntax) in the JVM. It has **no
builtins** of its own.

<!-- module facts -->
- **Needs**: only parser4k. **Leave out**: all the builtins modules. Then an engine has only the builtins that you give
  it, and `Builtins.NONE` is empty.
- **Used in**: [Rego and its parts](/docs/engine/), [Use rego4k in an existing application](/guides/library/)

### `rego4k-http4k-json`

`rego4k-http4k-json` converts between the nodes of an **[http4k](https://www.http4k.org) `Json`** and the `Value`s of `rego4k-core`. It works
with each JSON library that http4k supports, for example Moshi, Kondor, Gson and Jackson.

<!-- module facts -->
- **Needs**: `rego4k-core` and a JSON library of http4k that you add. **Leave out**: the builtins modules.
- **Used in**: [From JSON](/docs/values/#from-json), [Convert the input](/guides/library/#convert-the-input)

### `rego4k-formatter`

`rego4k-formatter` **formats Rego v1 modules**. Its output is the output of `opa fmt` of [OPA](https://www.openpolicyagent.org) 1.23.0, byte for byte.
It is a port of OPA's `v1/format/format.go`.

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the builtins modules and an `opa` binary.

## Builtins

### `rego4k-builtins-stdlib`

`rego4k-builtins-stdlib` holds **all the builtins** of OPA's library that rego4k has, in one value:
`Builtins.stdlib(regex)`. It is the sum of the pure, provided, impure and `yaml.*` builtins. The builtins that compile
a regex use the regex engine `regex`.

<!-- module facts -->
- **Needs**: each module of the four sets. **Leave out**: this module if you need only some sets. Then depend on the
  modules of those sets.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library)

### `rego4k-builtins-stdlib-pure`

`rego4k-builtins-stdlib-pure` holds the **pure builtins** of OPA's standard library: `Builtins.Pure.stdlib(regex)`. A
pure builtin depends only on its arguments. `Rego.standard(regex)` gives an engine with these builtins.

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the provided, impure, YAML and RE2 builtins. Without RE2, give
  `JavaRegexEngine` as the regex engine.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [Make an engine](/docs/engine/#make-an-engine), [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-stdlib-provided`

`rego4k-builtins-stdlib-provided` holds the **provided builtins** of OPA's standard library:
`Builtins.Provided.stdlib`. A provided builtin reads a value that the runtime provides, for example the time of the query. The query records each
value that it reads.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure`. **Leave out**: `rego4k-builtins-stdlib-impure`.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-stdlib-impure`

`rego4k-builtins-stdlib-impure` holds the **impure builtins** of OPA's standard library: `Builtins.Impure.stdlib`. An
impure builtin depends on the network or on randomness, for example `http.send` and `rand.intn`.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure`. **Leave out**: `rego4k-builtins-stdlib-provided`.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-yaml`

`rego4k-builtins-yaml` holds OPA's **`yaml.*` builtins**: `yaml.unmarshal`, `yaml.marshal` and `yaml.is_valid`. The
parser uses `yaml.unmarshal` to read `# METADATA` blocks.

<!-- module facts -->
- **Needs**: `rego4k-core` and snakeyaml-engine. **Leave out**: this module if your modules have no `# METADATA` block
  and your bundles have no YAML data file. Without it, a `# METADATA` block is a parse error.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library),
  [YAML is optional](/builtins/#yaml-is-optional), [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-re2`

`rego4k-builtins-re2` holds **`Re2Engine`**, the RE2 regex engine, for `Builtins.Pure.stdlib(Re2Engine)`. With it, the
builtins that compile a regex have the regex syntax, the regex semantics and the linear running time of OPA.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure` and re2j. **Leave out**: this module if `JavaRegexEngine` is sufficient
  for your policies.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library)

### `rego4k-builtins-http4k-send`

`rego4k-builtins-http4k-send` has an **`http.send` builtin** that sends each request to an http4k `HttpHandler`:
`Builtins.httpSend(handler)`. In a test, an in-memory handler lets a policy call `http.send` with no network.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure` and http4k-core. **Leave out**: `rego4k-builtins-stdlib-impure`, if
  `http.send` is the only impure builtin that your policies call.
- **Used in**: [`http.send` on an http4k handler](/docs/builtins/#httpsend-on-an-http4k-handler),
  [`http.send` in a test](/docs/testing/#httpsend-in-a-test)

## Bundles

### `rego4k-bundles-core`

`rego4k-bundles-core` **reads and writes OPA bundles**. A bundle holds the policy and the data of one deployment. The
module also does **tree shaking** (`Bundle.shake`) and its dry run (`Bundle.shakeDryRun`).

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the builtins modules. A `data.yaml` file needs `rego4k-builtins-yaml`.
- **Used in**: [Bundles](/docs/bundles/), [Compile the policy one time](/guides/library/#compile-the-policy-one-time)

### `rego4k-bundles-signing`

`rego4k-bundles-signing` **verifies and signs OPA bundles**, with the same format and the same options as OPA. OPA can
verify a bundle that it signs.

<!-- module facts -->
- **Needs**: `rego4k-bundles-core` and `rego4k-signing-utils`. **Leave out**: the decision signing modules and an `opa`
  binary.
- **Used in**: [Signed bundles](/docs/bundles/#signed-bundles)

## Signing

### `rego4k-signing-utils`

`rego4k-signing-utils` holds the **cryptography** that bundle signing and decision signing share: the signature
algorithms, the JWS, the PEM keys and the canonical JSON form. Thus both can use the same keys.

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the bundles modules and the builtins modules.
- **Used in**: [What a signed decision holds](/signed-decisions/#what-a-signed-decision-holds)

### `rego4k-signing-verifier`

`rego4k-signing-verifier` is for a system that **receives signed decisions**. It verifies the signature of a signed
decision and gives the `Decision`. It does not evaluate Rego.

<!-- module facts -->
- **Needs**: `rego4k-signing-utils`. **Leave out**: `rego4k-bundles-core`, `rego4k-signing-signer` and the builtins
  modules.
- **Used in**: [Verify and reproduce a decision](/docs/signing/#verify-and-reproduce-a-decision),
  [Signed decisions](/signed-decisions/)

### `rego4k-signing-signer`

`rego4k-signing-signer` **signs the output of a query**. A reader can then prove which policy gave which output for
which input, and when. `Decision.reproduce` evaluates the query again and compares the output.

<!-- module facts -->
- **Needs**: `rego4k-signing-verifier`, `rego4k-bundles-core`, and the builtins that your policy calls. **Leave out**:
  the server modules.
- **Used in**: [Sign a decision](/docs/signing/#sign-a-decision), [Sign an input](/docs/signing/#sign-an-input),
  [Signed decisions](/signed-decisions/)

## OPA

### `rego4k-opa-core`

`rego4k-opa-core` declares the **capabilities of OPA as interfaces**, for example `Evaluation` and `Checking`, and the
sets of capabilities `Toolchain` and `Opa`. It has no engine.

<!-- module facts -->
- **Needs**: `rego4k-bundles-core`. **Leave out**: the implementations that you do not use: `rego4k-opa-embedded`,
  `rego4k-opa-command-line` and `rego4k-opa-server`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-embedded`

`rego4k-opa-embedded` gives the `Toolchain` with **rego4k in the process**: `Toolchain.embedded(rego)`. It has the
capabilities that rego4k shares with OPA, and it needs no OPA.

<!-- module facts -->
- **Needs**: `rego4k-opa-core` and `rego4k-formatter`. **Leave out**: an `opa` binary and the other implementations of
  `rego4k-opa-core`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-command-line`

`rego4k-opa-command-line` gives the `Opa` that runs the **`opa` binary**: `Opa.cli()`. It has all the capabilities of
`rego4k-opa-core`. Each call runs one `opa` command in a temporary directory.

<!-- module facts -->
- **Needs**: `rego4k-opa-core` and an `opa` binary. **Leave out**: the other implementations of `rego4k-opa-core`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-server`

`rego4k-opa-server` gives `OpaServer`: the capabilities of **OPA's REST API**, through an http4k `HttpHandler`. It works
with `opa run --server`, and with the OPA-compatible API of the decision server of rego4k.

<!-- module facts -->
- **Needs**: `rego4k-opa-core`, http4k-core, and an `HttpHandler` of a server with OPA's API. **Leave out**: the other
  implementations of `rego4k-opa-core`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

## Testing

### `rego4k-testing-core`

`rego4k-testing-core` **runs the Rego tests** of policies, as `opa test` does. It gives the outcome of each test, and
the text of `opa test`.

<!-- module facts -->
- **Needs**: `rego4k-bundles-core`, and the builtins that your policies call. **Leave out**: `rego4k-testing-junit` and
  an `opa` binary.
- **Used in**: [Run the tests](/docs/testing/#run-the-tests), [Test your Rego with JUnit](/guides/junit/)

### `rego4k-testing-junit`

`rego4k-testing-junit` gives the Rego tests of policies to **JUnit 5** as dynamic tests. Gradle, Maven and an IDE then
show each Rego test with the tests of the application.

<!-- module facts -->
- **Needs**: `rego4k-testing-core`, JUnit 5, and the builtins that your policies call. **Leave out**: an `opa` binary.
- **Used in**: [In JUnit](/docs/testing/#in-junit), [Test your Rego with JUnit](/guides/junit/)

## Server

### `rego4k-server-core`

`rego4k-server-core` is the **base of the decision server**. `DecisionServer` is an http4k `HttpHandler` that puts the
routes of its modules in one contract. The module also holds the hosted bundles and the plumbing of OPA's REST API.

<!-- module facts -->
- **Needs**: `rego4k-core`, `rego4k-bundles-core`, `rego4k-signing-verifier`, http4k, and the builtins that your
  policies call. **Leave out**: each other server module.
- **Used in**: [The decision server](/docs/server/), [Build a custom decision server](/guides/server/)

### `rego4k-server-policies`

`rego4k-server-policies` holds the module `OpaApi`: **OPA's REST API** for the bundles that a decision server hosts.

<!-- module facts -->
- **Needs**: `rego4k-server-core`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules),
  [Start a server with OPA's API](/guides/server/#start-a-server-with-opas-api)

### `rego4k-server-signing`

`rego4k-server-signing` adds **signed decisions** to the decision server. Another system then verifies a signed
decision with only the certificate of an authority that it trusts.

<!-- module facts -->
- **Needs**: `rego4k-server-core` and `rego4k-signing-signer`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules),
  [Signed decisions on the server](/signed-decisions/#signed-decisions-on-the-server)

### `rego4k-server-debugger`

`rego4k-server-debugger` is a **debugger for Rego policies** in the browser. It steps through the evaluation, and shows
the bindings of the vars and the part of the input that each step reads. It is a library, and also an application.

<!-- module facts -->
- **Needs**: `rego4k-server-core` and the four builtins modules of OPA's library, even when the debugger runs alone.
  **Leave out**: the other server modules.
- **Used in**: [The debugger](/docs/debugger/), [The debugger and the demo](/guides/debugger/)

### `rego4k-server-shaking`

`rego4k-server-shaking` shows what **tree shaking** does to a bundle of the decision server, before anybody deploys the
shaken bundle. It gives the dry run as JSON, and as a page in the browser.

<!-- module facts -->
- **Needs**: `rego4k-server-core` and `rego4k-server-debugger`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules)

### `rego4k-server-docs`

`rego4k-server-docs` serves an **HTML page** with the OpenAPI descriptions of the decision server. It is a separate
module because it renders HTML with kotlinx.html.

<!-- module facts -->
- **Needs**: `rego4k-server-core`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules)

### `rego4k-server-lsp`

`rego4k-server-lsp` is a **language server** for Rego v1 files. Each editor with a client for the Language Server
Protocol (LSP) can use it. The editor shows the errors of OPA and the format of `opa fmt` without an `opa` binary.

<!-- module facts -->
- **Needs**: `rego4k-core`, `rego4k-formatter` and the four builtins modules of OPA's library. **Leave out**: all the
  decision server modules and an `opa` binary.
- **Used in**: [The AST in Kotlin](/why/#the-ast-in-kotlin)

## Command line

### `rego4k-cli-core`

`rego4k-cli-core` is the **base of the command line**. Each module in `modules/cli` gives its commands as `Command`s,
and `Cli` runs the command that a command line names. Its flags read a command line as OPA's library pflag does.

<!-- module facts -->
- **Needs**: no other module. **Leave out**: all the other modules.
- **Used in**: [Your own command line](/docs/cli/#your-own-command-line)

### `rego4k-cli-opa`

`rego4k-cli-opa` is the **command line of `opa`**, with rego4k in place of OPA. Its commands are `eval`, `check`,
`fmt`, `parse`, `test` and `build`, with OPA's flags, output and exit codes.

<!-- module facts -->
- **Needs**: `rego4k-cli-core`, `rego4k-opa-embedded`, `rego4k-testing-core`, and the builtins that you give to its
  engine. **Leave out**: an `opa` binary and the other command line modules.
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-decision-signing`

`rego4k-cli-decision-signing` is the **command line of signed decisions**. Its commands are `sign-decision`,
`verify-decision`, `reproduce-decision` and `sign-input`.

<!-- module facts -->
- **Needs**: `rego4k-cli-core`, `rego4k-signing-signer`, and the builtins that your policies call. **Leave out**: the
  other command line modules.
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-shaking`

`rego4k-cli-shaking` is the **command line of tree shaking**: the command `shake`. With `--wasm`, it gives the shaken
bundle to `opa build -t wasm`.

<!-- module facts -->
- **Needs**: `rego4k-cli-core` and `rego4k-bundles-core`, and an `opa` binary only for `--wasm`. **Leave out**: the
  other command line modules.
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-server`

`rego4k-cli-server` is the **command line of the decision server**: the command `run --server`. A script that starts
`opa run --server` can start `rego4k run --server` with the same flags and the same paths.

<!-- module facts -->
- **Needs**: all the server modules, `rego4k-cli-opa`, `rego4k-cli-decision-signing`, and the builtins that your
  policies call. **Leave out**: `rego4k-cli-shaking`.
- **Used in**: [On the command line](/docs/server/#on-the-command-line), [The command line](/docs/cli/)

### `rego4k-cli-full`

`rego4k-cli-full` is the **command `rego4k`**: the commands of each module in `modules/cli`, with OPA's builtins. The
build writes it as one runnable jar, `rego4k.jar`, and a start script.

<!-- module facts -->
- **Needs**: Java 21 or later. The jar holds all its dependencies. **Leave out**: an `opa` binary, except for
  `shake --wasm`.
- **Used in**: [Run it](/docs/cli/#run-it)
