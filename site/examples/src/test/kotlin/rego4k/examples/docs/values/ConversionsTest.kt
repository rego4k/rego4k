package rego4k.examples.docs.values

import org.http4k.format.Moshi
import org.http4k.format.MoshiNode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.http4k.toValue
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import java.math.BigDecimal

/** The programs of the docs page "Values and conversion" (`site/content/pages/docs/values.md`). */
class ConversionsTest {
    @Test
    fun `Kotlin data gives a value, and the value gives Kotlin data`() {
        val (input, kotlin) = kotlinRoundTrip()
        assertEquals(SetV.of(Str("viewer")), ((input as Obj)["user"] as Obj)["roles"])
        val expected = mapOf(
            "method" to "GET",
            "path" to listOf("reports", BigDecimal(7)),
            "user" to mapOf("age" to BigDecimal(42), "name" to "alice", "roles" to setOf("viewer")),
        )
        assertEquals(expected, kotlin)
        assertEquals("{method=GET, path=[reports, 7], user={age=42, name=alice, roles=[viewer]}}", kotlin.toString())
    }

    @Test
    fun `core and Moshi read the same value`() {
        val body = """{"user": {"name": "alice", "age": 42}}"""
        val (withCore, withMoshi, node, text) = jsonValues(body)
        assertEquals(withCore, withMoshi)
        assertEquals(withCore, Moshi.toValue(node as MoshiNode))
        assertEquals("""{"user":{"age":42,"name":"alice"}}""", text)
    }
}
