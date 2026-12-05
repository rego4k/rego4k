package rego4k.http4k

import com.ubertob.kondor.json.JAny
import com.ubertob.kondor.json.jsonnode.JsonNodeObject
import com.ubertob.kondor.json.num
import com.ubertob.kondor.json.str
import org.http4k.format.Jackson
import org.http4k.format.KondorJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.sources.builders.FieldsSource
import rego4k.values.Str
import rego4k.values.Value

/** A JSON tree of the converter of the application is a source that the policy reads in parts. */
class JsonSourcesTest {
    data class Order(val id: String, val total: Int)

    object JOrder : JAny<Order>() {
        private val id by str(Order::id)
        private val total by num(Order::total)
        override fun JsonNodeObject.deserializeOrThrow() = Order(+id, +total)
    }

    private val policy = Rego(Builtins.Pure.stdlib(Re2Engine)).compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\nr := [input.order.id, count(input.order)]")))

    @Test
    fun `the policy reads the parts of the JSON tree that it needs`() {
        for (json in listOf(Jackson, KondorJson { register(JOrder) })) {
            val recorded = policy.prepare("data.p.r").recorded(FieldsSource(mapOf("order" to { json.sourceOf(Order("o-1", 7)) })))
            assertEquals(Value.of(listOf("o-1", 2)), recorded.result.expressions.single().single())
            val read = recorded.reads.compact().filter { it.root == "input" }.map { read -> read.path.joinToString(".") { (it as Str).value } + ":" + read.aspect }
            assertEquals(listOf("order.id:VALUE", "order:SIZE"), read)
        }
    }

    @Test
    fun `a JSON array and an absent path`() {
        val source = Jackson.source(Jackson.parse("""{"a": [1, {"b": 2}]}"""))
        val value = Rego(Builtins.Pure.stdlib(Re2Engine)).compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\nr := [input.a[1].b, count(input.a), object.get(input, \"x\", 0), input.a[0]]")))
            .prepare("data.p.r").recorded(source).result.expressions.single().single()
        assertEquals(Value.of(listOf(2, 2, 0, 1)), value)
    }
}
