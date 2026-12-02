# rego4k-builtins-stdlib-pure

`rego4k-builtins-stdlib-pure` is OPA's standard library of builtins for `rego4k-core`, without the impure builtins and
without the `yaml.*` builtins.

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

Some builtins are pure only for some arguments. `Builtins.stdlib` has a pure version of each of them:
- `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`, `time.format`, `time.add_date` and `time.diff` know
  only UTC and the fixed offsets of a timestamp text, for example `+02:00`. With a named zone, `"Local"` or a zone
  abbreviation, they fail with the message `time zone "Europe/Paris" needs the time zone data: add Builtins.impure`.
- `io.jwt.encode_sign` and `io.jwt.encode_sign_raw` sign with `HS*`, `RS*` and `EdDSA`. With `ES*` or `PS*`, they
  fail, because these signatures use a random value.

The impure builtins, and the versions of these builtins with the time zone data and the random signatures, are in
[`rego4k-builtins-stdlib-impure`](../impure/README.md). The full OPA library is
`Builtins.stdlib + Builtins.impure + Builtins.yaml`. See [`rego4k-builtins-yaml`](../yaml/README.md).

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

## JSON Schema

`json.verify_schema` and `json.match_schema` copy gojsonschema, the library of OPA. gojsonschema reads the entries
of `definitions`, `properties`, `patternProperties` and `dependencies` in the order of a Go map, and that order is
random. Thus if two entries of a schema are not valid, OPA can give a different error in each run. rego4k examines
the entries in the order of their keys, so it always gives the same error. It can be a different error from OPA's.

## Why it is a separate module

The standard library is not privileged. It uses only the public API of [`rego4k-core`](../../core/README.md).
Thus a builtin that you write can do all that a standard builtin can do.

If an application needs only its own builtins, it does not get the standard library.

The module has only pure builtins. A query that calls only these builtins gives the same result for the same input,
data and timestamp. `PackageDependenciesTest` fails if the module uses `Builtin.Impure`.

## Public API for other modules

`rego4k-builtins-stdlib-impure`, `rego4k-builtins-re2` and `rego4k-http4k` use a small public API of this module. It is public only so that
these modules do not copy code:
- `regex.RegexEngine`: the engine of the regex builtins.
- `http.validateHttpRequestOperand`: the check of the request object of `http.send`. `providers.aws.sign_req` also
  uses it.
- `http.requestMethod`, `http.RequestUrl` and `http.InvalidRequestException`: the method and the URL of `http.send`,
  with the checks of Go's `http.NewRequest`, and the errors of Go's client before a connection. The `http.send` builtins of `rego4k-builtins-stdlib-impure` and
  `rego4k-http4k` use them.
- `go.net.parseIp` and `go.net.ipString`: Go's IP addresses, for `net.lookup_ip_addr`.
- `go.zoneinfo.TimeZones` and `time.zonedTimeBuiltins`: the time builtins that read a zone, with the zones that the
  caller gives.
- `tokens.jwtSigningBuiltins`: the builtins that sign a JWT, with or without the random signatures.

`zonedTimeBuiltins` and `jwtSigningBuiltins` take a function that makes each builtin. This module makes them with
`Builtin.Pure`, and `rego4k-builtins-stdlib-impure` makes them with `Builtin.Impure`. Thus the code of these builtins is in
one place.

## Tests

The tests of this module need only the pure builtins. The OPA conformance suite and the cases of rego4k need the
full library, so they are in the tests of `rego4k-builtins-stdlib-impure`.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- No third-party libraries.
