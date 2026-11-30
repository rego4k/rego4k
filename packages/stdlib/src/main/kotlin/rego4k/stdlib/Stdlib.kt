package rego4k.stdlib

import rego4k.builtins.Builtins
import rego4k.stdlib.cryptography.Cryptography
import rego4k.stdlib.tokens.Tokens

private val stdlib by lazy {
    Builtins.of(
        Operators.all +
                Aggregates.all +
                Types.all +
                Strings.all +
                Collections.all +
                Encoding.all +
                Regex.all +
                Misc.all +
                Net.all +
                TimeBuiltins.all +
                UriBuiltins.all +
                Extra.all +
                Tokens.all +
                Aws.all +
                Cryptography.all +
                HttpSend.all +
                GlobsMatch.all +
                JsonSchema.all +
                RegoAst.all +
                GraphQL.all
    )
}

val Builtins.Companion.stdlib
    get() = rego4k.stdlib.stdlib
