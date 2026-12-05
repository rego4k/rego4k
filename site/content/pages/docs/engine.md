# Rego and its parts

`Rego` is the engine, and it's where you'll start whatever you want to do with rego4k. It parses, compiles and evaluates
Rego (v1 syntax).

It's made of smaller parts: a parser, a compiler, an evaluator and a cache. Each of them is an **interface**, and so is
`Rego` itself. The defaults work on their own, but you can replace or decorate any part by passing your own to
`Rego(...)`.

## Make an engine

If you only need the **pure builtins** of [OPA](https://www.openpolicyagent.org)'s standard library, use
`Rego.standard(Re2Engine)` from [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure). For
anything else, give **named arguments** to `Rego(...)`:

```kotlin docs-engine-make
```

These are the arguments you can use:

| Parameter | The default | What it does |
|---|---|---|
| `builtins` | `Builtins.NONE` | The builtins that the policies can call. Operators such as `==` and `+` are builtins too. See [Builtins](/docs/builtins/). |
| `parser` | `Parser(builtins)` | Parses the modules and the queries. It reads each `# METADATA` block with the `yaml.unmarshal` builtin. |
| `compiler` | `Compiler(...)` | Compiles the modules and the queries. It knows the types of the builtins. |
| `evaluator` | `Evaluator()` | Evaluates the queries. It has no state. |
| `cache` | `RegoCache.NONE` | Keeps the compiled policies. `NONE` keeps nothing. |
| `clock`, `localZone`, `runtime` | the system clock, the zone of the JVM, `{}` | The values of the provided builtins, for example `time.now_ns`. |
| `pure` | `false` | If it is true, the engine rejects each impure builtin. |

You only need **one engine**. Make it when the application starts, compile your policies, and use the **same compiled
policy** for every request. Many **threads** can use them at the same time.

## Compile the modules

You can give `compile` the **paths** of files and directories, or the **names and the texts** of modules.

If you give it a directory, each `.rego` file below it is a module, and its path is its **name**, as in `opa eval -d`.
You'll see that name in **error messages**, for example `policies/authz.rego:3: rego_parse_error: ...`.

```kotlin docs-engine-compile
```

## Keep the compiled policies in a cache

Some applications compile the same modules many times, for example each time they **reload** a bundle. With a
`RegoCache`, they only pay for it once.

```kotlin docs-engine-cache
```

The cache finds a policy by a **SHA-256 hash** of its modules, along with the parser and the compiler of the engine.
When it goes over a limit, it **evicts** the policy with the earliest last use.

Several engines can **share** a cache, but they only share a policy if their parsers are equal and their compilers are
equal.

With the builtins of OPA and a policy of 20 lines, a **compile** takes 230 µs, and a **hit** takes 0.5 µs (2026-12-02).
If you want to know how the cache estimates the size of a policy or uses its lock, see the README of
[`rego4k-core`](/docs/modules/#rego4k-core).

## Decorate a part

Often you don't want to replace a part. You just want to know what it's doing, or add something to it. Each part is an
interface, so you can wrap the default with Kotlin's `by`. This engine records each module that its parser parses:

```kotlin docs-engine-decorate
```

You can do the same with a whole `Rego`, for example to **record** each compile, or to **check** each set of modules
before it's compiled.

## Replace a part

We use the same pattern everywhere, so once you've replaced one part, you know how to replace them all:

- Each component is an **interface**.
- `Companion.invoke` or a constant of the companion gives you the **default**, so that `Parser()` reads like a
  constructor.
- A component gets its **parts** as constructor parameters, with the defaults as default values.

These are all the components, with their defaults:

| Interface | Default | Module |
|---|---|---|
| [`Rego`](decl:rego4k.Rego) | `Rego(...)` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`Parser`](decl:rego4k.parser.grammar.Parser) | `Parser(builtins)` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`Compiler`](decl:Compiler) | `Compiler(builtins, generative)` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`TypeChecker`](decl:TypeChecker) (`@Rego4kVolatile`) | `TypeChecker(builtins)`, a part of `RegoCompiler` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`Evaluator`](decl:Evaluator) | `Evaluator()`, the object `RegoEvaluator` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`RegoCache`](decl:RegoCache) | `RegoCache.NONE`, or `RegoCache(maxBytes, maxEntries)` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`ImpureCalls`](decl:ImpureCalls) | `ImpureCalls.LIVE` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`PrintHook`](decl:PrintHook) | `PrintHook.NONE` | [`rego4k-core`](/docs/modules/#rego4k-core) |
| [`RegexEngine`](decl:RegexEngine) | the object `JavaRegexEngine`, or `Re2Engine` of [`rego4k-builtins-re2`](/docs/modules/#rego4k-builtins-re2) | [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure) |
| [`WasmModules`](decl:WasmModules) | `WasmModules.DROP` | [`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core) |
| [`BundleVerifier`](decl:BundleVerifier), [`BundleSigner`](decl:BundleSigner) | the objects `JwtVerifier` and `JwtSigner` | [`rego4k-bundles-signing`](/docs/modules/#rego4k-bundles-signing) |
| [`Toolchain`](decl:Toolchain) | `Toolchain.embedded(rego)` of [`rego4k-opa-embedded`](/docs/modules/#rego4k-opa-embedded) | [`rego4k-opa-core`](/docs/modules/#rego4k-opa-core) |
| [`Opa`](decl:rego4k.opa.Opa) | `Opa.cli()` of [`rego4k-opa-command-line`](/docs/modules/#rego4k-opa-command-line) | [`rego4k-opa-core`](/docs/modules/#rego4k-opa-core) |
| [`TestRunner`](decl:TestRunner) | `TestRunner(rego)` | [`rego4k-testing-core`](/docs/modules/#rego4k-testing-core) |
| [`SeenIds`](decl:SeenIds) | `SeenIds(maxIds)` | [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) |
| [`DebuggerComponents`](decl:DebuggerComponents) | `DefaultComponents()`, an open class | [`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) |
| [`BundleCatalog`](decl:BundleCatalog) | no default in `Debugger`; `ServerCatalog(bundles)` in `DebuggerModule` | [`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) |

Anything marked **`@Rego4kVolatile`** can change in any release. You can still use it, but you need to opt in with
`@OptIn(Rego4kVolatile::class)`.

### `Rego`

The **engine**. It compiles modules to a policy, and evaluates its queries. `Rego(...)` gets its parts by constructor
injection. See the [declaration](decl:rego4k.Rego) on GitHub.

### `Parser`

The **parser** of Rego (v1 syntax). It gives the AST of a module or of a query. `Parser()` gives the parser of rego4k.
See the [declaration](decl:rego4k.parser.grammar.Parser) on GitHub.

### `Compiler`

The **compiler**. It compiles parsed modules to a `CompiledPolicy`, and queries to a `CompiledQuery`.
`Compiler(builtins, generative)` gives `RegoCompiler`. See the [declaration](decl:Compiler) on GitHub.

### `TypeChecker`

The **type checker** of the compiler, with `@Rego4kVolatile`. `TypeChecker(builtins)` gives the type checker of OPA. See
the [declaration](decl:TypeChecker) on GitHub.

### `Evaluator`

The **evaluator** of the compiled queries of a policy. `Evaluator()` gives `RegoEvaluator`. See the
[declaration](decl:Evaluator) on GitHub.

### `RegoCache`

A **cache** of compiled policies. `RegoCache(maxBytes, maxEntries)` evicts the policy with the earliest last use, and
`RegoCache.NONE` keeps nothing. See the [declaration](decl:RegoCache) on GitHub.

## The layers of core

If you want to read the code, it helps to know that the packages of [`rego4k-core`](/docs/modules/#rego4k-core) are
**layers**. The engine (`rego4k`) uses `caches`, `evaluator`, `compiler` and `parser`. The compiler gives a
`CompiledPolicy` (`compiler/compiled`), and that's all the evaluator ever reads.

The README of [`rego4k-core`](/docs/modules/#rego4k-core) has the full **graph**, and a test makes sure that it stays
true.
