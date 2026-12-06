# Modules

You probably don't need all of rego4k, so we publish each part as a separate Maven artifact in the group `dev.rego4k`.
This page lists them all, with what each one needs and what you can leave out.

If you're not sure where to start, use [`rego4k-core`](/docs/modules/#rego4k-core) and
[`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure).

## The BOM

### `rego4k-bom`

All the modules should have the same version, and this **Maven BOM** (a bill of materials) takes care of that. Import
it, and you can declare the other rego4k modules **without a version**.

<!-- module facts -->
- **Needs**: no module at run time. It only sets versions. **Leave out**: each module that you do not declare.
- **Used in**: [Publishing](/project/#publishing)

## Core

### `rego4k-core`

This is the **Rego engine**. It parses, compiles and evaluates Rego (v1 syntax) in the JVM. It has **no builtins** of
its own, so you'll want at least one of the builtins modules too.

<!-- module facts -->
- **Needs**: only parser4k. **Leave out**: all the builtins modules. Then an engine has only the builtins that you give
  it, and `Builtins.NONE` is empty.
- **Used in**: [Rego and its parts](/docs/engine/), [Use rego4k in an existing application](/guides/library/)

### `rego4k-http4k-json`

The engine doesn't read JSON, so something has to turn your JSON into values. If you use a JSON library that
**[http4k](https://www.http4k.org)** supports, like Moshi, Kondor, Gson or Jackson, this module converts between its
nodes and the `Value`s of `rego4k-core`.

<!-- module facts -->
- **Needs**: `rego4k-core` and a JSON library of http4k that you add. **Leave out**: the builtins modules.
- **Used in**: [From JSON](/docs/values/#from-json), [Convert the input](/guides/library/#convert-the-input)

### `rego4k-formatter`

This **formats Rego v1 modules**, with the output of `opa fmt` of [OPA](https://www.openpolicyagent.org) 1.23.0, byte
for byte. It's a port of OPA's `v1/format/format.go`.

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the builtins modules and an `opa` binary.

## Builtins

### `rego4k-builtins-stdlib`

If you just want **all the builtins** of OPA's library that rego4k has, this gives them to you in one value:
`Builtins.stdlib(regex)`. It's the sum of the pure, provided, impure and `yaml.*` builtins. The ones that compile a
regex use the regex engine `regex`.

<!-- module facts -->
- **Needs**: each module of the four sets. **Leave out**: this module if you need only some sets. Then depend on the
  modules of those sets.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library)

### `rego4k-builtins-stdlib-pure`

These are the **pure builtins** of OPA's standard library: `Builtins.Pure.stdlib(regex)`. Their results depend only on
their arguments. `Rego.standard(regex)` gives you an engine with these builtins.

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the provided, impure, YAML and RE2 builtins. Without RE2, give
  `JavaRegexEngine` as the regex engine.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library), [Make an
  engine](/docs/engine/#make-an-engine), [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-stdlib-provided`

These are the **provided builtins** of OPA's standard library: `Builtins.Provided.stdlib`. They read a value that the
runtime provides, for example the time of the query. The query records each value that it reads, so that you can
reproduce the result later.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure`. **Leave out**: `rego4k-builtins-stdlib-impure`.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library), [Add the
  dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-stdlib-impure`

These are the **impure builtins** of OPA's standard library: `Builtins.Impure.stdlib`. They depend on the network or on
randomness, like `http.send` and `rand.intn`, so nobody can promise you the same result again.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure`. **Leave out**: `rego4k-builtins-stdlib-provided`.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library), [Add the
  dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-yaml`

These are OPA's **`yaml.*` builtins**: `yaml.unmarshal`, `yaml.marshal` and `yaml.is_valid`. The parser also uses
`yaml.unmarshal` to read `# METADATA` blocks.

<!-- module facts -->
- **Needs**: `rego4k-core` and snakeyaml-engine. **Leave out**: this module if your modules have no `# METADATA` block
  and your bundles have no YAML data file. Without it, a `# METADATA` block is a parse error.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library), [YAML is
  optional](/builtins/#yaml-is-optional), [Add the dependencies](/guides/library/#add-the-dependencies)

### `rego4k-builtins-re2`

Go's regexes aren't the same as Java's. This module has **`Re2Engine`**, the RE2 regex engine, for
`Builtins.Pure.stdlib(Re2Engine)`. With it, the builtins that compile a regex have the syntax, the semantics and the
linear running time of OPA.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure` and re2j. **Leave out**: this module if `JavaRegexEngine` is sufficient for
  your policies.
- **Used in**: [The sets of OPA's library](/docs/builtins/#the-sets-of-opas-library)

### `rego4k-builtins-http4k-send`

This is an **`http.send` builtin** that sends each request to an http4k `HttpHandler`: `Builtins.httpSend(handler)`. In
a test, you can give it a handler in memory, so that your policy can call `http.send` without a network.

<!-- module facts -->
- **Needs**: `rego4k-builtins-stdlib-pure` and http4k-core. **Leave out**: `rego4k-builtins-stdlib-impure`, if
  `http.send` is the only impure builtin that your policies call.
- **Used in**: [`http.send` on an http4k handler](/docs/builtins/#httpsend-on-an-http4k-handler), [`http.send` in a
  test](/docs/testing/#httpsend-in-a-test)

## Bundles

### `rego4k-bundles-core`

This **reads and writes OPA bundles**, which hold the policy and the data of one deployment. It also does **tree
shaking** (`Bundle.shake`), and its dry run (`Bundle.shakeDryRun`).

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the builtins modules. A `data.yaml` file needs `rego4k-builtins-yaml`.
- **Used in**: [Bundles](/docs/bundles/), [Compile the policy one time](/guides/library/#compile-the-policy-one-time)

### `rego4k-bundles-signing`

This **verifies and signs OPA bundles**, with the same format and the same options as OPA. If you sign a bundle with it,
OPA can verify it.

<!-- module facts -->
- **Needs**: `rego4k-bundles-core` and `rego4k-signing-utils`. **Leave out**: the decision signing modules and an `opa`
  binary.
- **Used in**: [Signed bundles](/docs/bundles/#signed-bundles)

## Signing

### `rego4k-signing-utils`

You can use the same keys to sign bundles and decisions, because both use the **cryptography** in this module: the
signature algorithms, the JWS, the PEM keys and the canonical JSON form. You won't usually need to add it yourself.

<!-- module facts -->
- **Needs**: `rego4k-core`. **Leave out**: the bundles modules and the builtins modules.
- **Used in**: [What a signed decision holds](/signed-decisions/#what-a-signed-decision-holds)

### `rego4k-signing-verifier`

Add this to a system that **receives signed decisions**. It verifies the signature of a decision, and gives you the
`Decision`. It doesn't evaluate Rego, so you don't need the engine to trust an answer.

<!-- module facts -->
- **Needs**: `rego4k-signing-utils`. **Leave out**: `rego4k-bundles-core`, `rego4k-signing-signer` and the builtins
  modules.
- **Used in**: [Verify and reproduce a decision](/docs/signing/#verify-and-reproduce-a-decision), [Signed
  decisions](/signed-decisions/)

### `rego4k-signing-signer`

This **signs the output of a query**, so that a reader can prove which policy gave which output for which input, and
when. With `Decision.reproduce`, they can also evaluate the query again and compare the output.

<!-- module facts -->
- **Needs**: `rego4k-signing-verifier`, `rego4k-bundles-core`, and the builtins that your policy calls. **Leave out**:
  the server modules.
- **Used in**: [Sign a decision](/docs/signing/#sign-a-decision), [Sign an input](/docs/signing/#sign-an-input), [Signed
  decisions](/signed-decisions/)

## OPA

### `rego4k-opa-core`

If you want your code to work with both OPA and rego4k, write it against this module. It has the **capabilities of OPA
as interfaces**, for example `Evaluation` and `Checking`, and the sets of capabilities `Toolchain` and `Opa`. It has no
engine.

<!-- module facts -->
- **Needs**: `rego4k-bundles-core`. **Leave out**: the implementations that you do not use: `rego4k-opa-embedded`,
  `rego4k-opa-command-line` and `rego4k-opa-server`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-embedded`

This is the `Toolchain` with **rego4k in the process**: `Toolchain.embedded(rego)`. It has the capabilities that rego4k
shares with OPA, and it doesn't need OPA.

<!-- module facts -->
- **Needs**: `rego4k-opa-core` and `rego4k-formatter`. **Leave out**: an `opa` binary and the other implementations of
  `rego4k-opa-core`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-command-line`

This is the `Opa` that runs the **`opa` binary**: `Opa.cli()`. It has all the capabilities of `rego4k-opa-core`. Each
call runs one `opa` command in a temporary directory.

<!-- module facts -->
- **Needs**: `rego4k-opa-core` and an `opa` binary. **Leave out**: the other implementations of `rego4k-opa-core`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

### `rego4k-opa-server`

This is `OpaServer`, which has the capabilities of **OPA's REST API**, through an http4k `HttpHandler`. You can use it
with `opa run --server`, or with the decision server of rego4k.

<!-- module facts -->
- **Needs**: `rego4k-opa-core`, http4k-core, and an `HttpHandler` of a server with OPA's API. **Leave out**: the other
  implementations of `rego4k-opa-core`.
- **Used in**: [The capabilities of OPA as interfaces](/docs/opa/#the-capabilities-of-opa-as-interfaces)

## Testing

### `rego4k-testing-core`

This **runs the Rego tests** of your policies, as `opa test` does. It gives you the outcome of each test, and the text
of `opa test`.

<!-- module facts -->
- **Needs**: `rego4k-bundles-core`, and the builtins that your policies call. **Leave out**: `rego4k-testing-junit` and
  an `opa` binary.
- **Used in**: [Run the tests](/docs/testing/#run-the-tests), [Test your Rego with JUnit](/guides/junit/)

### `rego4k-testing-junit`

This runs your Rego tests on **JUnit Platform** (`RegoTestEngine` for `RegoTestSuite` classes) or as **JUnit 5** dynamic
tests (`RegoTests.junit`), so Gradle, Maven and your IDE show them right next to the other tests of your application.

<!-- module facts -->
- **Needs**: `rego4k-testing-core`, JUnit 5, and the builtins that your policies call. **Leave out**: an `opa` binary.
- **Used in**: [In JUnit](/docs/testing/#in-junit), [Test your Rego with JUnit](/guides/junit/)

### `rego4k-testing-debugger`

This launches a single-session **time-travelling debugger** when a Rego test fails in JUnit, gated by `REGO4K_DEBUG` (or
a custom environment variable).

<!-- module facts -->
- **Needs**: `rego4k-testing-junit` and `rego4k-server-debugger`. **Leave out**: nothing else; JUnit discovers it
  automatically.
- **Used in**: [Launch a rich debugger to quickly understand policy behaviour](/docs/testing/#launch-a-rich-debugger-to-quickly-understand-policy-behaviour)

## Server

### `rego4k-server-core`

This is the **base of the decision server**. `DecisionServer` is an http4k `HttpHandler` that puts the routes of its
modules in one contract. The hosted bundles are here too, and the plumbing of OPA's REST API.

<!-- module facts -->
- **Needs**: `rego4k-core`, `rego4k-bundles-core`, `rego4k-signing-verifier`, http4k, and the builtins that your
  policies call. **Leave out**: each other server module.
- **Used in**: [The decision server](/docs/server/), [Build a custom decision server](/guides/server/)

### `rego4k-server-policies`

If you want OPA's clients to work with your server, add this. Its module `OpaApi` is **OPA's REST API**, for the bundles
that a decision server hosts.

<!-- module facts -->
- **Needs**: `rego4k-server-core`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules), [Start a server with OPA's
  API](/guides/server/#start-a-server-with-opas-api)

### `rego4k-server-signing`

This adds **signed decisions** to the decision server. To verify one, another system only needs the certificate of an
authority that it trusts.

<!-- module facts -->
- **Needs**: `rego4k-server-core` and `rego4k-signing-signer`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules), [Signed decisions on the
  server](/signed-decisions/#signed-decisions-on-the-server)

### `rego4k-server-debugger`

This is a **debugger for Rego policies** in the browser. You can step through an evaluation, and see the values of the
vars and the part of the input that each step reads. Use it as a library in your own application, or run it on its own.

<!-- module facts -->
- **Needs**: `rego4k-server-core` and the four builtins modules of OPA's library, even when the debugger runs alone.
  **Leave out**: the other server modules.
- **Used in**: [The debugger](/docs/debugger/), [The debugger and the demo](/guides/debugger/)

### `rego4k-server-shaking`

Before you deploy a shaken bundle, you might want to see what **tree shaking** does to it. This module shows you the dry
run for a bundle of the decision server, as JSON or as a page in the browser.

<!-- module facts -->
- **Needs**: `rego4k-server-core` and `rego4k-server-debugger`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules)

### `rego4k-server-docs`

This serves an **HTML page** with the OpenAPI descriptions of the decision server. We made it a separate module because
it renders HTML with kotlinx.html, which the rest of the API doesn't need.

<!-- module facts -->
- **Needs**: `rego4k-server-core`. **Leave out**: the other server modules.
- **Used in**: [The modules](/docs/server/#the-modules)

### `rego4k-server-lsp`

This is a **language server** for Rego v1 files. If your editor has a client for the Language Server Protocol (LSP), it
can show you OPA's errors and format your files like `opa fmt`, without an `opa` binary.

<!-- module facts -->
- **Needs**: `rego4k-core`, `rego4k-formatter` and the four builtins modules of OPA's library. **Leave out**: all the
  decision server modules and an `opa` binary.
- **Used in**: [The AST in Kotlin](/why/#the-ast-in-kotlin)

## Command line

### `rego4k-cli-core`

This is the **base of the command line**. Each module in `modules/cli` gives its commands as `Command`s, and `Cli` runs
the one that the user asks for. It reads flags in the same way as pflag, the library that OPA uses.

<!-- module facts -->
- **Needs**: no other module. **Leave out**: all the other modules.
- **Used in**: [Your own command line](/docs/cli/#your-own-command-line)

### `rego4k-cli-opa`

This is the **command line of `opa`**, with rego4k instead of OPA inside. You get `eval`, `check`, `fmt`, `parse`,
`test` and `build`, with OPA's flags, output and exit codes.

<!-- module facts -->
- **Needs**: `rego4k-cli-core`, `rego4k-opa-embedded`, `rego4k-testing-core`, and the builtins that you give to its
  engine. **Leave out**: an `opa` binary and the other command line modules.
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-decision-signing`

This is the **command line of signed decisions**: `sign-decision`, `verify-decision`, `reproduce-decision` and
`sign-input`.

<!-- module facts -->
- **Needs**: `rego4k-cli-core`, `rego4k-signing-signer`, and the builtins that your policies call. **Leave out**: the
  other command line modules.
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-shaking`

This is the **command line of tree shaking**: `shake`. With `--wasm`, it gives the shaken bundle to `opa build -t wasm`.

<!-- module facts -->
- **Needs**: `rego4k-cli-core` and `rego4k-bundles-core`, and an `opa` binary only for `--wasm`. **Leave out**: the
  other command line modules.
- **Used in**: [The command line](/docs/cli/)

### `rego4k-cli-server`

This is the **command line of the decision server**: `run --server`. It has the main flags of `opa run --server`, so
many scripts that start OPA's server can start this one instead.

<!-- module facts -->
- **Needs**: all the server modules, `rego4k-cli-opa`, `rego4k-cli-decision-signing`, and the builtins that your
  policies call. **Leave out**: `rego4k-cli-shaking`.
- **Used in**: [On the command line](/docs/server/#on-the-command-line), [The command line](/docs/cli/)

### `rego4k-cli-full`

This is the **command `rego4k`**: all the commands of `modules/cli`, with OPA's builtins. The build writes it as one
runnable jar, `rego4k.jar`, and a start script.

<!-- module facts -->
- **Needs**: Java 21 or later. The jar holds all its dependencies. **Leave out**: an `opa` binary, except for `shake
  --wasm`.
- **Used in**: [Run it](/docs/cli/#run-it)
