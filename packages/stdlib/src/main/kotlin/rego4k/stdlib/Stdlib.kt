package rego4k.stdlib

import rego4k.builtins.Builtins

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
                Jwt.all +
                Aws.all +
                X509.all +
                HttpSend.all +
                GlobsMatch.all +
                GoTemplate.all +
                JsonSchema.all +
                RegoAst.all +
                GraphQL.all
    )
}

val Builtins.Companion.stdlib
    get() = rego4k.stdlib.stdlib
