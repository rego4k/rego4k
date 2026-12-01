package rego4k.stdlib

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
import rego4k.stdlib.http.Http
import rego4k.stdlib.net.Net
import rego4k.stdlib.numbers.Numbers
import rego4k.stdlib.objects.JsonSchema
import rego4k.stdlib.objects.Objects
import rego4k.stdlib.opa.Opa
import rego4k.stdlib.providers.Providers
import rego4k.stdlib.regex.GlobsMatch
import rego4k.stdlib.regex.JavaRegexEngine
import rego4k.stdlib.regex.Regex
import rego4k.stdlib.regex.RegexCache
import rego4k.stdlib.regex.RegexEngine
import rego4k.stdlib.rego.Rego
import rego4k.stdlib.semver.Semver
import rego4k.stdlib.sets.Sets
import rego4k.stdlib.strings.Strings
import rego4k.stdlib.time.Time
import rego4k.stdlib.tokens.Tokens
import rego4k.stdlib.tracing.Tracing
import rego4k.stdlib.types.Types
import rego4k.stdlib.units.Units
import rego4k.stdlib.uri.Uri
import rego4k.stdlib.uuid.Uuid

/** The pure builtins of each category, in the order of the OPA policy reference. */
private val stdlib by lazy {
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
    ) + Builtins.regex(JavaRegexEngine)
}

/** The impure builtins of each category, in the order of the OPA policy reference. */
private val impure by lazy {
    Builtins.of(
        Numbers.impure +
            Tokens.impure +
            Time.impure +
            Http.impure +
            Net.impure +
            Uuid.impure +
            Opa.impure
    )
}

/**
 * The pure builtins of OPA's standard library (see `Builtin.Pure`), without the `yaml.*` builtins. A query that calls
 * only these builtins gives the same result for the same input, data and timestamp. For the impure builtins of OPA,
 * add [impure]: `Builtins.stdlib + Builtins.impure`.
 *
 * The builtins that compile a regex use `java.util.regex`, which is not RE2. For OPA's regex semantics, add the
 * builtins of `rego4k-builtins-re2`: `Builtins.stdlib + Builtins.re2`.
 */
val Builtins.Companion.stdlib
    get() = rego4k.stdlib.stdlib

/**
 * The impure builtins of OPA's standard library (see `Builtin.Impure`): `rand.intn`, `uuid.rfc4122`, `http.send`,
 * `net.lookup_ip_addr` and `opa.runtime`. Add them after [stdlib]: `Builtins.stdlib + Builtins.impure`.
 * An application that adds them cannot reproduce the result of a query that calls them.
 *
 * They also replace the builtins of [stdlib] that read a zone: `time.parse_ns`, `time.date`, `time.clock`,
 * `time.weekday`, `time.format`, `time.add_date` and `time.diff`. The builtins of [stdlib] know only UTC and the fixed
 * offsets of a timestamp text. The builtins of [impure] also know the named zones, `Local` and the zone abbreviations.
 *
 * They also replace `io.jwt.encode_sign` and `io.jwt.encode_sign_raw`. The builtins of [stdlib] sign with `HS*`, `RS*`
 * and `EdDSA`. The builtins of [impure] also sign with `ES*` and `PS*`, whose signatures use a random value.
 */
val Builtins.Companion.impure
    get() = rego4k.stdlib.impure

/**
 * The builtins that compile a regex, with [engine]: the `regex.*` builtins except `regex.globs_match`, and
 * `json.verify_schema` and `json.match_schema`. Add them after `Builtins.stdlib` to replace its builtins with the same names.
 */
fun Builtins.Companion.regex(engine: RegexEngine): Builtins {
    val regexes = RegexCache(engine)
    return Builtins.of(Regex.all(regexes) + JsonSchema(regexes).all)
}
