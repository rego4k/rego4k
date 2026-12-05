# Why rego4k

[OPA](https://www.openpolicyagent.org) is the standard engine for Rego, but it's written in Go. That leaves a JVM
application with two options:

- **Call an OPA server**, either as a sidecar or as a service. This adds a process, a network call and a deployment.
- **Run OPA's WebAssembly build** inside your application. This needs a WebAssembly runtime, and the build doesn't
  include all the builtins, so you have to supply many of them yourself.

rego4k is a third option: a **library** that evaluates Rego in the same process, with the **same results as OPA**.

And once the engine is a library in a language you know, you can do much more with it than evaluate policies. That's
what the rest of this page is about.

## A step-through debugger for policies

When a policy makes a decision you didn't expect, you want to step through the Rego and see which part of the input each
step looks at.

[Regal](https://openpolicyagent.org/projects/regal/debug-adapter), the linter and language server for Rego, already does
this in your editor. [`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) does it in the browser, and it
can run inside your own application, behind your login.

You can see the part of the **input** that each step reads, and watch the rules build up the **output**. You can also
**step back**, which helps when you've just gone past the interesting bit.

There's an example for you to try in [The debugger and the demo](/guides/debugger/#step-through-a-policy).

## A small attack surface

The OPA 1.23.0 binary contains the Go standard library and **84 Go modules**, such as gRPC, Protocol Buffers, ORAS,
Prometheus and about 30 OpenTelemetry modules. (You can list them with `go version -m opa`.) A **CVE** in any of them
raises an alert for the image of your application.

For example, OPA [v0.47.2](https://github.com/open-policy-agent/opa/releases/tag/v0.47.2) was a release only to update
`golang.org/x/net` for [CVE-2022-41717](https://nvd.nist.gov/vuln/detail/CVE-2022-41717). OPA has had CVEs of its own
too, such as [CVE-2025-46569](https://nvd.nist.gov/vuln/detail/CVE-2025-46569) in its server and
[CVE-2024-8260](https://nvd.nist.gov/vuln/detail/CVE-2024-8260) on Windows.

We keep our dependencies to a minimum, so that you get fewer of these alerts.

[`rego4k-core`](/docs/modules/#rego4k-core) depends only on the Kotlin standard library,
[parser4k](https://github.com/fork-handles/forkhandles/tree/trunk/parser4k) and
[tuples4k](https://github.com/fork-handles/forkhandles/tree/trunk/tuples4k). Together, the last two are about 1070 lines
of Kotlin in 24 files, with no other dependencies. Most of tuples4k is generated tuple types, so you can read all of it
in an hour.

OPA's standard library, bundles, bundle signing and signed decisions add **no external dependency** at all. They use the
JDK instead, for example for the cryptography.

Some things do need a library. Those are always in a module that you choose to add:

- **YAML:** [`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml) uses
  [snakeyaml-engine](https://bitbucket.org/snakeyaml/snakeyaml-engine), because the JDK has no YAML parser. You need it
  for OPA's `yaml.*` builtins, YAML data files in bundles and `# METADATA` blocks.
- **OPA's regexes:** [`rego4k-builtins-re2`](/docs/modules/#rego4k-builtins-re2) uses
  [re2j](https://github.com/google/re2j), Google's port of RE2 to Java. It gives OPA's syntax and results, in a time
  that grows linearly with the input. If you'd rather do without it, `JavaRegexEngine` uses `java.util.regex`, which
  [differs from RE2](/divergences/#regex-with-javautilregex).
- **HTTP:** the decision server, the debugger, [`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) and
  [`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send) use [http4k](https://www.http4k.org), an
  HTTP toolkit for Kotlin. We chose it because it has few dependencies and a very good record of CVEs.
- **OpenAPI:** the server and the debugger describe their routes with http4k's OpenAPI module and
  [Kondor](https://github.com/uberto/kondor-json), a small JSON library that depends only on the Kotlin standard
  library. We didn't use Jackson, because it has many modules and a long record of CVEs.
- **Web pages:** the debugger renders its HTML with [kotlinx.html](https://github.com/Kotlin/kotlinx.html), which
  depends only on the Kotlin standard library, and the descriptions of its examples with
  [commonmark-java](https://github.com/commonmark/commonmark-java). In the browser it uses
  [Datastar](https://data-star.dev) and a few small web components, which it serves from its own module.
- **API docs:** [`rego4k-server-docs`](/docs/modules/#rego4k-server-docs) uses kotlinx.html and no JavaScript. With
  Swagger UI or Redoc, you'd need a CDN or a webjar with more than 1 MB of JavaScript.
- **Editors:** [`rego4k-server-lsp`](/docs/modules/#rego4k-server-lsp) uses
  [lsp4j](https://github.com/eclipse-lsp4j/lsp4j), the Eclipse implementation of the Language Server Protocol, for the
  messages between your editor and the language server.

We also **lock our dependencies**. Each module has a `gradle.lockfile` that pins the version of everything it uses,
including transitive dependencies, Gradle plugins and build tools. So we can't pick up a new version by accident,
because it takes a commit. If something isn't locked, the build fails.

## The AST in Kotlin

rego4k parses and compiles Rego to **typed Kotlin data**. This makes it easy to write your own **static analysis**, for
example to find the rules that read a part of the input, or to check a policy against your team's conventions.

We built a **language server**, [`rego4k-server-lsp`](/docs/modules/#rego4k-server-lsp), on the same AST.

## Hackable, composable, pluggable

We want to give you a toolkit that can solve problems we didn't anticipate. So you need to be able to take rego4k apart,
replace some of the pieces, and put it back together in ways that we haven't thought of.

That's why each component is an **interface**, even when we only have one implementation: `Rego`, the `Parser`, the
`Compiler`, the `TypeChecker`, the `Evaluator`, the `RegoCache` and so on. `Rego` gets its parts by **constructor
injection**, so you can replace or decorate any of them and still have a working system:

```kotlin replaceable-parts
```

We also **hide very little**. We only make something private if it would be dangerous to use it from outside.

Some parts can change in any release, and we mark those with `@Rego4kVolatile`. You're welcome to use them, but you have
to opt in with `@OptIn(Rego4kVolatile::class)`, so that you know you depend on them.

If you like this way of designing software, have a look at [CUPID](https://dannorth.net/blog/cupid-for-joyful-coding/).
We try to stick to its properties.

## Tree shaking

It's common for teams to **share Rego**. A `lib` directory holds the rules for roles, change windows and requests, and
all of it goes into the bundle of every service. The `authz/allow` decision of one service might use **10%** of those
rules, but the other **90%** are in its bundle too.

That makes life harder for anyone who has to understand, review or audit the policy, because they have to work out which
rules the decision can reach.

**`Bundle.shake`** does that work for them. It follows the references from each entrypoint, and makes a bundle with only
the rules and the data that the entrypoints can reach:

```rego why-lib-roles
```

```kotlin shake
```

This also keeps the **hash** of the bundle stable. Many systems look at the hash to decide whether a policy has changed,
and then start a deployment or clear a cache of decisions. If every bundle contains the whole `lib` directory, a change
to any shared rule does this to every service, even the ones that never read that rule.

A shaken bundle only has the **source text of the reachable rules**, so its hash only changes when an entrypoint could
behave differently. The one exception is the `.manifest`, which stays as it is. If you change that, you change the hash.

`Bundle.shake` also **lists the builtins** that the remaining rules call. If you give your engine only those, the policy
can't call a builtin that its entrypoints don't use, like `http.send`. See
[`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core).

If you'd like to see what will disappear before you deploy, **`Bundle.shakeDryRun`** lists the lines of each file that
the shaken bundle keeps, deletes and adds. [`rego4k-server-shaking`](/docs/modules/#rego4k-server-shaking) shows this as
JSON, or as a page with the deleted lines struck through. The demo links to that page from each policy.

By default, a shaken bundle has **no wasm modules**, because rego4k can't compile Rego to WebAssembly. But OPA can. If
you need wasm, pass a `WasmBuilding` such as `Opa.cli()`, and OPA will build new modules from the shaken Rego. See
[`rego4k-opa-core`](/docs/modules/#rego4k-opa-core).

## A choice of deterministic policies

If you evaluate a policy again in six months, will you get the same answer? That depends on the builtins it calls. In
rego4k, each builtin has one of three kinds:

| Kind | Its result depends on | Examples | Can a query give the same result again? |
|---|---|---|---|
| `Builtin.Pure` | its arguments only | `count`, `sprintf`, `regex.match` | Yes, always. |
| `Builtin.Provided` | its arguments, and a value that the runtime gives to the query | `time.now_ns`, `time.date` with a zone, `opa.runtime` | Yes, if the query gets the same value again. rego4k records each provided value that the query reads, for example the time and the version of the time zone data, so that it can give it again. |
| `Builtin.Impure` | something outside the query: randomness or the network | `rand.intn`, `http.send`, `uuid.rfc4122` | Only with a record of its calls. A new call can give a new random value, and a server can answer differently tomorrow, so a signed decision can hold what each call gave. |

You can choose to allow only policies whose results can be **reproduced**. A **pure `Rego`** accepts pure and provided
builtins, and rejects the impure ones. See [A query result can be
reproduced](/builtins/#a-query-result-can-be-reproduced).

## Signed decisions

If another system acts on the decisions of your policy, it needs a reason to trust them.

[`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) **signs the output** of a query, along with the hashes
of the policy, the input and the data. The result is an [in-toto](https://in-toto.io/) statement, which
[cosign](https://docs.sigstore.dev/cosign/), the signing tool of the Sigstore project, can verify.

The signature also covers the **provided values** that the query read, like the time. So the other system can evaluate
the query again with the same values, and check the answer for itself.

[`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) adds a **route** to the decision server that signs each
decision for the principal of the caller. The receiver only needs the **certificate of an authority** to verify it.

## `http.send` in memory

In a Rego test, OPA lets you mock `http.send` with the keyword `with`. But if you want to test the real call, it needs a
server, a free port and the network. Those tests are slow, and they can fail for reasons that have nothing to do with
the policy.

[`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send) sends each request to an http4k
**`HttpHandler`** instead. In a test, that can be a **function in memory**, so nothing else needs to be running:

```kotlin http-send-in-memory
```

In **production**, give the same policy an HTTP client, with your own filters for timeouts, retries and authentication.

## Deterministic bundles

If rego4k writes the same bundle twice, you get the **same bytes**. `Bundle.hash` can also leave out the **revision**,
so you only need to deploy when the behaviour could have changed.

## Rego tests in the build of the application

Teams usually run their **Rego tests** with `opa test`. rego4k runs the same tests **without the `opa` binary**, with
the same outcomes and the same text. See [`rego4k-testing-core`](/docs/modules/#rego4k-testing-core).

With [`rego4k-testing-junit`](/docs/modules/#rego4k-testing-junit), each Rego test is also a **JUnit test**, so Gradle
and your IDE show it right next to your Kotlin tests:

```kotlin junit-policies
```

If you prefer the command line, `just test-rego <path>` runs the tests with `rego4k test`, which gives the text and the
exit codes of `opa test`. We compare the two on **26 directories** of policies.

## A command line like `opa`

`rego4k` is the command line of `opa`, with rego4k instead of OPA inside. It has `eval`, `check`, `fmt`, `parse`, `test`
and `build`, with OPA's **flags, output and exit codes**. It's **one jar**, so it runs anywhere that has a JVM.

```sh
just cli
rego4k eval -d policies -i input.json -f pretty data.authz.allow
```

This means that scripts, CI steps and pre-commit hooks that call `opa fmt` or `opa check` can call `rego4k` instead.
Some of OPA's flags aren't supported yet. If you use one of those, the command fails, so it can't quietly do something
else.

We run the same command lines through `opa` and `rego4k`, and **compare** the output and the exit codes. See
[`modules/cli`](modules/cli/README.md) and [`modules/cli/opa`](modules/cli/opa/README.md).

The same jar also has commands for the things that only rego4k does:

```sh
rego4k run --server -b bundle.tar.gz --with-debugger --with-shaking      # the decision server, as `opa run --server`
rego4k shake -e authz/allow --wasm -o shaken.tar.gz bundle.tar.gz         # tree shaking, then `opa build -t wasm`
rego4k sign-decision -b bundle.tar.gz -i input.json --signing-key leaf.key --signing-algorithm ES256 authz/allow
rego4k verify-decision --trusted-authority root.pem --trusted-algorithm ES256 decision.json
```

See [`modules/cli/server`](modules/cli/server/README.md), [`modules/cli/shaking`](modules/cli/shaking/README.md) and
[`modules/cli/decision-signing`](modules/cli/decision-signing/README.md).

## Partial evaluation, for data filtering

Imagine that you want to show Alice all the documents she can read. You could fetch every document, and ask the policy
about each one. But if she can only read a few of them, this is a waste. It would be much better to let the database do
the filtering.

`Rego.Policy.partial` can help. It evaluates a query with **unknown documents**, as `opa eval --partial` does, and gives
you the conditions on those documents that make the query true. You can turn these into a **filter of a database
query**.

This is the data-filtering example of OPA's documentation, with `input.document` unknown:

```rego why-data-filtering
```

```kotlin partial-evaluation
```

You get two **residual queries**, `"alice" = input.document.owner` and `input.document.public = true`, as OPA's AST
JSON. Residual queries can also refer to **support modules**, but these two don't need any.

The partial evaluator is a port of OPA's, so that the residual queries are OPA's too. It type-checks them as OPA does,
and it has OPA's options: `PartialOptions(disableInlining, shallowInlining, nondeterministicBuiltins)`.

You can also use it from:

- the command line: `rego4k eval --partial -u input.document`, with the flags `--disable-inlining`, `--shallow-inlining`
  and `--nondeterminstic-builtins` of `opa eval`
- the decision server: `POST /v1/compile`, OPA's Compile API
- code that works with both OPA and rego4k: `Toolchain.embedded` implements the capability `PartialEvaluation`

We compare the JSON with `opa eval --partial` on our own policies, and on each case of OPA's conformance suite with
`input` unknown. In **2174 of the 2193** cases, the JSON is the same. [Partial
evaluation](/divergences/#partial-evaluation) explains the other cases.

## No limits from the stack

A long body, a deep rule chain or a deep document doesn't overflow the **stack**, and there's **no limit on the depth**
of JSON or YAML. See [Divergences from OPA](/divergences/).
