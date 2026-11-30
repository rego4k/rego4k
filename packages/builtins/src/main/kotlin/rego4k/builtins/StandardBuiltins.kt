package rego4k.builtins

import rego4k.builtin.*
import rego4k.value.*

/**
 * OPA's standard library: the builtins of OPA, the operators included, except the `yaml.*` builtins.
 * Those are in `rego4k-yaml` (`YamlBuiltins.all`), so that the snakeyaml dependency is optional.
 */
object StandardBuiltins {
    val all: Builtins by lazy {
        Builtins.of(Operators.all + Aggregates.all + Types.all + Strings.all + Collections.all + Encoding.all + Regex.all +
            Misc.all + Net.all + TimeBuiltins.all + UriBuiltins.all + Extra.all + Jwt.all + Aws.all + X509.all + HttpSend.all + GlobsMatch.all + GoTemplate.all + JsonSchema.all + RegoAst.all + GraphQL.all)
    }
}

internal fun b(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> Value?) = Builtin(name, arity, fn)

internal fun err(msg: String) = BuiltinException(msg)


