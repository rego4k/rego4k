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

## Why it is a separate module

The standard library is not privileged. It uses only the public API of [`rego4k-core`](../../core/README.md).
Thus a builtin that you write can do all that a standard builtin can do.

If an application needs only its own builtins, it does not get the standard library.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- No third-party libraries.
