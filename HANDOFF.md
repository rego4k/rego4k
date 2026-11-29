# rego4k — session handoff

Read this first if you're picking the work up in a new session (e.g. inside the devcontainer).

## Goal
Idiomatic Kotlin Rego (OPA v1 syntax) library.
- **Parser:** parser4k (`dev.forkhandles:parser4k`), not ANTLR. The user knows the parser4k author well
  and has a fork at `git@github.com:savagematt/forkhandles.git`. Put upstreamable parser4k features
  there, one branch each, instead of working around gaps.
- **JSON:** pluggable through http4k's `Json<NODE>` (`http4k-format-core`). Users pick Jackson, Gson, Moshi, etc.
- **Scope (user decision):** execute the **core language** and make **builtins easy to add in Kotlin**.
  Passing the whole OPA suite is *not* a goal. Heavy builtin areas (JWT, X.509/crypto, GraphQL,
  JSON Schema, net.cidr, time, uuid, AWS providers, rego.metadata/parse_module) get an exclusion list
  in the conformance harness. Don't add crypto or GraphQL dependencies.
- Root package is `rego4k` (not `dev.rego4k`). The project directory is still named `ukaz`.

## Conformance suite
- `./gradlew test` runs `fetchOpaTests`. That task downloads the OPA `$opaVersion` (gradle.properties,
  currently v1.23.0) tarball from codeload.github.com and extracts `v1/test/cases/testdata/v1` into
  `<module>/build/opa-tests/<version>`.
- It has 2,530 cases across about 150 dirs. Each YAML file holds a `cases:` list with these fields:
  `note, query, modules[], data, input, input_term, want_result (list of binding maps), want_error_code,
  want_error (substring), strict_error, sort_bindings, ignore_generated_vars, env`.
- Semantics come from OPA's `v1/topdown/exported_test.go`:
  - Results are compared as a **set** of binding objects.
  - `sort_bindings` sorts array binding values before comparing.
  - `ignore_generated_vars` drops bindings whose names start with `__localq`. Query `:=` and `some`
    vars are renamed to `__localqN__`, as OPA does.
  - Modules must compile (OPA uses MustCompile), so no test expects a compile error.
  - Builtin errors become **undefined** unless `strict_error`. In strict mode the code is
    `eval_builtin_error`, or `eval_type_error` for operand type errors, and the message is
    `"<name>: <msg>"`. Conflicts (`eval_conflict_error`) always raise.

## Status (2026-11-27)
- **Goal updated by the user:** finish the parser, then make the *full* OPA suite pass (the exclusion list
  is empty). JDK crypto is fine; still no third-party crypto/GraphQL dependencies.
- `./gradlew test` is green: **all 2538 OPA v1.23.0 cases pass** (~3s), plus `RegoApiTest` (Jackson/Gson/Moshi
  round trips and a custom builtin). Each run writes `packages/builtins/build/opa-report.tsv` (`PASS|FAIL <file#idx> <note> <detail>`).
- Debug helpers: `./gradlew -q opaCase -Pnote='<regex on note>'` (compiled rules + failure for matching cases),
  `./gradlew -q regoEval -Pq='<query>'` (evaluate a query, strict errors).
