package rego4k.builtins

import rego4k.*

/** OPA's standard library: all the builtins of OPA, the operators included. */
object StandardBuiltins {
    val all: Builtins by lazy {
        Builtins.of(Operators.all + Aggregates.all + Types.all + Strings.all + Collections.all + Encoding.all + Regex.all +
            Misc.all + Net.all + TimeBuiltins.all + UriBuiltins.all + Extra.all + Jwt.all + Aws.all + X509.all + HttpSend.all + GlobsMatch.all + GoTemplate.all + JsonSchema.all + RegoAst.all + GraphQL.all)
    }
}

internal fun b(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> Value?) = Builtin(name, arity, fn)

internal fun err(msg: String) = BuiltinException(msg)


