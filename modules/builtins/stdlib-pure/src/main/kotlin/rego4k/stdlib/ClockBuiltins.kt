package rego4k.stdlib

import rego4k.builtins.Builtin
import rego4k.stdlib.cryptography.X509
import rego4k.stdlib.time.Clock
import rego4k.stdlib.time.ClockBuiltin
import rego4k.stdlib.time.Time
import rego4k.stdlib.tokens.Tokens

/**
 * The builtins that read a [Clock], made with [builtin]:
 * - `time.now_ns`: the time of the query.
 * - `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`, `time.format`, `time.add_date` and `time.diff`: a
 *   zone, if the operand names one.
 * - `io.jwt.decode_verify`: the time of the query, if the constraints have no `time`.
 * - `crypto.x509.parse_and_verify_certificates` and `crypto.x509.parse_and_verify_certificates_with_options`: the time of
 *   the query, if the options have no `CurrentTime`.
 *
 * `Builtins.Pure.stdlib(regex)` has these builtins as pure builtins, with UTC and the fixed offsets only, and without the time of
 * the query. This function is public, because the module `rego4k-builtins-stdlib-provided` makes them as provided
 * builtins, with the time of the query and the time zone data.
 */
fun <B : Builtin> clockBuiltins(builtin: ClockBuiltin<B>): List<B> =
    Time.clockBuiltins(builtin) + Tokens.clockBuiltins(builtin) + X509.clockBuiltins(builtin)
