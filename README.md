# rego4k

rego4k is an implementation of [Rego](https://www.openpolicyagent.org/docs/latest/policy-language/), the policy
language of the Open Policy Agent (OPA), in Kotlin. It runs Rego (v1 syntax) in the JVM, with no Go binary, no
sidecar process and no WebAssembly runtime. It passes all 2538 cases of OPA's v1 conformance suite (OPA v1.23.0).

```kotlin
val rego = Rego(Builtins.stdlib + Builtins.yaml)
val policy = rego.compile(mapOf(RegoFileName("authz.rego") to RegoFile(source)))

val input = Jackson.toValue(Jackson.parse(requestBody))        // rego4k-http4k
val allowed = policy.eval("data.authz.allow", input) == Bool.TRUE
```

## Why rego4k exists

OPA is the standard engine for Rego, and it is written in Go. A JVM application has these choices to use it:
- Call an OPA server (a sidecar or a service). This adds a process, a network call and a deployment.
- Run OPA's WebAssembly build in a WebAssembly runtime. This needs a runtime, and the WebAssembly build does not
  include all builtins. The application must supply many of them itself.

rego4k is a third choice: a library that evaluates Rego in the same process, with the same results as OPA.

But the main reason is a different one. We want to see how a policy makes its decision: to step through the Rego,
and to see which part of the input each step examines. OPA's evaluator is not built for that. An engine that we
control, in a language and runtime that we know, is. See [Next](#next).

## Modules

| Module | Artifact | Contents |
|---|---|---|
| [`packages/core`](packages/core/README.md) | `rego4k-core` | Values, the AST, the parser, the compiler, the evaluator and `Rego`. **No builtins.** No dependencies except parser4k. |
| [`packages/builtins/stdlib`](packages/builtins/stdlib/README.md) | `rego4k-builtins-stdlib` | OPA's standard library: `Builtins.stdlib`. |
| [`packages/builtins/yaml`](packages/builtins/yaml/README.md) | `rego4k-builtins-yaml` | The `yaml.*` builtins: `Builtins.yaml`. The only module that uses snakeyaml. |
| [`packages/builtins/re2`](packages/builtins/re2/README.md) | `rego4k-builtins-re2` | The builtins that compile a regex, with RE2 (re2j) as the engine: `Builtins.re2`. The only module that uses re2j. |
| [`packages/http4k`](packages/http4k/README.md) | `rego4k-http4k` | Conversion between the nodes of an http4k `Json` (Jackson, Gson, Moshi, ...) and Values. |
| [`packages/bundles/core`](packages/bundles/core/README.md) | `rego4k-bundles-core` | OPA bundles: read a `.tar.gz` or a directory, write a deterministic `.tar.gz`, and tree shaking (`Bundle.shake`). |
| [`packages/bundles/signing`](packages/bundles/signing/README.md) | `rego4k-bundles-signing` | The verification and the signing of OPA bundles, with the same algorithms and options as OPA. |
| [`.tools/bench`](.tools/bench/README.md) | | The benchmark against native OPA and OPA's WebAssembly build. |
| [`.tools/fuzz`](.tools/fuzz/README.md) | | Differential testing against native OPA, with generated and mutated cases (`./gradlew fuzz`). |
| `.tools/unused-code` | | The check that fails the build if a declaration has no use. |

## Decisions

### The engine has no builtins of its own

Core has no builtins, not even `==` or `+`. In Rego, operators are calls of builtins (`a + b` is `plus(a, b)`),
and the engine treats all of them in the same way. You give an engine its builtins as a `Builtins` value:

```kotlin
Rego(Builtins.stdlib)                                                    // OPA's library
Rego(Builtins.stdlib + Builtin("hello", 1) { args -> Str("hello ${args.str(0)}") })   // and one of your own
Rego(Builtins.of(Builtin("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }))   // only your own
```

The standard library is not privileged. `rego4k-builtins-stdlib` uses only the public API of core. Thus a builtin that you
write can do everything that a standard builtin can do. To change a standard builtin, add one with the same name:
the later builtin replaces the earlier one.

### The results are the same as OPA's

A policy must give the same decision in rego4k and in OPA. Teams test policies with `opa test`, and those tests
must prove something about production. Thus rego4k copies the behaviour of Go and OPA where it is visible to a policy:
- Arithmetic is exact for integers, and copies Go's `big.Float` for other numbers.
- `sprintf` copies Go's `fmt`. The time builtins copy Go's time layouts. The URL builtins copy Go's `net/url`.
- Error messages are OPA's, because builtins show them and the conformance tests examine them.

The conformance suite is the test of this. `./gradlew test` downloads it and runs all of its cases.

### A query result can be reproduced

A policy decides. A test must prove that it decides correctly, and an audit must show why it decided. Both need the
same result each time. Thus each builtin has one of three kinds:

| Kind | What it reads | Examples |
|---|---|---|
| `Pure` | only its arguments | `count`, `sprintf`, `regex.match`, `yaml.unmarshal`. Also `print`, `trace` and `test.sleep`: they write output or wait, but they do not change a result. |
| `ImplicitInput` | its arguments and named seeds | `time.now_ns`, `io.jwt.decode_verify` with no `time` constraint and `crypto.x509.parse_and_verify_certificates` (seed `nowNanos`); `rand.intn`, `uuid.rfc4122`, and `io.jwt.encode_sign` with `ES*` or `PS*` (seed `randomSeed`); the time zone `"Local"` (seed `zoneId`); `opa.runtime` (seed `runtime`) |
| `Impure` | the outside world | `http.send`, `net.lookup_ip_addr` |

A seed is an input like `input` itself. The runtime gives a supplier for each seed, and `BuiltinContext.seeds` calls the
supplier the first time that a builtin asks for the seed. The query gives back the seeds that it used. If a builtin
asks for a seed that has no supplier, the call fails.

A value that comes from a seed depends only on the seed and on the call, not on the order of the calls. For example,
`rand.intn(str, n)` is a hash of (`randomSeed`, `str`, `n`). The order in which the evaluator calls builtins can change
between versions of rego4k, so a random stream would not give the same values again. This also gives OPA's rule: the
same arguments give the same value in one query.

To reproduce the result of a query that calls no `Impure` builtin, store these items:
- the version of the policy, for example the hash of its bundle (see `Bundle.hash`);
- the input, and the data that the query got;
- the seeds that the query used;
- the version of rego4k and of its builtins, because a fix can change a result. The rules of named time zones come
  from the time zone data of the JVM, so its version is a part of the runtime too.

Then the same policy, the same inputs and the same seeds give the same result. As in OPA, each seed is read one time
for each query: all calls of `time.now_ns` in one query give the same value. A policy cannot measure time inside one
query, for example the time of an `http.send`. That is correct: a policy decides, and the application measures.

The kinds are types: `Builtin.Pure`, `Builtin.ImplicitInput` and `Builtin.Impure`. A pure builtin gets a supertype of
`BuiltinContext` that has no seeds, and that can call only other pure builtins. A runtime can declare that it is
reproducible: then it rejects each `Impure` builtin when the builtin is registered. Nothing can stop a builtin that
calls the network on purpose. The kinds prevent mistakes, not malice. See [Next](#next).

### Documents are Values. JSON is at the edge

The engine works on `Value`s: `Null`, `Bool`, `Num` (an exact `BigDecimal`), `Str`, `Arr`, `Obj` and `SetV`.
It does not read the application's JSON. Convert the documents at the edge of the application. `rego4k-http4k` does
this for any http4k `Json`, so the application can keep its JSON library.

`rego4k-http4k` takes advantage of http4k, which already abstracts away the JSON implementations. Thus rego4k supports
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

snakeyaml has a large CVE surface, so only `rego4k-builtins-yaml` uses it. YAML support is the `yaml.*` builtins. Other code
uses `yaml.unmarshal` if the engine has it:
- The parser reads `# METADATA` annotation blocks with it. Without it, a block is a parse error that names
  `rego4k-builtins-yaml`. The annotations do not disappear silently.
- `http.send` decodes YAML responses with it. Without it, the body is not decoded.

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
- `.tools/unused-code` reads the bytecode of the whole build. It fails the build if a declaration has no use in main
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

These policies are small (microseconds for each evaluation), so the fixed cost of each evaluation is the largest part
of the time. The results do not show the performance of large policies. See [.tools/bench/README.md](.tools/bench/README.md) for the method.

## Build

```sh
./gradlew check       # the tests (with the conformance suite), the warnings, and the unused-code check
./gradlew bench       # the benchmark; then build/bench/report.html
```

The build needs JDK 21. `settings.gradle.kts` finds the modules: each directory with a `build.gradle.kts` is a module.
A module build file has only its dependencies. The convention plugins in `gradle/plugins` supply the rest.

## Gaps

These features of OPA are not in rego4k, on purpose:
- **Delta bundles.** In OPA, a delta bundle is
  not a complete bundle: it is a set of changes to the data of a bundle that a running OPA already has. A bundle
  server sends delta bundles to OPA when the data changes often, so that OPA does not download the whole bundle again.
  rego4k is a library, not a server: it has no bundle service and no store of activated bundles. An application that
  uses rego4k loads a complete bundle, and it can change its data before the evaluation. Thus delta bundles have no use
  in rego4k.
- **v0 Rego.** rego4k reads only Rego v1. A bundle with `rego_version: 0` causes a `BundleException`.
- **Deprecated builtins.** rego4k does not have the builtins that OPA marks as deprecated: `any`, `all`, `cast_array`,
  `cast_boolean`, `cast_null`, `cast_object`, `cast_set`, `cast_string`, `set_diff`, `re_match` and `net.cidr_overlap`.
  Use their replacements, for example `true in xs` for `any(xs)`, `a - b` for `set_diff` and `regex.match` for `re_match`.

## Divergences from OPA

In these cases, rego4k gives a different result from OPA, on purpose:
- **Precision of numbers.** OPA computes `round`, `floor`, `ceil`, `abs` and some divisions of large numbers with
  float64, so it loses precision. rego4k computes them exactly. For example, `floor(1e30 + 0.5)` is
  `1000000000000000000024696061952` in OPA and `1e30` in rego4k. The two results differ only for numbers of more than
  about 15 significant digits.
- **Regex with `java.util.regex`.** OPA uses Go's RE2 engine. `Builtins.stdlib` uses `java.util.regex`, because it
  has no dependencies. Its syntax, its semantics and its running time are different from RE2. For example, it
  accepts `(?=a)`, it rejects `[[:alpha:]]`, its `$` also matches before a final `\n`, and it backtracks:
  `^(.*a){12}$` does not finish in 60 s on an input of 53 characters. OPA takes 10 ms. For OPA's behaviour, use
  `rego4k-builtins-re2`: `Rego(Builtins.stdlib + Builtins.re2)`. See its [README](packages/builtins/re2/README.md).
- **A rule and base data at the same path.** OPA rejects this at compile time, for example `x := 1` in `package p`
  with the data `{"p": {"x": 5}}`. rego4k gets the data only when it evaluates a query, so it does not reject it. The
  base data wins: `data.p.x` is 5. If you want OPA's behaviour, do not give base data and rules at the same path.

## Next

1. **Rename `.tools` to `verification`.** The fuzz gate against OPA, the benchmark and the check for unused code are a
   critical part of the project, so their directory must be visible, with no leading dot. The benchmark goes to
   `verification/benchmark`. Change the paths in `settings.gradle.kts`, the convention plugins, `.githooks`, `AGENTS.md`
   and `HANDOFF.md`.
2. **Performance thresholds.** Give the benchmark target thresholds, for example the median time of each case group
   against native OPA, and fail when rego4k gets slower than a threshold. Then a change cannot make rego4k slower
   without a decision. The build of each push runs a small benchmark that finds only large changes. The full benchmark
   (about 20 minutes) runs each night.
3. **A GitHub Actions build.** Run all the checks for each push and pull request: `./gradlew check` (with the OPA
   conformance suite and the cases of rego4k), the fuzz gate, and the benchmark with its thresholds. Run the long
   fuzz run with a new seed each night.
4. **The builtins of a shaken bundle.** `Bundle.shake` keeps only the rules that an entrypoint can reach. It could also
   list the builtins that those rules call, so that an engine gets only those builtins.
5. **`http.send` on an http4k `HttpHandler`.** A replacement for the `http.send` builtin in `rego4k-http4k`, that sends
   each request to an `HttpHandler` that the application gives. A test can then give an in-memory handler, so a policy
   that calls `http.send` runs in the same process with no network. A production engine can give an http4k client,
   with its own filters for authentication, time-outs and metrics. Because a later builtin replaces an earlier one
   with the same name, the application adds it after `Builtins.stdlib`.
6. **Pure, implicit-input and impure builtins.** See "A query result can be reproduced".
   - Make the three kinds types: `Builtin.Pure`, `Builtin.ImplicitInput` (with the names of the seeds that it needs)
     and `Builtin.Impure`. Give each builtin of `Builtins.stdlib` its kind. A pure builtin gets a supertype of
     `BuiltinContext` that has no seeds and can call only pure builtins.
   - Give `Rego` the suppliers of the seeds, with defaults for production: `nowNanos` from `InstantSource.system()`,
     `randomSeed` from `SecureRandom`, `zoneId` from the host, and `runtime`. A query gives back the seeds that it used.
     A replay gives the stored seeds.
   - Derive each random value from the seed and the call, not from a stream. For ECDSA, derive the nonce from the seed
     and the message, as in RFC 6979.
   - Add a reproducible mode to `Rego`, which rejects `Impure` builtins.
   - Today `BuiltinContext` reads `System.currentTimeMillis()`, `rand.intn` uses `ThreadLocalRandom`, and
     `crypto.x509.parse_and_verify_certificates` reads the JVM clock directly, so it ignores the time of the query.
   - Check if `json.verify_schema` and `json.match_schema` fetch remote schemas. OPA marks them as non-deterministic
     for that reason. If rego4k never fetches, they are pure.
7. **A language server (LSP).** Diagnostics from the parser and the compiler, go-to-definition, references and hover
   for rules, imports and builtins. The AST has a source span (start and end offsets) for each rule, import and package
   declaration. The LSP will also need spans for expressions and terms.
8. **The main event: a policy debugger in the browser.** It steps through the Rego as the evaluator evaluates it.
   At each step it highlights the part of the input JSON that the step examines, and it renders the output document
   as the rules make it, live.

The design of the evaluator is for this. It is a continuation-passing evaluator over an environment with an undo trail.
Each step (an expression, a unification, a ref into the input, a rule value) is a separate call. Thus a tracer can
record each step, the bindings at that step, and the path in the input that the step reads.
