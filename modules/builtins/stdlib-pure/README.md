# rego4k-builtins-stdlib-pure

`rego4k-builtins-stdlib-pure` is OPA's standard library of builtins for `rego4k-core`, without the provided builtins,
the impure builtins and the `yaml.*` builtins.

## Contents

`Builtins.stdlib.pure(regex)` holds the pure builtins, with the regex engine `regex` (see [The regex engine](#the-regex-engine)).
Examples are the operators (`==`, `+`, ...), aggregates, strings, regex, collections, encoding, time, net, URLs, JWTs, AWS signatures, X.509, JSON Schema and GraphQL. A pure builtin depends
only on its arguments (see
[A builtin is pure, provided or impure](https://rego4k.dev/builtins/#a-builtin-is-pure-provided-or-impure)).

`Rego.standard(regex)` (in the package `rego4k.engines`) gives a new engine with `Builtins.stdlib.pure(regex)`. It is
`Rego(Builtins.stdlib.pure(regex))`. For other builtins, give a sum of builtins to `Rego(...)`.

```kotlin
import rego4k.engines.standard
import rego4k.re2.Re2Engine

val policy = Rego.standard(Re2Engine).compile(Path.of("policies"))
val allowed = policy.allowed("data.authz.allow", input)
```

Some builtins are pure only for some arguments. `Builtins.stdlib.pure(regex)` has a pure version of each of them:
- The builtins that read the clock (`clockBuiltins`) do not know the time of the query. They are `time.now_ns`,
  `io.jwt.decode_verify` and the verification of x509 certificate chains. Without the time in their arguments (the
  constraint `time` or the option `CurrentTime`), they fail with the message
  `the time of the query is a provided value: add Builtins.stdlib.provided`.
- `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`, `time.format`, `time.add_date` and `time.diff` know
  only UTC and the fixed offsets of a timestamp text, for example `+02:00`. With a named zone, `"Local"` or a zone
  abbreviation, they fail with the message `time zone "Europe/Paris" needs the time zone data: add Builtins.stdlib.provided`.
- `io.jwt.encode_sign` and `io.jwt.encode_sign_raw` sign with `HS*`, `RS*` and `EdDSA`. With `ES*` or `PS*`, they
  fail, because these signatures use a random value.

The versions of these builtins with the time of the query and the time zone data are in
[`rego4k-builtins-stdlib-provided`](../stdlib-provided/README.md). The impure builtins and the random signatures are in
[`rego4k-builtins-stdlib-impure`](../stdlib-impure/README.md). All the builtins of OPA's library are
`Builtins.stdlib.all(regex)` of [`rego4k-builtins-stdlib`](../stdlib/README.md).

## The regex engine

The builtins that compile a regex (`regex.*` except `regex.globs_match`, `json.verify_schema` and
`json.match_schema`) use a `RegexEngine`. `Builtins.stdlib` has no pure builtins without an engine. Thus each
application chooses its engine explicitly:
- `Re2Engine` of [`rego4k-builtins-re2`](../re2/README.md) is RE2, the engine of OPA. It gives OPA's regex behaviour.
- `JavaRegexEngine` of this module uses `java.util.regex`, which needs no dependency. It is not RE2. Its syntax, its
  semantics and its running time are different from OPA. It backtracks, so some patterns take exponential time. The
  README of `rego4k-builtins-re2` gives the differences.

```kotlin
val rego = Rego(Builtins.stdlib.pure(Re2Engine))           // OPA's regex behaviour
val java = Rego(Builtins.stdlib.pure(JavaRegexEngine))     // no dependency, but a regex behaviour that differs from OPA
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

The module has only pure builtins. A query that calls only these builtins gives the same result for the same input
and data. `PackageDependenciesTest` fails if the module uses `Builtin.Provided` or `Builtin.Impure`.

## Public API for other modules

`rego4k-builtins-stdlib-provided`, `rego4k-builtins-stdlib-impure`, `rego4k-builtins-re2` and `rego4k-builtins-http4k-send` use a small public API of this module. It is public only so that
these modules do not copy code:
- `regex.RegexEngine`: the engine of the regex builtins.
- `http.validateHttpRequestOperand`: the check of the request object of `http.send`. `providers.aws.sign_req` also
  uses it.
- `http.requestMethod`, `http.RequestUrl` and `http.InvalidRequestException`: the method and the URL of `http.send`,
  with the checks of Go's `http.NewRequest`, and the errors of Go's client before a connection. The `http.send` builtins of `rego4k-builtins-stdlib-impure` and
  `rego4k-builtins-http4k-send` use them.
- `go.net.parseIp` and `go.net.ipString`: Go's IP addresses, for `net.lookup_ip_addr`.
- `clockBuiltins`, `time.Clock`, `time.ClockBuiltin` and `go.zoneinfo.TimeZones`: the builtins that read the clock,
  with the time of the query and the zones that the caller gives.
- `tokens.jwtSigningBuiltins`: the builtins that sign a JWT, with or without the random signatures.

`clockBuiltins` and `jwtSigningBuiltins` take a function that makes each builtin. This module makes them with
`Builtin.Pure`. `rego4k-builtins-stdlib-provided` makes the builtins that read the clock with `Builtin.Provided`, and
`rego4k-builtins-stdlib-impure` makes the builtins that sign with `Builtin.Impure`. Thus the code of these builtins is
in one place.

## Tests

The tests of this module need only the pure builtins. The OPA conformance suite and the cases of rego4k need the
full library, so they are in the tests of `rego4k-builtins-stdlib-impure`.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- No third-party libraries.
