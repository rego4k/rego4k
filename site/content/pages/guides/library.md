# Use rego4k in an existing application

If your JVM service calls [OPA](https://www.openpolicyagent.org) today, for example in a sidecar, you can evaluate the
same policies inside the service instead. This guide shows you how.

Your policies, your input and the results all stay the same. rego4k passes all 2538 cases of OPA's v1 conformance suite
(OPA v1.23.0).

The Kotlin on this page comes from [a complete program](site/examples/src/main/kotlin/rego4k/examples/library).

## Add the dependencies

You'll need the BOM, the core and some builtins. The **pure builtins** of OPA's standard library are in
[`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure).

```gradle library-build-file
```

[`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) is only there to convert JSON to the values of rego4k. It works
with any `Json` from [http4k](https://www.http4k.org/), a Kotlin library for HTTP. Leave it out if you don't need it.

Some builtins are in their own modules, so you only add them if your policies use them:

- To read the **time**, add [`rego4k-builtins-stdlib-provided`](/docs/modules/#rego4k-builtins-stdlib-provided).
- For **`http.send`**, add [`rego4k-builtins-stdlib-impure`](/docs/modules/#rego4k-builtins-stdlib-impure).
- For the **`yaml.*` builtins** and **`# METADATA` blocks**, add [`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml).

[Builtins: pure, provided and impure](/builtins/) explains the difference between them, and [Modules](/modules/) lists
everything else you can add.

## Compile the policy one time

All the guides use the same small policy, `authz.rego`. An admin can do anything, and a viewer can read:

```rego guide-policy
```

To run it you need a `Rego`, which is the engine: its builtins, its parser, its compiler and its evaluator.
`Rego.standard(Re2Engine)` gives you a new engine with the pure builtins of OPA's standard library.

Compile your policies once, when the application starts, and use the same compiled policy for every request. There's no
need to compile them again each time.

```kotlin library-compile
```

Here, `policies` is the `Path` of the directory that holds your policies. Each `.rego` file below it is a module, and its
path is its name, just like in `opa eval -d policies`.

You can also give the path of a single file. And if your policies aren't in files at all, you can compile text, as long as
you give each module a name: `rego.compile(RegoFileName("authz.rego") to RegoFile(source))`. The name and the source have
different types, so you can't swap them by mistake.

To add other builtins, or replace part of the engine, call `Rego(...)` with named arguments. For example,
`Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, clock = clock)`.

Some teams ship their policies as an **OPA bundle**. You can read that instead, with `Bundle` from
[`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core):

```kotlin library-bundle
```

A bundle can hold data as well as policies. You need to pass that data to each query yourself, as the `data` parameter of
`allowed`, `eval` or `result`.

## Convert the input

The engine doesn't read your application's JSON. It works on `Value`s: `Null`, `Bool`, `Num` (an exact `BigDecimal`),
`Str`, `Arr`, `Obj` and `SetV`. So you'll need to convert the input before you evaluate a query.

For JSON, use [`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) with any http4k `Json`, such as Moshi or
Kondor. `parseValue` reads JSON text, and `toValue` converts JSON that you've already parsed:

```kotlin library-input
```

Kotlin data doesn't need to go through JSON at all. `Value.of` converts maps, lists, sets, strings, numbers,
booleans and `null`, and if you give it pairs, it makes an object:

```kotlin library-values
```

## Evaluate a decision

For a yes or a no, use `allowed`. It's true only when the value of the query is `true`, like
`ResultSet.Allowed()` in OPA's Go API.

For any other kind of answer, use `eval`, which gives null when the value is undefined. You can then call `toKotlin` to
get ordinary Kotlin data: a Rego set becomes a `Set`, and a number becomes an exact `BigDecimal`.

```kotlin library-decide
```

There's also `query`, and it's tempting to check whether it gives any solutions. But a decision whose value is `false`
still gives one solution, as it does in OPA, so you'd end up allowing requests that you meant to deny.

You'll often evaluate the same query for every request. Prepare it once and keep it, for example in a property:

```kotlin library-prepare
```

## Errors

If a policy doesn't parse or compile, or its evaluation fails, you'll get a `RegoException` with OPA's code and message.

```kotlin library-errors
```

Errors in builtins are different. They make the value undefined, as they do in OPA, so you won't see an exception. To get
the error, pass `strictBuiltinErrors = true` to `Prepared.result`.

## Keep the compiled policies in a cache

Some applications compile the same modules again and again, for example each time they reload a bundle. If yours is one of
them, give the engine a `RegoCache`:

```kotlin library-cache
```

The cache recognises a policy by a SHA-256 hash of its modules, its parser and its compiler. When the cache goes over its
limits, it removes the policy that was used least recently.

By default a `Rego` doesn't cache anything (`RegoCache.NONE`).

## Next steps

- If you have Rego tests, you can [run them with JUnit](/guides/junit/) in the build of your application.
- If other services call your policies over HTTP, you can [build a decision server](/guides/server/).
- If the engine does almost what you need, you can [replace or decorate a part of it](/why/#hackable-composable-pluggable).
- The README of [`rego4k-core`](/docs/modules/#rego4k-core) describes the whole API of the engine.
