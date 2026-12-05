# rego4k-builtins-stdlib-impure

`rego4k-builtins-stdlib-impure` holds the impure builtins of OPA's standard library: `Builtins.Impure.stdlib`.

## Contents

An impure builtin reaches outside the query: randomness or the network. A query that calls it can be reproduced only
from a record of its calls (`CallRecorder`), which holds what the filter of each builtin allows (see [A builtin is pure, provided or impure](https://rego4k.dev/builtins/#a-builtin-is-pure-provided-or-impure)).
`Builtins.Impure.stdlib` holds these builtins:
- **The network:** `http.send`, with `java.net.http`, and `net.lookup_ip_addr`, with the DNS of the host.
- **Randomness:** `rand.intn` and `uuid.rfc4122`. One query gives the same value for the same arguments.
- **Random signatures:** `io.jwt.encode_sign` and `io.jwt.encode_sign_raw`, also with `ES*` and `PS*`. These
  signatures use a random value, so two signatures of the same token differ.

The JWT builtins replace the pure builtins with the same names in `Builtins.Pure.stdlib(regex)`. Thus add
`Builtins.Impure.stdlib` after `Builtins.Pure.stdlib(regex)`:

```kotlin
import rego4k.full.stdlib
import rego4k.impure.stdlib
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Impure.stdlib)   // the pure and the impure builtins
val full = Rego(Builtins.stdlib(Re2Engine))                             // all the builtins of OPA's library
```

For `http.send` on an http4k `HttpHandler`, add `Builtins.httpSend(handler)` of [`rego4k-builtins-http4k-send`](../http4k-send/README.md)
after `Builtins.Impure.stdlib`.

## Why it is a separate module

An application that must give reproducible results uses only `Builtins.Pure.stdlib(regex)` and `Builtins.Provided.stdlib`. Without this module, it does not get
the code of the impure builtins. Its dependencies show that it cannot call an impure builtin by mistake.

The module holds only impure builtins. `PackageDependenciesTest` fails if the module uses `Builtin.Pure` or
`Builtin.Provided`, and it lists the packages of `rego4k-builtins-stdlib-pure` that the module uses.

## Tests

The tests of this module have the full library (they also depend on `rego4k-builtins-stdlib`). Thus they hold
the tests that need all the builtins of OPA:
- `OpaConformanceTest`: the 2538 cases of OPA's conformance suite and the cases of rego4k in `cases/`, with `Re2Engine`
  and with `JavaRegexEngine`. Each run writes `build/opa-report.tsv`.
- `ShakenBuiltinsConformanceTest`: the builtins that a shaken bundle lists, for each case of the suite.
- `rego4k.kinds`: the kind of each builtin against the lists in `README.md`, a pure `Rego`, and the pure JWT builtins
  against the impure ones.
- `rego4k.tracers` and `rego4k.mutations`: the tracer and the parser, on the cases of the suite.

`./gradlew -q :builtins-stdlib-impure:opaCase -Pnote='<regex>'` shows one case of the suite.
`./gradlew -q :builtins-stdlib-impure:regoEval -Pq='<query>'` evaluates a query.

## Dependencies

- [`rego4k-builtins-stdlib-pure`](../stdlib-pure/README.md) (`api`), and through it [`rego4k-core`](../../core/README.md).
- No third-party libraries.
