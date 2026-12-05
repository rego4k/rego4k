package rego4k.server.api

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.refToName
import rego4k.ast.traversals.nodes
import rego4k.errors.RegoException

/**
 * The builtins that a query of a client cannot use on the Query API and the Compile API. By default the set is
 * `http.send`, as in OPA. With `http.send`, a client could make the server send requests into its network. A policy of
 * the server can call it, because the server operator writes the policy, not the client.
 *
 * To restrict more builtins, give their [names]: `UnsafeBuiltins(setOf("http.send", "net.lookup_ip_addr"))`. To turn
 * the restriction off, use [DANGEROUSLY_ALLOW_ALL]. First read the danger that it documents.
 */
class UnsafeBuiltins(val names: Set<String> = setOf("http.send")) {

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

    companion object {
        /**
         * No unsafe builtin: a query of a client can call any builtin, `http.send` included. This turns off a safe
         * default, so its name starts with `dangerously`.
         *
         * DANGER. With this, any caller of the Query API or the Compile API can make the server send HTTP requests to
         * any host that the server can reach. This is a server-side request forgery (SSRF) vector. A caller can reach
         * internal services, a cloud metadata endpoint and other hosts behind the firewall of the server, and can read
         * the responses in the result of the query.
         *
         * Use it only when every caller of the server is already trusted, for example on a private network with no
         * other users. Pair it with an http4k `Filter` on the `http.send` `HttpHandler` (see `rego4k-builtins-http4k-send`)
         * that allows only the hosts that a query may reach.
         */
        val DANGEROUSLY_ALLOW_ALL = UnsafeBuiltins(emptySet())
    }
}
