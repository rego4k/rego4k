# rego4k-core

`rego4k-core` parses, compiles and evaluates Rego (v1 syntax) in the JVM. It is the Rego engine of rego4k.

## Contents

- `Rego`: the entry point. It compiles modules into a `Policy`. A `Policy` runs queries with `eval`, `query` or `prepare`.
  `Prepared.result` gives a `QueryResult`: the solutions, the value of each expression, the provided values that the query read (`ProvidedValues`),
  and whether the query called an impure builtin. It can evaluate a query again with the provided values of an earlier
  result: the time, the local zone and the runtime.
- `values/`: the documents (input, data and results) are `Value`s: `Null`, `Bool`, `Num`, `Str`, `Arr`, `Obj` and `SetV`.
- `builtins/`: `Builtin` and `Builtins`. Use them to give an engine its builtins. Each builtin is `Builtin.Pure`,
  `Builtin.Provided` or `Builtin.Impure`. `builtins/contexts/` holds the context of each kind:
  - A pure builtin gets a `PureBuiltinContext`. It can call only pure builtins.
  - A provided builtin gets a `ProvidedBuiltinContext`. It gives the provided values: the time of the query, the time
    zone data of the JVM (`ZoneData`), the local zone and the runtime. It records each value that the builtin reads.
  - An impure builtin gets a `BuiltinContext`, with a memo and the location of the call.

  `Rego` takes the providers: `clock`, `localZone` and `runtime`. With `pure = true`, `Rego` rejects each impure
  builtin and accepts the provided builtins.
- `ast/`, `parser/`, `compiler/` and `evaluator/`: the AST, the parser, the compiler and the evaluator.
- `evaluator/tracers/`: a `Tracer` gets each step of an evaluation as a `TraceEvent`. The events are the events of
  OPA's trace, in OPA's order: `Enter`, `Exit`, `Eval`, `Redo`, `Fail`, `Unify`, `Index` and `Note`, with the query of
  each event and its bindings. Other events are of rego4k only: each read with its exact path, each value of the
  output document, and the error. Give the tracer to `query` or to `Prepared.eval`. The string form of an event is its
  line in OPA's trace. [`rego4k-server-debugger`](../server/debugger/README.md) uses the events.
- `evaluator/tracers/explanations/`: `Explanation` gives OPA's forms of a trace (`full`, `notes`, `fails` and
  `debug`, as `opa eval --explain`), in OPA's text with the location of each event.
- `partial/`: `Policy.partial` and `PartialResult`: OPA's partial evaluation, with the residual queries and the support
  modules as OPA's AST JSON. See "Partial evaluation (design)" in `HANDOFF.md`.
- `sources/`: a `Source` gives a document one node at a time, so that a policy reads only the parts that it needs.
  `LazyDocument` makes the lazy value of a source, and records each read.
  `Prepared.recorded` evaluates a query with a lazy input and with sources at paths of `data` (`MountedSource`), and
  gives the result with the record of the reads.
