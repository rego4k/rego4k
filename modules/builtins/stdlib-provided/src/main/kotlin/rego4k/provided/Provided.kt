package rego4k.provided

import rego4k.builtins.Builtins
import rego4k.provided.opa.Opa
import rego4k.provided.time.Time
import rego4k.stdlib.Stdlib

/** The provided builtins of each category, in the order of the OPA policy reference. */
private val provided by lazy { Builtins.of(Time.all + Opa.all) }

/**
 * The provided builtins of OPA's standard library (see `Builtin.Provided`): the builtins that read the time of the
 * query, the time zone data, the local zone or the runtime. Add them after the pure builtins:
 * `Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided`. A query records each provided value that it reads, so
 * that its result can be reproduced. To use them, `import rego4k.provided.provided`.
 *
 * They replace the pure builtins that read the clock (see `clockBuiltins`): `time.now_ns`, the `time.*` builtins that
 * read a zone, `io.jwt.decode_verify` and the verification of x509 certificate chains. The pure builtins know only UTC
 * and the fixed offsets of a timestamp text, and not the time of the query. These builtins also know the time of the
 * query, the named zones, `Local` and the zone abbreviations. They also add `opa.runtime`.
 */
val Stdlib.provided: Builtins
    get() = rego4k.provided.provided
