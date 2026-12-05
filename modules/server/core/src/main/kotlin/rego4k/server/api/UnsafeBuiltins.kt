package rego4k.server.api

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.refToName
import rego4k.ast.traversals.nodes
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile

/**
 * The builtins that a query of a client cannot use, as in OPA: `http.send`. With it, a client could send requests from
 * the server into its network. A policy of the server can call it, because a client does not write the policy.
 */
@Rego4kVolatile object UnsafeBuiltins {
    private val names = setOf("http.send")

    /**
     * Throws an error if the [query] uses an unsafe builtin, at any depth. A call is a use. A `with` modifier with the
     * builtin as its target or its value is a use too: `is_object(x) with is_object as http.send` sends a request.
     */
    fun check(query: Body) {
        for (node in nodes(query)) {
            if (node is Call && node.opName in names) {
                throw RegoException(RegoException.TYPE, "unsafe built-in function calls in expression: ${node.opName}", node.location)
            }
            if (node is Expr) {
                node.with.flatMap { listOf(it.target, it.value) }.filterIsInstance<Ref>().map(::refToName).find { it in names }?.let { name ->
                    throw RegoException(RegoException.COMPILE, "with keyword replacing built-in function: target must not be unsafe: \"$name\"", node.location)
                }
            }
        }
    }
}
