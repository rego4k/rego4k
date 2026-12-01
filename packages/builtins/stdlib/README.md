# rego4k-builtins-stdlib

`rego4k-builtins-stdlib` is OPA's standard library of builtins for `rego4k-core`, without the `yaml.*` builtins.

## Contents

`Builtins.stdlib` holds the pure builtins. Examples are the operators (`==`, `+`, ...), aggregates, strings, regex,
collections, encoding, time, net, URLs, JWTs, AWS signatures, X.509, JSON Schema and GraphQL. A pure builtin depends
only on its arguments and on the timestamp of the query (see "A query result can be reproduced" in the
[README of rego4k](../../../README.md)).

```kotlin
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.stdlib)
val policy = rego.compile(mapOf(RegoFileName("authz.rego") to RegoFile(source)))
val allowed = policy.eval("data.authz.allow", input) == Bool.TRUE
```

`Builtins.impure` holds the impure builtins: `rand.intn`, `uuid.rfc4122`, `http.send`, `net.lookup_ip_addr` and
`opa.runtime`. Add it after `Builtins.stdlib`, because it also replaces some pure builtins:
- `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`, `time.format`, `time.add_date` and `time.diff`. The pure
  builtins know only UTC and the fixed offsets of a timestamp text, for example `+02:00`. With a named zone, `"Local"`
  or a zone abbreviation, they fail with the message `time zone "Europe/Paris" needs the time zone data: add
  Builtins.impure`. The impure builtins know the time zone data.
- `io.jwt.encode_sign` and `io.jwt.encode_sign_raw`. The pure builtins sign with `HS*`, `RS*` and `EdDSA`. With `ES*`
  or `PS*`, they fail, because these signatures use a random value. The impure builtins also sign with `ES*` and `PS*`.

```kotlin
import rego4k.stdlib.impure

val rego = Rego(Builtins.stdlib + Builtins.impure)
```

The full OPA library is `Builtins.stdlib + Builtins.impure + Builtins.yaml`. See [`rego4k-builtins-yaml`](../yaml/README.md).
The OPA conformance suite runs with it.

## The regex engine

The builtins that compile a regex (`regex.*` except `regex.globs_match`, `json.verify_schema` and
`json.match_schema`) use a `RegexEngine`. `Builtins.regex(engine)` gives these builtins with an engine.
`Builtins.stdlib` uses `java.util.regex`, because it has no dependencies.

`java.util.regex` is not RE2, the engine of OPA. Its syntax, its semantics and its running time are different.
It backtracks, so some patterns take exponential time. For OPA's behaviour, add the builtins of
[`rego4k-builtins-re2`](../re2/README.md):

```kotlin
val rego = Rego(Builtins.stdlib + Builtins.impure + Builtins.yaml + Builtins.re2)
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
