# rego4k-builtins-stdlib-impure

`rego4k-builtins-stdlib-impure` holds the impure builtins of OPA's standard library: `Builtins.impure`.

## Contents

An impure builtin depends on more than its arguments and the timestamp of the query. A query that calls it cannot be
reproduced from its input, its data and its timestamp (see "A query result can be reproduced" in the
[README of rego4k](../../../README.md)). `Builtins.impure` holds these builtins:
- **The network:** `http.send`, with `java.net.http`, and `net.lookup_ip_addr`, with the DNS of the host.
- **Randomness:** `rand.intn` and `uuid.rfc4122`. One query gives the same value for the same arguments.
- **The host:** `opa.runtime`. It gives an empty object, because rego4k has no OPA runtime.
- **The time zone data:** `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`, `time.format`, `time.add_date`
  and `time.diff`. They know the named zones, `"Local"` and the zone abbreviations. The rules of the zones come from
  the JVM. The zone abbreviations come from the TZif files of the host, for example in `/usr/share/zoneinfo`, as in Go.
  As in Go, a zone file of the host comes before the zones of the JVM. rego4k does not know the zone `Factory`.
  The zone of the JVM is the local zone of Go: `"Local"`, and the zone of an abbreviation in `time.parse_ns`.
- **Random signatures:** `io.jwt.encode_sign` and `io.jwt.encode_sign_raw`, also with `ES*` and `PS*`. These
  signatures use a random value, so two signatures of the same token differ.

The time builtins and the JWT builtins replace the pure builtins with the same names in `Builtins.stdlib`. Thus add
`Builtins.impure` after `Builtins.stdlib`:

```kotlin
import rego4k.impure.impure
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.stdlib + Builtins.impure)                   // OPA's library without the yaml.* builtins
val full = Rego(Builtins.stdlib + Builtins.impure + Builtins.yaml)   // OPA's full library
```

For `http.send` on an http4k `HttpHandler`, add `Builtins.httpSend(handler)` of [`rego4k-http4k`](../../http4k/README.md)
after `Builtins.impure`.

## Why it is a separate module

An application that must give reproducible results uses only `Builtins.stdlib`. Without this module, it does not get
the code of the impure builtins. Its dependencies show that it cannot call an impure builtin by mistake.

The module holds only impure builtins. `PackageDependenciesTest` fails if the module uses `Builtin.Pure`, and it lists
the packages of `rego4k-builtins-stdlib-pure` that the module uses.

## Tests

Only this module has the full library. Thus its tests hold the tests that need all the builtins of OPA:
- `OpaConformanceTest`: the 2538 cases of OPA's conformance suite and the cases of rego4k in `cases/`. Each run
  writes `build/opa-report.tsv`.
- `ShakenBuiltinsConformanceTest`: the builtins that a shaken bundle lists, for each case of the suite.
- `rego4k.kinds`: the kind of each builtin, and the pure time and JWT builtins against the impure ones and OPA.
- `rego4k.tracers` and `rego4k.mutations`: the tracer and the parser, on the cases of the suite.

`./gradlew -q :builtins-stdlib-impure:opaCase -Pnote='<regex>'` shows one case of the suite.
`./gradlew -q :builtins-stdlib-impure:regoEval -Pq='<query>'` evaluates a query.

## Dependencies

- [`rego4k-builtins-stdlib-pure`](../stdlib/README.md) (`api`), and through it [`rego4k-core`](../../core/README.md).
- No third-party libraries.
