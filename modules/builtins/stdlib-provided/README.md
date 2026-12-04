# rego4k-builtins-stdlib-provided

`rego4k-builtins-stdlib-provided` holds the provided builtins of OPA's standard library: `Builtins.stdlib.provided`.

## Contents

A provided builtin reads a value that the runtime provides: the time of the query, the time zone data, the local zone
or the runtime. The query records each value that it reads, and the runtime can give the value again. Thus a query
that calls a provided builtin can be reproduced (see
[A builtin is pure, provided or impure](https://rego4k.dev/builtins/#a-builtin-is-pure-provided-or-impure)). `Builtins.stdlib.provided` holds these builtins:
- **The time of the query:** `time.now_ns`. Also `io.jwt.decode_verify` without the constraint `time`, and
  `crypto.x509.parse_and_verify_certificates` and `crypto.x509.parse_and_verify_certificates_with_options` without
  the option `CurrentTime`. They check the expiry at the time of the query.
- **The time zone data and the local zone:** `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`,
  `time.format`, `time.add_date` and `time.diff`. They know the named zones, `"Local"` and the zone abbreviations.
- **The runtime:** `opa.runtime`. It gives the `runtime` value of `Rego`. By default, the value is an empty object,
  because rego4k has no OPA runtime.

These builtins replace the pure builtins with the same names in `Builtins.stdlib.pure(regex)`, except `opa.runtime`. Thus add
`Builtins.stdlib.provided` after `Builtins.stdlib.pure(regex)`:

```kotlin
import rego4k.provided.provided
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z")))
val result = rego.compile(modules).prepare("data.authz.allow").result(input)
result.provided           // for example ProvidedValues(time = 2026-01-15T09:00:00Z, zoneData = "2026e")
```

## The time zone data

- The rules of the zones come from the time zone data of the JVM (`ZoneData` of `rego4k-core`). The query records its
  version, for example `2026e`, as the JVM gives it (`ZoneRulesProvider.getVersions`).
- The zone abbreviations come from the TZif files of the host, for example in `/usr/share/zoneinfo`, as in Go. The
  recorded version does not cover these files. Java's names are not Go's names, for example `BRT` and `-03` for
  `America/Sao_Paulo`.
- As in Go, a zone file of the host comes before the zones of the JVM. An error of the host files ("is a directory",
  "malformed time zone information") has Go's text.
- `ZoneId.of` also reads names that Go does not know, for example `+02:00`, `GMT+2`, `Z` and `SystemV/AST4`. The
  builtins use only the zones of the time zone data, without `SystemV/`.
- rego4k does not know the zone `Factory`, because the JVM does not have it. The host can have its file.
- The local zone of `Rego` is the local zone of Go (`TZ`): `"Local"`, and the zone of an abbreviation in
  `time.parse_ns` (Go's `Location.lookupName`). By default, it is the zone of the JVM. The query records it.

The packages are `time` (the builtins and their `ProvidedClock`), `opa` and `go/zoneinfo`: `TimeZoneData.kt` (Go's
`time.LoadLocation`), `ZoneFiles.kt` (the TZif files of the host), `Tzif.kt` (Go's `LoadLocationFromTZData`) and
`ZoneAbbreviations.kt`.

## Why it is a separate module

An application that does not want its results to depend on the time or on the time zone data uses only
`Builtins.stdlib.pure(regex)`. Its dependencies show that it cannot read a provided value by mistake.

The module holds only provided builtins. `PackageDependenciesTest` fails if the module uses `Builtin.Pure` or
`Builtin.Impure`, and it lists the packages of `rego4k-builtins-stdlib-pure` that the module uses.

## Tests

- `QueryTimestampTest`: the time of a query, its record, and the verification of a certificate at that time.
- `PureTimeTest`: the pure time builtins of `Builtins.stdlib.pure(regex)` against OPA in 5 time zones of the host (`TZ`), and
  their messages.
- `LocalZoneTest`: `"Local"` and the zone abbreviations against OPA in 4 zones.

`PureTimeTest` and `LocalZoneTest` need the opa binary in `OPA_BIN` or in `.bench-tools/opa`.

## Dependencies

- [`rego4k-builtins-stdlib-pure`](../stdlib-pure/README.md) (`api`), and through it [`rego4k-core`](../../core/README.md).
- No third-party libraries.
