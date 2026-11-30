package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.stdlib.stdlib
import rego4k.values.*

/**
 * Queries that gave a different result from OPA 1.23.0 before a fix. Each expected result comes from
 * `opa eval -f json '<query>' | jq -c '[.result[].bindings]'`. The test compares the results as a set, as OPA does.
 */
class OpaResultsTest {

    @Test
    fun `a ref binds a var that another term of the same composite reads`() {
        val a = """"a":["p","q"]"""
        assertResult("""[{$a,"x":0,"y":["p",0]},{$a,"x":1,"y":["q",1]}]""", """a := ["p","q"]; y := [a[x], x]""")
        assertResult("""[{$a,"x":0,"y":[0,"p"]},{$a,"x":1,"y":[1,"q"]}]""", """a := ["p","q"]; y = [x, a[x]]""")
        assertResult("""[{$a,"x":0,"y":["p",0]},{$a,"x":1,"y":["q",1]}]""", """a := ["p","q"]; [a[x], x] = y""")
        assertResult("""[{$a,"x":0,"y":[["p"],0]},{$a,"x":1,"y":[["q"],1]}]""", """a := ["p","q"]; y := [[a[x]], x]""")
        assertResult("""[{$a,"x":0,"y":{"0":"p"}},{$a,"x":1,"y":{"1":"q"}}]""", """a := ["p","q"]; y := {x: a[x]}""")
        assertResult("""[{$a,"x":0,"y":[0,"p"]},{$a,"x":1,"y":[1,"q"]}]""", """a := ["p","q"]; y := {a[x], x}""")
        assertResult("""[{$a,"x":0,"y":2},{$a,"x":1,"y":2}]""", """a := ["p","q"]; y := count([a[x], x])""")
        assertResult(
            """[{"y":[["p",0],["q",1]]}]""",
            "y := data.p.r",
            "package p\n\na := [\"p\", \"q\"]\n\nr contains y if y := [a[x], x]\n",
        )
    }

    private fun assertResult(expectedJson: String, query: String, module: String? = null, data: String = "{}") {
        val modules = module?.let { mapOf(RegoFileName("p.rego") to RegoFile(it)) } ?: emptyMap()
        val results = Rego(Builtins.stdlib).compile(modules).query(query, data = JsonReader.parse(data), strictBuiltinErrors = true)
        // A JSON round trip makes each set an array, as in the output of OPA.
        val actual = JsonReader.parse(JsonWriter.write(Arr(results.map { bindings -> Obj(bindings.map { (name, value) -> Str(name) to value }) })).toString())
        assertEquals((JsonReader.parse(expectedJson) as Arr).items.toSet(), (actual as Arr).items.toSet())
    }
}
