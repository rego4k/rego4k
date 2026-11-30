package rego4k.stdlib

import rego4k.builtins.Builtins
import rego4k.stdlib.cryptography.Cryptography
import rego4k.stdlib.tokens.Tokens
import rego4k.stdlib.aggregates.Aggregates
import rego4k.stdlib.comparisons.Comparisons
import rego4k.stdlib.conversions.Conversions
import rego4k.stdlib.numbers.Numbers
import rego4k.stdlib.sets.Sets
import rego4k.stdlib.types.Types
import rego4k.stdlib.arrays.Arrays
import rego4k.stdlib.graphs.Graphs
import rego4k.stdlib.objects.Objects
import rego4k.stdlib.strings.Strings
import rego4k.stdlib.regex.Regex
import rego4k.stdlib.globs.Globs
import rego4k.stdlib.bits.Bits
import rego4k.stdlib.units.Units
import rego4k.stdlib.semver.Semver
import rego4k.stdlib.opa.Opa
import rego4k.stdlib.tracing.Tracing
import rego4k.stdlib.time.Time
import rego4k.stdlib.http.Http

private val stdlib by lazy {
    Builtins.of(
        Comparisons.all +
                Numbers.all +
                Aggregates.all +
                Sets.all +
                Types.all +
                Conversions.all +
                Strings.all +
                Arrays.all +
                Objects.all +
                Graphs.all +
                Encoding.all +
                Regex.all +
                Globs.all +
                Bits.all +
                Units.all +
                Semver.all +
                Opa.all +
                Tracing.all +
                Net.all +
                Time.all +
                UriBuiltins.all +
                Tokens.all +
                Aws.all +
                Cryptography.all +
                Http.all +
                RegoAst.all +
                GraphQL.all
    )
}

val Builtins.Companion.stdlib
    get() = rego4k.stdlib.stdlib
