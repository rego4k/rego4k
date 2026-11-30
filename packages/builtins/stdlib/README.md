# rego4k-builtins-stdlib

`rego4k-builtins-stdlib` is OPA's standard library of builtins for `rego4k-core`, without the `yaml.*` builtins.

## Contents

`Builtins.stdlib` holds the builtins. Examples are the operators (`==`, `+`, ...), aggregates, strings, regex,
collections, encoding, time, net, URLs, JWTs, AWS signatures, X.509, `http.send`, JSON Schema and GraphQL.

```kotlin
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.stdlib)
val policy = rego.compile(mapOf(RegoFileName("authz.rego") to RegoFile(source)))
val allowed = policy.eval("data.authz.allow", input) == Bool.TRUE
```

The full OPA library is `Builtins.stdlib + Builtins.yaml`. See [`rego4k-builtins-yaml`](../yaml/README.md).

## The regex engine

The builtins that compile a regex (`regex.*` except `regex.globs_match`, `json.verify_schema` and
`json.match_schema`) use a `RegexEngine`. `Builtins.regex(engine)` gives these builtins with an engine.
`Builtins.stdlib` uses `java.util.regex`, because it has no dependencies.

`java.util.regex` is not RE2, the engine of OPA. Its syntax, its semantics and its running time are different.
It backtracks, so some patterns take exponential time. For OPA's behaviour, add the builtins of
[`rego4k-builtins-re2`](../re2/README.md):

```kotlin
val rego = Rego(Builtins.stdlib + Builtins.yaml + Builtins.re2)
```

An engine only compiles a pattern and finds the next match. The builtins supply the rest of Go's `regexp` package
for all engines: the empty matches of `FindAll`, `Split` and `ReplaceAll`, the expansion of `$1` and `${name}`, and
OPA's templates for `regex.template_match`.

## Why it is a separate module

The standard library is not privileged. It uses only the public API of [`rego4k-core`](../../core/README.md).
Thus a builtin that you write can do all that a standard builtin can do.

If an application needs only its own builtins, it does not get the standard library.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- No third-party libraries.
