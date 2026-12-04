package rego4k.stdlib

import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.stdlib.aggregates.Aggregates
import rego4k.stdlib.arrays.Arrays
import rego4k.stdlib.bits.Bits
import rego4k.stdlib.comparisons.Comparisons
import rego4k.stdlib.conversions.Conversions
import rego4k.stdlib.cryptography.Cryptography
import rego4k.stdlib.encodings.Encodings
import rego4k.stdlib.globs.Globs
import rego4k.stdlib.graphql.GraphQL
import rego4k.stdlib.graphs.Graphs
import rego4k.stdlib.net.Net
import rego4k.stdlib.numbers.Numbers
import rego4k.stdlib.objects.JsonSchema
import rego4k.stdlib.objects.Objects
import rego4k.stdlib.providers.Providers
import rego4k.stdlib.regex.GlobsMatch
import rego4k.stdlib.regex.Regex
import rego4k.stdlib.regex.RegexCache
import rego4k.stdlib.regex.RegexEngine
import rego4k.stdlib.rego.Rego
import rego4k.stdlib.semver.Semver
import rego4k.stdlib.sets.Sets
import rego4k.stdlib.strings.Strings
import rego4k.stdlib.time.FixedClock
import rego4k.stdlib.time.Time
import rego4k.stdlib.tokens.Tokens
import rego4k.stdlib.tracing.Tracing
import rego4k.stdlib.types.Types
import rego4k.stdlib.units.Units
import rego4k.stdlib.uri.Uri
import rego4k.stdlib.uuid.Uuid

/**
 * The pure builtins of each category, in the order of the OPA policy reference, without the builtins that compile a
 * regex.
 */
private val pureWithoutRegex by lazy {
    Builtins.of(
        Comparisons.all +
            Numbers.all +
            Aggregates.all +
            Arrays.all +
            Sets.all +
            Objects.all +
            Strings.all +
            GlobsMatch.all +
            Globs.all +
            Bits.all +
            Conversions.all +
            Units.all +
            Types.all +
            Encodings.all +
            Tokens.all +
            Time.all +
            Cryptography.all +
            Graphs.all +
            GraphQL.all +
            Providers.all +
            Net.all +
            Uri.all +
            Uuid.all +
            Semver.all +
            Rego.all +
            Tracing.all
    ) + Builtins.of(clockBuiltins { name, type, description, fn -> Builtin.Pure(name, type, description = description) { args -> fn(FixedClock, args) } })
}

/**
 * OPA's standard library. To use it, `import rego4k.stdlib.stdlib`. Its sets of builtins are:
 * - `Builtins.stdlib.pure(regex)`, in this module.
 * - `Builtins.stdlib.provided`, in the module `rego4k-builtins-stdlib-provided`.
 * - `Builtins.stdlib.impure`, in the module `rego4k-builtins-stdlib-impure`.
 * - `Builtins.stdlib.all(regex)`, in the module `rego4k-builtins-stdlib`: all the builtins of OPA's library that
 *   rego4k has.
 *
 * You must give a [RegexEngine] to get the pure builtins. The builtins that compile a regex use it, and the engines
 * give different results:
 * - `JavaRegexEngine` uses `java.util.regex`. It needs no dependency, but it differs from OPA in syntax, in semantics
 *   and in running time. The README of `modules/builtins/re2` gives the differences.
 * - `Re2Engine`, in the module `rego4k-builtins-re2`, gives OPA's regex behaviour.
 *
 * ```
 * Builtins.stdlib.pure(Re2Engine)                              // the pure builtins, with OPA's regex behaviour
 * Builtins.stdlib.pure(JavaRegexEngine)                        // the pure builtins, with a regex behaviour that differs from OPA
 * Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided   // and the provided builtins
 * Builtins.stdlib.all(Re2Engine)                               // all the builtins of OPA's library
 * ```
 */
object Stdlib {
    /**
     * The pure builtins of OPA's standard library (see `Builtin.Pure`), without the `yaml.*` builtins. A query that
     * calls only these builtins gives the same result for the same input and data.
     *
     * The builtins that compile a regex use [regex]: the `regex.*` builtins except `regex.globs_match`, and
     * `json.verify_schema` and `json.match_schema`. `JavaRegexEngine` differs from OPA in syntax, in semantics and in
     * running time (see the README of `modules/builtins/re2`). `Re2Engine` gives OPA's regex behaviour. Each call
     * gives new regex builtins, with their own cache of compiled patterns.
     *
     * The builtins that read the clock (see [clockBuiltins]) know only UTC and the fixed offsets of a timestamp text,
     * and they do not know the time of the query. For the time of the query and the time zone data, add
     * `Builtins.stdlib.provided`. For the impure builtins of OPA, add `Builtins.stdlib.impure`.
     */
    fun pure(regex: RegexEngine): Builtins {
        val regexes = RegexCache(regex)
        return pureWithoutRegex + Builtins.of(Regex.all(regexes) + JsonSchema(regexes).all)
    }
}

/** OPA's standard library (see [Stdlib]). */
val Builtins.Companion.stdlib: Stdlib
    get() = Stdlib
