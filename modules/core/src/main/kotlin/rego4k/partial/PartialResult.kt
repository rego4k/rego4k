package rego4k.partial

import rego4k.ast.Body
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.partial.terms.arrayOf
import rego4k.partial.terms.transform
import rego4k.ast.encodings.AstJson
import rego4k.partial.saves.SupportModule
import rego4k.partial.saves.SupportRule
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The result of a partial evaluation: the residual [queries] and the [support] modules that they refer to. The query
 * is true if one of the [queries] is true. No query means that the query is never true. An empty query is always true.
 */
class PartialResult(val queries: List<Body>, val support: List<SupportModule>) {
    /** The [queries] as OPA's AST JSON, as `opa eval --partial --format json` writes them. */
    fun queriesJson(): List<Value> = queries.map(::body)

    /** The [support] modules as OPA's AST JSON, in the order of their packages. */
    fun supportJson(): List<Value> = support.sortedBy { it.pkg.joinToString(".") }.map { module ->
        Obj.of(
            "package" to Obj.of("path" to Arr(module.pkg.map(JSON::term))),
            "rules" to Arr(module.rules.map(::rule)),
        )
    }

    /** [b] as JSON. A call `print(a, b)` is OPA's call `internal.print([a, b])`. */
    private fun body(b: Body): Value = Arr(b.mapIndexed { i, e ->
        JSON.expr(transform(e) { t -> if (t is Call && t.opName == "print") Call(PRINT, listOf(arrayOf(t.args))) else null }, i)
    })

    private fun rule(r: SupportRule): Value {
        val head = listOfNotNull(
            r.name?.let { "name" to Str(it) },
            "ref" to Arr(r.ref.map(JSON::term)),
            r.args?.let { "args" to Arr(it.map(JSON::term)) },
            r.key?.let { "key" to JSON.term(it) },
            r.value?.let { "value" to JSON.term(it) },
        )
        return Obj.of(*listOfNotNull("head" to Obj.of(*head.toTypedArray()), "body" to body(r.body), if (r.isDefault) "default" to Bool.TRUE else null).toTypedArray())
    }

    private companion object {
        val JSON = AstJson(notNodes = false)

        /** The operator of OPA's call of `print`. */
        val PRINT = Ref(Var("internal"), listOf(Scalar(Str("print"))))
    }
}
