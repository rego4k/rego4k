@file:JvmName("PureBuiltins")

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
 * The pure builtins of OPA's standard library (see `Builtin.Pure`), without the `yaml.*` builtins. A query that calls
 * only these builtins gives the same result for the same input and data. To use them, `import rego4k.stdlib.stdlib`.
 *
 * You must give a [RegexEngine], so that each application chooses its regex engine explicitly. The builtins that
 * compile a regex use [regex]: the `regex.*` builtins except `regex.globs_match`, and `json.verify_schema` and
 * `json.match_schema`. The engines give different results:
 * - `JavaRegexEngine` uses `java.util.regex`. It needs no dependency, but it differs from OPA in syntax, in semantics
 *   and in running time. The README of `modules/builtins/re2` gives the differences.
 * - `Re2Engine`, in the module `rego4k-builtins-re2`, gives OPA's regex behaviour.
 *
 * Each call gives new regex builtins, with their own cache of compiled patterns.
 *
 * The builtins that read the clock (see [clockBuiltins]) know only UTC and the fixed offsets of a timestamp text, and
 * they do not know the time of the query. For the time of the query and the time zone data, add
 * `Builtins.Provided.stdlib`. For the impure builtins of OPA, add `Builtins.Impure.stdlib`. For all the builtins of
 * OPA's library, use `Builtins.stdlib(regex)` of the module `rego4k-builtins-stdlib`.
 *
 * ```
 * Builtins.Pure.stdlib(Re2Engine)                              // the pure builtins, with OPA's regex behaviour
 * Builtins.Pure.stdlib(JavaRegexEngine)                        // the pure builtins, with a regex behaviour that differs from OPA
 * Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib   // and the provided builtins
 * ```
 */
fun Builtins.Pure.stdlib(regex: RegexEngine): Builtins {
    val regexes = RegexCache(regex)
    return pureWithoutRegex + Builtins.of(Regex.all(regexes) + JsonSchema(regexes).all)
}

/** The pure builtins of OPA's standard library, for callers that do not use Kotlin object extensions. */
fun stdlib(regex: RegexEngine): Builtins = Builtins.Pure.stdlib(regex)
