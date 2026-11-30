# rego4k-core

`rego4k-core` is the Rego engine. It parses, compiles and evaluates Rego (v1 syntax) in the JVM.

## Contents

- `Rego`: the entry point. It compiles modules into a `Policy`. A `Policy` runs queries with `eval`, `query` or `prepare`.
- `values/`: the documents (input, data and results) are `Value`s: `Null`, `Bool`, `Num`, `Str`, `Arr`, `Obj` and `SetV`.
- `builtins/`: `Builtin` and `Builtins`. Use them to give an engine its builtins.
- `ast/`, `parser/`, `compiler/` and `evaluator/`: the AST, the parser, the compiler and the evaluator.
- `encodings/`: `JsonReader` and `JsonWriter`, for the JSON text that builtins read and write.

```kotlin
val rego = Rego(Builtins.of(Builtin("hello", 1) { args -> Str("hello ${args.str(0)}") }))
val policy = rego.compile(mapOf(RegoFileName("example.rego") to RegoFile(source)))
val greeting = policy.eval("data.example.greeting", input = Obj.of("user" to Str("bob")))
```

## Package dependencies

The packages of core are layers. An arrow shows a dependency that is permitted: a package uses only the packages that
its arrows point to, so the packages have no cycles. `PackageDependenciesTest` checks these rules. If you change the
test, change this diagram too. `rego4k` (the package of `Rego`) can use all the packages, and no package uses it.

```mermaid
graph TD
    rego4k --> evaluator
    rego4k --> compiler
    rego4k --> parser
    evaluator --> compiled
    evaluator --> builtins
    evaluator --> errors
    evaluator --> ast
    evaluator --> values
    compiler --> compiled
    compiler --> errors
    compiler --> ast
    compiler --> values
    compiled --> ast
    compiled --> values
    parser --> builtins
    parser --> errors
    parser --> ast
    parser --> encodings
    parser --> values
    builtins --> errors
    builtins --> values
    errors --> ast
    ast --> values
    encodings --> values
```

- `compiled` is `compiler/compiled/`: the output of the compiler. The evaluator uses it, and not the compiler itself.
- The parser uses `builtins` to call `yaml.unmarshal` for a `# METADATA` block.
- The compiler does not call builtins. The evaluator does.

## Why it is a separate module

Core is the engine with no builtins, not even `==` or `+`. It has no dependencies except parser4k.
Keep core tight. Put builtins and integrations in other modules.

Give the engine the builtins that it needs:
- `Builtins.stdlib` from [`rego4k-builtins-stdlib`](../builtins/stdlib/README.md), for OPA's standard library.
- `Builtins.yaml` from [`rego4k-builtins-yaml`](../builtins/yaml/README.md), for the `yaml.*` builtins.
- Your own `Builtin`s.

## Dependencies

- parser4k (`dev.forkhandles:parser4k`).
