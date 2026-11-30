package rego4k.re2

import rego4k.builtins.Builtins
import rego4k.stdlib.regex

private val re2Builtins = Builtins.regex(Re2Engine)

/**
 * The builtins of `Builtins.stdlib` that compile a regex, with RE2 (re2j) as the engine: the `regex.*` builtins
 * except `regex.globs_match`, and `json.verify_schema` and `json.match_schema`. They have the syntax, the semantics
 * and the linear running time of Go's `regexp` package, as in OPA. Add them after `Builtins.stdlib`, so that they
 * replace the builtins with the same names:
 *
 * ```
 * Rego(Builtins.stdlib + Builtins.re2)
 * ```
 */
val Builtins.Companion.re2: Builtins get() = re2Builtins
