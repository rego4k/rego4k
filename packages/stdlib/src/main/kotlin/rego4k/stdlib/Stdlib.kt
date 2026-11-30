package rego4k.stdlib

import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinContext
import rego4k.builtins.BuiltinException
import rego4k.builtins.Builtins
import rego4k.values.Value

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

internal fun b(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> Value?) =
    Builtin(name, arity, fn)

internal fun err(msg: String) =
    BuiltinException(msg)