- `encodings/`: `JsonReader` and `JsonWriter`, for the JSON text that builtins read and write.
- `caches/`: `RegoCache`, a cache of compiled policies by a hash of their inputs. See
  [The cache of compiled policies](#the-cache-of-compiled-policies).

```kotlin
val rego = Rego(Builtins.of(Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") }))
val policy = rego.compile(RegoFileName("example.rego") to RegoFile(source))   // or rego.compile(Path.of("policies"))
val greeting = policy.eval("data.example.greeting", input = Value.of("user" to "bob"))
```

`Rego.compile(vararg paths: Path)` compiles each `.rego` file below the paths, with its path as the name of the
module. `Value.of` gives the value of Kotlin data (maps, lists, sets, strings, numbers, booleans and `null`).
`Value.of("user" to "bob")` gives an object from its entries. `Value.toKotlin()` gives the Kotlin data of a value.

## The budget of an evaluation

The evaluator has no limit by default. A policy can loop for minutes, or make a value that uses all the memory, for
example `numbers.range(1, 1000000000)`. If the policies, the queries or the inputs come from people that you do not
trust, give each evaluation a `Budget` (`budgets/`):

```kotlin
val rego = Rego(builtins, budget = Budget(time = 2.seconds, steps = 1_000_000))
val result = policy.prepare("data.p.allow").result(input, budget = Budget(steps = 10_000))   // for one query
val limited = BudgetedRego(rego, Budget(time = 2.seconds))                                  // a Rego that you did not make
```

- `time` is the time from the start of the evaluation. The evaluator reads the clock after each 1024 steps.
- `steps` limits the work and the memory. The evaluator spends one step for each body, each item of an iteration and
  each call. The partial evaluator spends one step for each expression.
- After each call of a builtin, the evaluator spends one step for each item or character of the result.
- A builtin that can make a large value from small arguments spends the steps before it makes the value, through
  `PureBuiltinContext.meter`. In the standard library, these are `numbers.range`, `numbers.range_step`,
  `net.cidr_expand`, `net.cidr_contains_matches`, `replace`, `strings.replace_n`, `sprintf`,
  `json.marshal_with_options`, `walk` and `graph.reachable_paths`.

If an evaluation uses more than its budget, it stops with OPA's error of a cancelled query: the code
`eval_cancel_error` and the message `caller cancelled query execution`, with the limit after it. A time alone does not
limit the memory, so a server that evaluates the policies of other people needs both limits.

`BudgetedRego(rego, budget)` is the `rego` with another budget. Each policy that it compiles evaluates with that budget.
`rego4k run --server` uses it for its flags `--budget-time` and `--budget-steps`.

The cost of the budget is one addition and one comparison for each step. See "The budget" in `HANDOFF.md` for the
measurements.

## The cache of compiled policies

`RegoCache` is an interface. By default, a `Rego` has `RegoCache.NONE`, and each `Rego.compile` parses and compiles its
modules again. Give a `Rego` the cache of `RegoCache(...)`, an `LruCache`, and it compiles the same modules only one time:

```kotlin
val cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 100)
val rego = Rego.standard(Re2Engine, cache = cache)  // rego4k-builtins-stdlib-pure
val policy = rego.compile(modules)                  // a miss: rego4k compiles the modules
val again = rego.compile(modules)                   // a hit: the same compiled policy
println(cache.statistics)                           // hits, misses, evictions, entries and bytes
```

rego4k has no global state. `RegoCache.global` is one cache for the whole JVM, with a limit of 256 MiB. No `Rego` uses
it unless you give it.

### The key

The key (`PolicyKey`) has three parts:
- a SHA-256 hash of the name and the text of each module, in the order of the map;
- the parser of the `Rego`;
- the compiler of the `Rego`.

Two keys are equal if their parts are equal. Two `RegoCompiler`s are equal if their builtins have the same types (with
the names of the args) and kinds (generative or not), and if their type checkers are equal. The compiler reads only
these parts of a builtin. Thus many `Rego`s can share a cache. Each `Rego` evaluates a cached policy with its own
builtins. A parser or a compiler of your own is equal only to itself, unless it has its own `equals`.

The parser runs the code of some builtins: `yaml.unmarshal` for a `# METADATA` block, and each builtin that it calls
(`Builtin.calls`). Thus the key also holds the parser. Two `RegoParser`s are equal if they have the same `MetadataBlocks`
and call the same `Builtin` objects, and a `Builtin` is equal only to itself. Two `Rego`s
with different implementations of `yaml.unmarshal` do not share a policy. Two `Rego`s with `Builtins.yaml` share it,
because `Builtins.yaml` is one object. With `MetadataBlocks.COMMENTS`, the parser calls no builtin.

`Bundle.compile` (in `rego4k-bundles-core`) gives the modules of the bundle to `Rego.compile`. Thus a bundle has the key
of its modules. `Bundle.hash` is not the key: the data files, the manifest and the wasm modules do not change the
compiled policy, and the options of the `Rego` do. `Bundle.compile` checks the roots of the manifest against
`CompiledPolicy.packages`, so a hit does not parse the modules. A bundle of 5 modules with 20 `# METADATA` blocks in
each module is an example. Its hit took 2200 µs when `Bundle.compile` parsed the modules, and 34 µs without the parse
(2026-12-02).

### The time

With the builtins of OPA and a policy of 20 lines, a compile takes 230 µs, and a hit takes 0.5 µs. A hit compares the
parser and the compiler of the key. If they are the same objects, the comparison is immediate. If two `Rego`s share
the cache, the comparison examines the types of all the builtins. Thus keep one `Rego` for all the requests of an
application. Do not make a `Rego` for each request.

### The size

The cache estimates the retained size of each compiled policy: 1000 bytes, and 230 bytes for each node (a term or an
expression) of each compiled rule. `OpaPolicySizeTest` measures the real retained size of the policy and of its rule
indexes with JOL (Java Object Layout), on the 2342 distinct sets of modules of OPA's conformance suite. The policies
have 1.1 KB to 680 KB.

| Estimate | Correlation with the real size | Estimate / real size |
|---|---|---|
| Nodes of the compiled rules | 0.990 | 0.32 to 2.13 |
| Characters of the source | 0.818 | 0.38 to 6.26 |

The count of nodes is the estimate. It needs one walk of the compiled rules. A long string literal makes it too small,
because the literal is one node. JOL is a test dependency only: core depends only on parser4k.

### Eviction

An `LruCache` has two limits: `maxBytes`, the estimated size of all its policies, and `maxEntries`. If a limit is
exceeded, the cache evicts the policy with the earliest last use first. These calls are uses:
- an evaluation: `Policy.eval`, `Policy.query`, `Prepared.eval` and `Prepared.result`;
- a compile that gives the policy, also the compile that adds it.

`Policy.prepare` is not a use, because it does not evaluate the policy. A compile is a use, so that the cache does not
evict a policy that a caller just got. The `clock` of the cache (an `InstantSource`) gives the time of each use. If two
uses have the same time, the earlier use is first. An evicted policy continues to work. The next compile of its modules
compiles them again.

The cache keeps its policies in a `TreeMap`, in the order of their last use. Each use updates the order under the lock.
Thus an eviction takes O(log n) time. This table gives the times with 10000 entries (2026-12-02, load 25):

| Operation | A scan of all the entries | The `TreeMap` |
|---|---|---|
| A compile that evicts a policy (the compile itself excluded) | 86 µs to 122 µs | 0.4 µs to 1.7 µs |
| A hit and a use of the policy | 120 ns to 430 ns | 430 ns to 490 ns |

### Threads

Many threads can use a `Rego` with a cache. If two threads compile the same modules at the same time, one thread
compiles them and the other thread waits for the result. One lock guards the maps, the order of the uses and the counts
of the cache. An evaluation of a cached policy holds the lock for a short time, to record its use. No thread
holds it while it compiles, so the compile of other modules does not wait. If a compile fails, the cache does not keep
the error. Each waiting thread gets the exception, and the next compile tries again.

## Package dependencies

The packages of core are layers. An arrow shows a direct dependency. A package can use each package that it can reach
through the arrows, and no other package. Thus the packages have no cycles. `PackageDependenciesTest` checks these rules,
and it fails if the arrows here are not the same as its rules.

```mermaid
graph TD
    rego4k --> caches
    rego4k --> partial
    rego4k --> evaluator
    rego4k --> compiler
    rego4k --> parser
    rego4k --> sources
    partial --> evaluator
    partial --> compiler
    caches --> evaluator
    caches --> parser
    caches --> compiler
    evaluator --> compiled
    evaluator --> builtins
    compiler --> compiled
    compiler --> errors
    compiler --> types
    compiled --> ast
    compiled --> types
    parser --> builtins
    parser --> encodings
    builtins --> budgets
    builtins --> types
    budgets --> errors
    types --> values
    sources --> errors
    errors --> ast
    ast --> values
    ast --> trampolines
    encodings --> values
    values --> optins
    trampolines --> optins
```

- `rego4k` is the package of `Rego`, the entry point. No package uses it.
- `caches` holds `RegoCache`. A cached policy holds its rule indexes, so `caches` uses `evaluator`. Its key holds the
  parser and the compiler, so `caches` uses `parser` and `compiler`.
- `partial` holds the partial evaluator, a second evaluator on terms (see "Partial evaluation (design)" in `HANDOFF.md`).
  It evaluates the bodies in OPA's form (`OpaRewrites` of `evaluator`), and its copy propagation uses the safety
  analysis of `compiler`, so it is above both.
- `compiled` is `compiler/compiled/`: the output of the compiler. The evaluator uses it, and not the compiler itself.
- The parser uses `builtins` to call `yaml.unmarshal` for a `# METADATA` block. With `MetadataBlocks.COMMENTS`, the blocks
  stay comments, and the parser does not call it.
- The compiler does not call builtins. The evaluator does. The compiler examines the calls of builtins with their `types`.
- `optins` holds `@Rego4kVolatile`. A volatile declaration, for example the `TypeChecker`, can change in any release.
  A user must opt in to use it (`@OptIn(Rego4kVolatile::class)`). Each package of core can mark a volatile declaration,
  so `optins` is the lowest layer.

## Why it is a separate module

Core is the engine with no builtins, not even `==` or `+`. It has no dependencies except parser4k.
Keep core tight. Put builtins and integrations in other modules.

Give the engine the builtins that it needs:
- `Builtins.Pure.stdlib(regex)` from [`rego4k-builtins-stdlib-pure`](../builtins/stdlib-pure/README.md), for the pure builtins of OPA's
  standard library.
- `Builtins.Impure.stdlib` from [`rego4k-builtins-stdlib-impure`](../builtins/stdlib-impure/README.md), for the impure builtins of OPA's
  standard library.
- `Builtins.yaml` from [`rego4k-builtins-yaml`](../builtins/yaml/README.md), for the `yaml.*` builtins.
- Your own `Builtin`s.

## Dependencies

- parser4k (`dev.forkhandles:parser4k`).
