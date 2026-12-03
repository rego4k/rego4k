# Use rego4k in an existing application

This guide puts rego4k in a JVM service that calls OPA today, for example an OPA sidecar. The service then evaluates
the same policies in its own process. The policies, the input and the results stay the same: rego4k passes all 2538
cases of OPA's v1 conformance suite (OPA v1.23.0).

Each block of code on this page runs in a test of the site, `LibraryGuideTest`.

## Add the dependencies

Add the BOM, the core and the builtins. `rego4k-builtins-stdlib-pure` holds the pure builtins of OPA's standard
library. Add `rego4k-http4k-json` only if you want to convert the JSON of an http4k `Json` to the values of rego4k.

```gradle library-build-file
```

Each module is a module that you choose. To read the time, add `rego4k-builtins-stdlib-provided`. For `http.send`,
add `rego4k-builtins-stdlib-impure`. For the `yaml.*` builtins and `# METADATA` blocks, add `rego4k-builtins-yaml`.
See [Builtins: pure, provided and impure](/builtins/) and [Modules](/modules/).

## Compile the policy one time

This is the policy of the guides, `authz.rego`. An admin can do anything, and a viewer can read:

```rego guide-policy
```

Make one `Rego` and compile the modules when the application starts. A `Rego` is the engine: its builtins, its
parser, its compiler and its evaluator. Use the same `Rego` and the same compiled policy for all the requests. Do not
make them again for each request.

```kotlin library-compile
```

`policies` is the directory of your policies. `RegoFileName` and `RegoFile` are two types, so a call cannot exchange
the name and the source of a module by mistake.

If your policies are an OPA bundle, read the bundle. `Bundle` is in `rego4k-bundles-core`:

```kotlin library-bundle
```

Give `data` to each query, as the `data` parameter of `allowed`, `eval` or `result`.

## Convert the input

The engine works on `Value`s: `Null`, `Bool`, `Num` (an exact `BigDecimal`), `Str`, `Arr`, `Obj` and `SetV`. It does
not read the JSON of the application. Convert the input at the edge. With `rego4k-http4k-json`, any http4k `Json` can
do it, for example Jackson, Gson or Moshi:

```kotlin library-input
```

You can also make the values in Kotlin:

```kotlin library-values
```

## Evaluate a decision

`allowed` is true only when the value of the query is `true`, as `ResultSet.Allowed()` is in OPA's Go API. Use `eval`
for any other value. `eval` gives null when the value is undefined.

```kotlin library-decide
```

Do not count the solutions of `query`: as in OPA, a decision whose value is `false` still gives one solution.

To evaluate the same query on each request, prepare it once:

```kotlin library-prepare
```

## Errors

A parse error, a compile error and an error of an evaluation are a `RegoException`, with the codes and the messages
of OPA. A builtin error makes the value undefined, as in OPA. To get the error, give `strictBuiltinErrors = true` to
`Prepared.result`.

```kotlin library-errors
```

## Keep the compiled policies in a cache

An application that compiles the same modules again, for example on each reload of a bundle, can give the engine a
`RegoCache`. The cache keys a policy by a SHA-256 hash of its modules, its parser and its compiler. When the cache is
over its limits, it removes the policy that was used least recently.

```kotlin library-cache
```

By default, a `Rego` keeps nothing (`RegoCache.NONE`).

## Next steps

- [Test your Rego with JUnit](/guides/junit/): run the Rego tests of the policies in the build of the application.
- [Build a decision server](/guides/server/): if other services call your policies over HTTP.
- [Hackable, composable, pluggable](/why/#hackable-composable-pluggable): replace or decorate a part of the engine.
- The README of [`rego4k-core`](modules/core/README.md) tells all of the API of the engine.
