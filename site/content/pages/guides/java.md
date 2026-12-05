# Use rego4k from Java

rego4k is written in Kotlin, and you can call it directly from Java 21 without writing Kotlin or importing Kotlin types
into your Java code. Your build still gets `kotlin-stdlib` as a transitive dependency of
[`rego4k-core`](/docs/modules/#rego4k-core), because the engine runs on it.

Everything in this guide comes from two tested Java modules in the repository:
[the Java examples](site/examples/src/main/java/rego4k/examples/java) and
[a working Spring Boot application](site/examples-spring-boot/src/main/java/rego4k/examples/springboot).

## Add the dependencies

Start with the BOM, the core engine and the pure builtins of OPA's standard library. You can leave out the JSON bridge
modules unless you already use http4k's JSON formats, because [`rego4k-core`](/docs/modules/#rego4k-core) builds values
from standard Java collections and parses JSON on its own.

```gradle java-build-file
```

Other builtin sets live in their own modules so you only pull them in if your policies use them:
[`rego4k-builtins-stdlib-provided`](/docs/modules/#rego4k-builtins-stdlib-provided) for `time.now_ns` and other provided
values, [`rego4k-builtins-stdlib-impure`](/docs/modules/#rego4k-builtins-stdlib-impure) for `http.send` and random
builtins, and [`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml) for YAML and `# METADATA` blocks.

## Compile and evaluate a policy

`StandardRego.create` builds an engine with OPA's pure standard library. Compile your policy directory once when your
application starts, and reuse the `Rego.Policy` across requests.

```java java-start
```

Kotlin `object` singletons appear as `.INSTANCE` in Java, which is why you pass `Re2Engine.INSTANCE`. If your policies
come from strings instead of files, call `rego.compile("authz.rego", source)`.

Use `allowed` for boolean decisions, because it returns `true` only when the query evaluates to `true`. Use `eval` when
a rule produces a string, number, object or set; it returns `null` if the rule is undefined.

## Build and inspect values

`Value.of` turns standard Java maps, lists, sets, strings, numbers, booleans and `null` into rego4k values, and
`value.toJava()` converts a result back to plain Java collections and `BigDecimal`.

```java java-values
```

If your service already has JSON text, `JsonReader.parse` and `JsonWriter.write` in
[`rego4k-core`](/docs/modules/#rego4k-core) convert directly between JSON strings and `Value` without an extra JSON
library.

```java java-json
```

`Value` is a sealed class hierarchy with seven subtypes (`Null`, `Bool`, `Num`, `Str`, `Arr`, `Obj` and `SetV`). In
Java 21, a pattern-matching `switch` over a `Value` is exhaustive, so the compiler checks that you handled every case.

```java java-switch
```

## Configure the engine and prepared queries

When you need more than the defaults, `Rego.builder` configures the clock, time zone, compilation cache, pure mode,
budgets and custom components without passing positional `null`s.

```java java-builder
```

For hot paths or per-request options, prepare a query once with `policy.prepare(query)` and configure each evaluation
through its `.query()` builder. Budgets accept `java.time.Duration` directly via `new Budget(Duration.ofSeconds(2), 1_000_000L)`
or `Budget.ofSteps(steps)`.

```java java-prepared
```

## Write a custom builtin

Every builtin is either `Builtin.Pure`, `Builtin.Provided` or `Builtin.Impure`, and each has a static `.of` factory
that accepts a Java lambda. `BuiltinArgs` reads and type-checks arguments by index, so you don't need to cast `Value`
instances by hand.

```java java-custom-builtin
```

Read [Builtins: pure, provided and impure](/builtins/) to choose the right kind for your builtin.

## Bundles, hashing and tree shaking

If your policies ship as OPA bundles, [`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core) reads directories and
`.tar.gz` archives with `Bundle.read`. `BundleHashing.hash` computes a deterministic content hash, and
`BundleShaking.shake` strips rules and data that your entrypoints can't reach.

```java java-bundles
```

## Run Rego tests in JUnit 5

With [`rego4k-testing-junit`](/docs/modules/#rego4k-testing-junit), a `@TestFactory` method turns every `test_*` rule
in your policy directory into a JUnit 5 dynamic test. Gradle, Maven and your IDE then run and report Rego tests next to
your Java tests.

```java java-junit
```

## Mount rego4k's http4k routes in Spring Boot

rego4k's decision server, tree-shaking endpoint, OpenAPI docs and browser debugger are all
[http4k](https://www.http4k.org/) routes. You don't need to rewrite your Spring Boot application in http4k to host
them: `org.http4k:http4k-bridge-servlet` wraps any http4k `HttpHandler` as a standard Jakarta `HttpServlet`, which
Spring Boot registers through `ServletRegistrationBean`.

Add the server modules you want alongside `http4k-bridge-servlet`:

```gradle java-spring-boot-build-file
```

Wrap the `DecisionServer` in `new Mount("/policies", server)` so links, assets and Datastar endpoints inside the
debugger and OpenAPI pages resolve below `/policies`, then register the servlet at `/policies/*`.

```java java-spring-boot-routes
```

In this configuration:

- `POST /policies/v1/data/authz/allow` serves OPA's Data API.
- `GET /policies/debugger/` serves the interactive browser debugger for the live bundles.
- `GET /policies/openapi` serves the OpenAPI documentation page.
- `POST /policies/v1/shake` serves the bundle tree-shaking endpoint.

The example passes `next -> next` as the server filter to keep the snippet short. In production, either authenticate
requests in that filter or protect `/policies/*` with Spring Security, especially if you mount the debugger or
tree-shaking endpoints.

Your ordinary Spring MVC controllers can inject the same `HostedBundles` bean and evaluate policies in-process on the
same cached compilation:

```java java-spring-boot-controller
```

See [the full Spring Boot example](site/examples-spring-boot) and its integration tests in
[SpringBootRoutesTest.java](site/examples-spring-boot/src/test/java/rego4k/examples/springboot/SpringBootRoutesTest.java)
to run it locally.

## Next steps

- Read [Use rego4k in an existing application](/guides/library/) for error handling, caching and strict builtin errors.
- Read [Build a custom decision server](/guides/server/) for authentication filters, multi-bundle hosting and signed decisions.
- Browse the [docs](/docs/) for the full reference of every module.
