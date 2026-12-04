# Use rego4k in an existing application

This guide puts rego4k in a JVM service that calls [OPA](https://www.openpolicyagent.org) today, for example an OPA sidecar. The service then evaluates
the same policies in its own process.

The **policies**, the **input** and the **results** stay the same: rego4k passes all 2538 cases of OPA's v1
conformance suite (OPA v1.23.0).

Each block of Kotlin on this page is a part of a complete program in
[`site/examples`](site/examples/src/main/kotlin/rego4k/examples/library), and the test `LibraryGuideTest` runs it.

## Add the dependencies

Add the BOM, the core and the builtins:

- [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure) holds the **pure builtins** of OPA's standard library.
- Add [`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) only if you want to convert the JSON of an [http4k](https://www.http4k.org/) `Json` to
  the values of rego4k. http4k is a Kotlin library for HTTP.

```gradle library-build-file
```

Each module is a module that you choose:

- To read the **time**, add [`rego4k-builtins-stdlib-provided`](/docs/modules/#rego4k-builtins-stdlib-provided).
- For **`http.send`**, add [`rego4k-builtins-stdlib-impure`](/docs/modules/#rego4k-builtins-stdlib-impure).
- For the **`yaml.*` builtins** and **`# METADATA` blocks**, add [`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml).

See [Builtins: pure, provided and impure](/builtins/) and [Modules](/modules/).

## Compile the policy one time

This is the policy of the guides, `authz.rego`. An **admin** can do anything, and a **viewer** can read:

```rego guide-policy
```

Make one `Rego` and compile the modules when the application starts. A **`Rego`** is the engine: its builtins, its
parser, its compiler and its evaluator. `Rego.standard(Re2Engine)` gives a new engine with the pure builtins of OPA's
standard library.

Use the **same compiled policy** for all the requests. Do not compile it again for each request.

```kotlin library-compile
```

**`policies`** is the `Path` of the directory of your policies. Each `.rego` file below it is a module, and the name
of the module is its path, as in `opa eval -d policies`.

- To compile **one file**, give its path.
- To compile **text**, give the name and the text of each module:
  `rego.compile(RegoFileName("authz.rego") to RegoFile(source))`.

`RegoFileName` and `RegoFile` are two types, so a call cannot exchange the name and the source of a module by
mistake.

For **other builtins or parts**, use `Rego(...)` with named arguments, for example
`Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, clock = clock)`.

If your policies are an **OPA bundle**, read the bundle. `Bundle` is in [`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core):

```kotlin library-bundle
```

Give **`data`** to each query, as the `data` parameter of `allowed`, `eval` or `result`.

## Convert the input

The engine works on **`Value`s**: `Null`, `Bool`, `Num` (an exact `BigDecimal`), `Str`, `Arr`, `Obj` and `SetV`. It
does not read the JSON of the application.

Convert the input **at the edge**. With [`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json), any http4k `Json` can do it, for example Moshi or
Kondor. `parseValue` reads JSON text, and `toValue` converts a JSON node:

```kotlin library-input
```

You can also make the values from **Kotlin data**. `Value.of` converts maps, lists, sets, strings, numbers, booleans
and `null`. `Value.of` with **pairs** makes an object from its entries:

```kotlin library-values
```

## Evaluate a decision

- **`allowed`** is true only when the value of the query is `true`, as `ResultSet.Allowed()` is in OPA's Go API.
- Use **`eval`** for any other value. `eval` gives null when the value is undefined.
- **`toKotlin`** gives the Kotlin data of a value: a set of Rego is a `Set`, and a number is an exact `BigDecimal`.

```kotlin library-decide
```

Do not **count the solutions** of `query`: as in OPA, a decision whose value is `false` still gives one solution.

To evaluate the same query on each request, **prepare it once**, for example in a property of the class that
evaluates it:

```kotlin library-prepare
```

## Errors

A **parse error**, a **compile error** and an **error of an evaluation** are a `RegoException`, with the codes and the
messages of OPA.

A **builtin error** makes the value undefined, as in OPA. To get the error, give `strictBuiltinErrors = true` to
`Prepared.result`.

```kotlin library-errors
```

## Keep the compiled policies in a cache

An application that compiles the same modules again, for example on each reload of a bundle, can give the engine a
**`RegoCache`**.

- The cache **keys** a policy by a SHA-256 hash of its modules, its parser and its compiler.
- When the cache is **over its limits**, it removes the policy that was used least recently.

```kotlin library-cache
```

By default, a `Rego` keeps nothing (`RegoCache.NONE`).

## Next steps

- [Test your Rego with JUnit](/guides/junit/): run the Rego tests of the policies in the build of the application.
- [Build a decision server](/guides/server/): if other services call your policies over HTTP.
- [Hackable, composable, pluggable](/why/#hackable-composable-pluggable): replace or decorate a part of the engine.
- The README of [`rego4k-core`](/docs/modules/#rego4k-core) describes all of the API of the engine.
