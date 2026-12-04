package rego4k.server.openapi

import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.server.TestServers
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml
import java.io.File
import rego4k.re2.Re2Engine

/**
 * rego4k's OpenAPI description has the routes, the parameters and the response codes of OPA's community OpenAPI
 * description (`opa-openapi.yaml`, next to this file), on each operation that both have. That file describes OPA
 * 0.28.0. Where OPA 1.23.0 or rego4k differs from it, [differences] lists each difference with its reason. The
 * contract cases (`OpaContract`) show the behaviour of OPA 1.23.0, and they win over the file.
 */
class OpenApiCompatibilityTest {
    /** An operation of an OpenAPI description: a method on a path, for example `post /v1/data/{path}`. */
    data class Operation(val method: String, val path: String) {
        override fun toString() = "$method $path"
    }

    /** What the test compares on an operation: its parameters (`query bundles`) and its response codes. */
    data class Facts(val parameters: Set<String>, val responses: Set<String>)

    /** A difference from OPA's file: an operation that rego4k does not have, or a parameter or a response code. */
    sealed interface Difference {
        val operation: Operation
        val reason: String

        /** rego4k does not have the operation of OPA's file. */
        data class Missing(override val operation: Operation, override val reason: String) : Difference

        /** rego4k has the [parameter] (`query provided`) and OPA's file does not, or the reverse if [added] is false. */
        data class Parameter(override val operation: Operation, val parameter: String, val added: Boolean, override val reason: String) : Difference

        /** rego4k has the response [code] and OPA's file does not, or the reverse if [added] is false. */
        data class Response(override val operation: Operation, val code: String, val added: Boolean, override val reason: String) : Difference
    }

    private val differences: List<Difference> = DIFFERENCES

    @Test
    fun `each operation of OPA's file that rego4k has gives the same parameters and response codes, except the listed differences`() {
        val opa = facts(yaml(File("src/test/kotlin/rego4k/server/openapi/opa-openapi.yaml").readText()))
        val rego4k = facts(JsonReader.parse(TestServers.server()(Request(GET, "/openapi.json").header("Authorization", "Bearer alice")).bodyString()) as Obj)
        val missing = differences.filterIsInstance<Difference.Missing>().map { it.operation }.toSet()
        assertEquals(opa.keys - missing, opa.keys.intersect(rego4k.keys), "the operations of OPA's file that rego4k has")
        for (operation in opa.keys.intersect(rego4k.keys)) {
            val parameters = differences.filterIsInstance<Difference.Parameter>().filter { it.operation == operation }
            val responses = differences.filterIsInstance<Difference.Response>().filter { it.operation == operation }
            val expected = Facts(
                opa.getValue(operation).parameters + parameters.filter { it.added }.map { it.parameter } - parameters.filter { !it.added }.map { it.parameter }.toSet(),
                opa.getValue(operation).responses + responses.filter { it.added }.map { it.code } - responses.filter { !it.added }.map { it.code }.toSet(),
            )
            assertEquals(expected, rego4k.getValue(operation), "$operation")
        }
    }

    @Test
    fun `each listed difference is real`() {
        val opa = facts(yaml(File("src/test/kotlin/rego4k/server/openapi/opa-openapi.yaml").readText()))
        for (difference in differences) {
            val facts = opa[difference.operation]
            when (difference) {
                is Difference.Missing -> assertEquals(true, facts != null, "$difference")
                is Difference.Parameter -> assertEquals(!difference.added, difference.parameter in facts!!.parameters, "$difference")
                is Difference.Response -> assertEquals(!difference.added, difference.code in facts!!.responses, "$difference")
            }
        }
    }

    /** The YAML [text] as a value, with the builtin `yaml.unmarshal` of rego4k. */
    private fun yaml(text: String): Obj = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml).compile(emptyMap()).eval("yaml.unmarshal(input)", Str(text)) as Obj

    /** The facts of each operation of the OpenAPI description [doc], with the `$ref` of each parameter resolved. */
    private fun facts(doc: Obj): Map<Operation, Facts> {
        val components = (doc["components"] as? Obj)?.get(Str("parameters")) as? Obj ?: Obj.EMPTY
        fun parameter(p: Value): String {
            val resolved = ((p as Obj)["\$ref"] as? Str)?.let { components[Str(it.value.substringAfterLast('/'))] as Obj } ?: p
            return "${(resolved["in"] as Str).value} ${(resolved["name"] as Str).value}"
        }
        return (doc["paths"] as Obj).entries.flatMap { (path, item) ->
            val shared = ((item as Obj)["parameters"] as? Arr)?.items.orEmpty().map(::parameter)
            item.entries.filter { (method, _) -> (method as Str).value in METHODS }.map { (method, operation) ->
                val parameters = ((operation as Obj)["parameters"] as? Arr)?.items.orEmpty().map(::parameter)
                Operation((method as Str).value, (path as Str).value) to
                    Facts((shared + parameters).toSet(), ((operation["responses"] as Obj).keys.map { (it as Str).value }).toSet())
            }
        }.toMap()
    }

    private companion object {
        val METHODS = setOf("get", "put", "post", "patch", "delete")
    }
}
