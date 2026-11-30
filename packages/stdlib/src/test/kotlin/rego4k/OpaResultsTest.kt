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

    @Test
    fun `a newer with replaces an older with of data that it covers`() {
        val rule = "package a\n\nr := 1\n"
        val data = """{"a":{"c":2},"d":{"e":3}}"""
        for ((module, baseData) in listOf(null to "{}", rule to "{}", null to data, rule to data)) {
            assertResult("""[{"x":{}}]""", "x := data.a with data.a.b as 1 with data.a as {}", module, baseData)
            assertResult("""[{"x":{"b":1}}]""", "x := data.a with data.a as {} with data.a.b as 1", module, baseData)
            assertResult("[]", "x := data.a.b with data.a.b as 1 with data.a as {}", module, baseData)
            assertResult("""[{"x":5}]""", """x := data.a.b with data.a.b.c as 1 with data.a as {"b": 5}""", module, baseData)
            assertResult("""[{"x":5}]""", """x := data.a.b.c with data.a.b.c as 1 with data.a as {"b": {"c": 5}}""", module, baseData)
        }
        assertResult("""[{"x":{"b":2}}]""", "x := data.a with data.a.b as 1 with data.a.b as 2")
        assertResult("""[{"x":{"b":2,"r":1}}]""", "x := data.a with data.a.b as 1 with data.a.b as 2", rule)
        assertResult("""[{"x":{"b":1,"c":2,"r":1}}]""", "x := data.a with data.a.b as 1 with data.a.c as 2", rule, data)
        assertResult("""[{"x":{"a":{}}}]""", "x := data with data.a.b as 1 with data.a as {}", rule)
    }

    @Test
    fun `a query binds the output argument of a user function`() {
        val module = "package example\n\ng(x, y) := x + y\n"
        assertResult("""[{"z":5}]""", "data.example.g(2, 3, z)", module)
        assertResult("[]", "z := 3; data.example.g(2, 3, z)", module)
        assertResult("""[{"z":5}]""", "z := 5; data.example.g(2, 3, z)", module)
        assertResult("[]", "data.example.g(2, 3, 6)", module)
        assertResult("""[{"y":[5]}]""", "y := [z | data.example.g(2, 3, z)]", module)
        assertResult("""[{"a":[1,2],"i":0,"z":4},{"a":[1,2],"i":1,"z":5}]""", "a := [1, 2]; data.example.g(a[i], 3, z)", module)
    }

    private fun assertResult(expectedJson: String, query: String, module: String? = null, data: String = "{}") {
        val modules = module?.let { mapOf(RegoFileName("p.rego") to RegoFile(it)) } ?: emptyMap()
        val results = Rego(Builtins.stdlib).compile(modules).query(query, data = JsonReader.parse(data), strictBuiltinErrors = true)
        // A JSON round trip makes each set an array, as in the output of OPA.
        val actual = JsonReader.parse(JsonWriter.write(Arr(results.map { bindings -> Obj(bindings.map { (name, value) -> Str(name) to value }) })).toString())
        assertEquals((JsonReader.parse(expectedJson) as Arr).items.toSet(), (actual as Arr).items.toSet())
    }
}
