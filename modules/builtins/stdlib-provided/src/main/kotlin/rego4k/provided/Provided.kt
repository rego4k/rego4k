package rego4k.provided

import rego4k.builtins.Builtins
import rego4k.provided.opa.Opa
import rego4k.provided.time.Time

/** The provided builtins of each category, in the order of the OPA policy reference. */
private val provided by lazy { Builtins.of(Time.all + Opa.all) }

/**
 * The provided builtins of OPA's standard library (see `Builtin.Provided`): the builtins that read the time of the
 * query, the time zone data, the local zone or the runtime. Add them after `Builtins.stdlib`:
 * `Builtins.stdlib + Builtins.provided`. A query records each provided value that it reads, so that its result can be
 * reproduced.
 *
 * They replace the builtins of `Builtins.stdlib` that read the clock (see `clockBuiltins`): `time.now_ns`, the `time.*`
 * builtins that read a zone, `io.jwt.decode_verify` and the verification of x509 certificate chains. The builtins of
 * `Builtins.stdlib` know only UTC and the fixed offsets of a timestamp text, and not the time of the query. These
 * builtins also know the time of the query, the named zones, `Local` and the zone abbreviations. They also add
 * `opa.runtime`.
 */
val Builtins.Companion.provided
    get() = rego4k.provided.provided
