package rego4k.examples.library

import org.http4k.format.KondorJson
import org.http4k.format.Moshi
import rego4k.Rego
import rego4k.compile
import rego4k.engines.standard
import rego4k.examples.policies
import rego4k.http4k.parseValue
import rego4k.values.Value
import rego4k.re2.Re2Engine

/** The answer of the policy to a request: whether it allows the request, and the reasons, as Kotlin data. */
data class Answer(val allowed: Boolean, val reasons: Any?)

/**
 * The authorization of a service that called an OPA sidecar before. It compiles the policies one time, when the service
 * starts, and evaluates them for each request.
 */
class Authorization {
    // example library-compile
    private val policy = Rego.standard(Re2Engine).compile(policies)
    // example end

    /** The answer of the policy to the request with the JSON [requestBody]. */
    fun answer(requestBody: String): Answer {
        val input = Moshi.parseValue(requestBody)
        // example library-decide
        // true only if the value is true
        val allowed = policy.allowed("data.authz.allow", input)
        // any value, as Kotlin data
        val reasons = policy.eval("data.authz.reasons", input)?.toKotlin()
        // example end
        return Answer(allowed, reasons)
    }

    /** True if the policy allows bob, a viewer, to delete. */
    fun bobCanDelete(): Boolean {
        // example library-values
        val bob = Value.of(
            mapOf(
                "method" to "DELETE",
                "user" to mapOf("name" to "bob", "roles" to listOf("viewer"))
            )
        )
        // example end
        return allowed(bob)
    }

    // example library-prepare
    // parses and compiles the query one time
    private val allow = policy.prepare("data.authz.allow")

    fun allowed(input: Value): Boolean = allow.allowed(input)
    // example end
}

/** The value of the JSON [requestBody], read with Moshi and with Kondor. The two values are the same. */
fun inputs(requestBody: String): Pair<Value, Value> {
    // example library-input
    // http4k-format-moshi
    val withMoshi = Moshi.parseValue(requestBody)
    // http4k-format-kondor-json
    val withKondor = KondorJson().parseValue(requestBody)
    // example end
    return withMoshi to withKondor
}