- `snakeyaml-engine` is now an `implementation` dependency (yaml.* builtins and `# METADATA` annotations).
- Builtins that are deliberately partial ports (pass the suite, but not complete re-implementations):
  graphql.* (gqlparser's parser is complete; validation implements the core rules only), json.match_schema
  (common keywords), strings.render_template (text/template subset), http.send (no TLS/caching options),
  rego.parse_module (AST JSON for the common node types), x509 output (the fields tests use).
- Not done yet: parser4k upstream branches (see the list at the end), README/docs, publishing.

## Layout
Gradle modules, discovered by `settings.gradle.kts` (any directory with a `build.gradle.kts`, named after
the directory). Module build files hold only dependencies; plugins, naming and tasks come from the
convention plugins in `gradle/plugins` (`library`, and `bench` for the benchmark). Versions are in
`gradle/libs.versions.toml`.
- `packages/core` (`rego4k-core`): Values, AST, parser, compiler, evaluator, `Rego`/`RegoEngine`, JSON/YAML
  encoding (`rego4k.encoding`). **Ships with no builtins**: even `==` and `+` are builtins, registered with
  `builtins(...)`/`builtin(...)`; the evaluator itself handles only `=`, `:=`, `print` and `rego.metadata.*`.
- `packages/builtins` (`rego4k-builtins`): OPA's standard library, `StandardBuiltins.all`, written against
  core's public API only (no privileged access, so user builtins can do anything it does). Holds the
  conformance tests, which need both.
- `bench`: the benchmark (below).

In `packages/core/src/main/kotlin/rego4k` and `packages/builtins/src/main/kotlin/rego4k`:
- `parse/RegoParser.kt`: parser4k grammar. Keywords may start refs (`not.foo`), `contains(` is a call,
  and `and`/`or`/`not { }` are enabled by `import future.keywords.and|or|not` or `import rego.v2`.
- `compile/Compiler.kt`: name resolution, scoping (nested-scope locals get unique `name$N` names),
  safety reordering, RuleNode tree. Non-pattern function args are lifted into body equalities.
- `eval/Evaluator.kt`: CPS evaluator over a mutable Env with undo. `Ctx` holds input/with-overrides/caches.
  Virtual docs are leaf-aware trees (rule values are opaque leaves; sets merge). Base data wins over
  rules at the same path. Packages and the parents of functions exist as `{}`.
- `builtins/*`: the standard library. GoFloat emulates big.Float for arithmetic, GoFmt does sprintf,
  GoTime does Go time layouts, GoUrl ports net/url.Parse.
- `Rego.kt`: public API (`Rego(json) { builtins(StandardBuiltins.all); builtin(...) }.compile(...).query(...)`)
  plus `RegoEngine(builtins)` on Values.
  `Compiled.prepare(query)` parses and compiles a query once for repeated `eval` (like OPA's PrepareForEval).
- `bench/`: performance comparison against OPA wasm (on GraalWasm) and native OPA over the
  conformance suite, with an HTML report. See `bench/README.md`. Tools live in `.bench-tools/` (ignored).

## Evaluator design notes (implemented)
- **CPS over a mutable env with undo.** `evalBody(body, i, ctx, env, k: () -> Boolean)` and
  `evalTerm(t, ctx, env, k: (Value) -> Boolean)`. Returning false stops enumeration, which is used
  by `not`, `every` and existence checks.
- **`Ctx`** holds: input, data overrides (path → value), function overrides (name → value or
  function), and a doc-value cache. `with` creates a child Ctx. The continuation (the rest of the
  body) still runs in the *original* ctx.
- **Data refs** walk the RuleNode tree and the base data together. Once a node has rules, or the
  path ends, compute `docValue(prefix)`: base data merged with the rule values and the child-node
  values, with overrides patched in, cached per ctx. Then walk the rest of the path generatively:
  an unbound var enumerates keys, and a pattern unifies against keys.
- **Rule values:**
  - Complete rules: all solutions must agree, otherwise conflict. Fall back to `default`.
  - Ref-head and suffix rules build nested objects; duplicate keys with different values conflict.
  - `contains` rules build sets.
  - Partial set or object rules with no solutions are an empty collection.
  - `else` is tried only when the body has no solution.
  - Functions are not part of the document.
- **Functions:** unify the arg patterns, collect the distinct outputs (more than one is a conflict),
  fall back to the default function, cache per (path, args). An extra arg is an output that gets
  unified.
- **Unification:** if one side is evaluable, evaluate it and pattern-match the other side.
  Otherwise unify arrays or objects element-wise with deferral.
- **`every`:** an undefined or non-collection domain makes the expression fail (see the
  every/*.yaml cases).
- **Builtin API (public):** `Builtin(name, arity) { ctx, args -> Value? }`, plus a generative
  variant for `walk`. `BuiltinException` and `OperandTypeException` live in `RegoException.kt`.
- **Arithmetic must match OPA exactly** (see `v1/topdown/arithmetic.go`):
  - Int ops are exact.
  - Division is exact only when the divisor divides the dividend; otherwise it's a big.Float
    quotient. Go's big.Float uses a 64-bit mantissa (from SetString) and prints with `Text('g', -1)`.
  - `%` works on integers only, including integral floats. Its errors are "modulo by zero" and
    "modulo on floating-point number".
  - Divide-by-zero error text: "divide by zero".
  - `round` rounds half away from zero.

## Then
1. Public API in `rego4k/Rego.kt`: `Rego(json: Json<NODE>) { builtin(...) }`, then
   `.compile(modules)`, then `.query(q, input, data)` returning `List<Map<String, NODE>>`, plus
   `Rego.format`.
2. A conformance JUnit dynamic-test harness: YAML → Value directly, with an exclusion list.
3. Core builtins: aggregates, strings, sets, objects, arrays, types, casts, json/base64/hex/url,
   regex, glob, bits, units, walk, semver.
4. Tests showing JSON pluggability with Jackson, Gson and Moshi, and a test for a custom builtin.
5. parser4k upstream candidates:
   - `inOrder` with more than 8 parsers
   - furthest-failure position and expected-token tracking for error messages
   - memoisation helpers (array, set and object literals currently parse their first element twice)
