# rego4k-core

`rego4k-core` is the Rego engine. It parses, compiles and evaluates Rego (v1 syntax) in the JVM.

## Contents

- `Rego`: the entry point. It compiles modules into a `Policy`. A `Policy` runs queries with `eval`, `query` or `prepare`.
  `Prepared.result` gives a `QueryResult`: the solutions, the provided values that the query read (`ProvidedValues`),
  and whether the query called an impure builtin. It can evaluate a query again with the provided values of an earlier
  result: the time, the local zone and the runtime.
- `values/`: the documents (input, data and results) are `Value`s: `Null`, `Bool`, `Num`, `Str`, `Arr`, `Obj` and `SetV`.
- `builtins/`: `Builtin` and `Builtins`. Use them to give an engine its builtins. Each builtin is `Builtin.Pure`,
  `Builtin.Provided` or `Builtin.Impure`. `builtins/contexts/` holds the context of each kind:
  - A pure builtin gets a `PureBuiltinContext`. It can call only pure builtins.
  - A provided builtin gets a `ProvidedBuiltinContext`. It gives the provided values: the time of the query, the time
    zone data of the JVM (`ZoneData`), the local zone and the runtime. It records each value that the builtin reads.
  - An impure builtin gets a `BuiltinContext`, with a memo and the location of the call.

  `Rego` takes the providers: `timestamps`, `localZone` and `runtime`. With `pure = true`, `Rego` rejects each impure
  builtin and accepts the provided builtins.
- `ast/`, `parser/`, `compiler/` and `evaluator/`: the AST, the parser, the compiler and the evaluator.
- `evaluator/tracers/`: a `Tracer` gets each step of an evaluation as a `TraceEvent`: the ports of each node
  (`Enter`, `Exit`, `Redo` and `Fail`, as in OPA's trace) with their bindings, each unification, each read with its
  exact path, each value of the output document, and the error. Give it to `query` or to `Prepared.eval`. The
  string form of an event is a line of a trace. [`rego4k-debugger`](../debugger/README.md) uses it.
- `encodings/`: `JsonReader` and `JsonWriter`, for the JSON text that builtins read and write.

```kotlin
val rego = Rego(Builtins.of(Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") }))
val policy = rego.compile(mapOf(RegoFileName("example.rego") to RegoFile(source)))
val greeting = policy.eval("data.example.greeting", input = Obj.of("user" to Str("bob")))
```

## Package dependencies

The packages of core are layers. An arrow shows a direct dependency. A package can use each package that it can reach
through the arrows, and no other package. Thus the packages have no cycles. `PackageDependenciesTest` checks these rules,
and it fails if the arrows here are not the same as its rules.

```mermaid
graph TD
    rego4k --> caches
    rego4k --> evaluator
    rego4k --> compiler
    rego4k --> parser
    caches --> evaluator
    evaluator --> compiled
    evaluator --> builtins
    compiler --> compiled
    compiler --> errors
    compiler --> types
    compiled --> ast
    compiled --> types
    parser --> builtins
    parser --> encodings
    builtins --> errors
    builtins --> types
    types --> values
    errors --> ast
    ast --> values
    ast --> trampolines
    encodings --> values
```

- `rego4k` is the package of `Rego`, the entry point. No package uses it.
- `caches` holds `RegoCache`. A cached policy holds its rule indexes, so `caches` uses `evaluator`.
- `compiled` is `compiler/compiled/`: the output of the compiler. The evaluator uses it, and not the compiler itself.
- The parser uses `builtins` to call `yaml.unmarshal` for a `# METADATA` block. With `MetadataBlocks.COMMENTS`, the blocks
  stay comments, and the parser does not call it.
- The compiler does not call builtins. The evaluator does. The compiler examines the calls of builtins with their `types`.

## Why it is a separate module

Core is the engine with no builtins, not even `==` or `+`. It has no dependencies except parser4k.
Keep core tight. Put builtins and integrations in other modules.

Give the engine the builtins that it needs:
- `Builtins.stdlib` from [`rego4k-builtins-stdlib-pure`](../builtins/stdlib-pure/README.md), for the pure builtins of OPA's
  standard library.
- `Builtins.impure` from [`rego4k-builtins-stdlib-impure`](../builtins/stdlib-impure/README.md), for the impure builtins of OPA's
  standard library.
- `Builtins.yaml` from [`rego4k-builtins-yaml`](../builtins/yaml/README.md), for the `yaml.*` builtins.
- Your own `Builtin`s.

## Dependencies

- parser4k (`dev.forkhandles:parser4k`).
