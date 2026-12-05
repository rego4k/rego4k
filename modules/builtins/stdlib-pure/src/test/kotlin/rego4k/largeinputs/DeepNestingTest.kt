package rego4k.largeinputs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml
import rego4k.stdlib.regex.JavaRegexEngine

/**
 * A value nested [N] levels deep must not use the stack in proportion to its depth. OPA accepts JSON and YAML with a
 * depth of up to 10000 (Go's `encoding/json` and go-yaml give "exceeded max depth" above it). Each case runs on a
 * thread with a stack of 512 KB. Before the fix, YAML with a depth of 3000 gave a `StackOverflowError`.
 */
class DeepNestingTest {
    private val rego = Rego(Builtins.Pure.stdlib(JavaRegexEngine) + Builtins.yaml)

    /** A case: the query, the input, and the expected value of `x`. */
    class Case(val name: String, val query: String, val input: Value, val expected: Value) {
        override fun toString() = name
    }

    @ParameterizedTest
    @MethodSource("cases")
    fun `a deep value does not overflow the stack`(case: Case) {
        assertEquals(case.expected, onSmallStack(case.name) { rego.compile(emptyMap()).query(case.query, case.input).single()["x"] })
    }

    /** A deep value, with a name for the test report. */
    class Deep(val name: String, val value: Value) {
        override fun toString() = name
    }

    @ParameterizedTest
    @MethodSource("values")
    fun `the functions of values do not overflow the stack`(deep: Deep) {
        val value = deep.value
        onSmallStack(deep.name) {
            val other = jsonValue(JsonWriter.write(value).toString())
            assertEquals(value, other)
            assertEquals(value.hashCode(), other.hashCode())
            assertEquals(0, value.compareTo(other))
            assertEquals(JsonWriter.write(value).toString(), JsonWriter.write(other).toString())
            assertEquals(RegoText.format(value), RegoText.format(other))
            assertEquals(JsonWriter.pretty(value, "", " "), JsonWriter.pretty(other, "", " "))
        }
    }

    companion object {
        private const val N = 10_000
        private val arrays = "[".repeat(N) + "]".repeat(N)
        private val objects = "{\"a\":".repeat(N) + "1" + "}".repeat(N)
        private val blockYaml = (0 until N).joinToString("") { "  ".repeat(it) + "-\n" }

        private fun jsonValue(text: String): Value = JsonReader.parse(text)

        /** A schema of objects whose member `a` has the same schema. */
        private const val RECURSIVE_SCHEMA = """{"${'$'}ref": "#/definitions/n", "definitions": {"n": {"type": ["object", "number"], "properties": {"a": {"${'$'}ref": "#/definitions/n"}}}}}"""

        /** A schema whose definition `d<i>` refers to `d<i+1>`, [N] times. */
        private val chainOfRefs = Obj.of("${'$'}ref" to Str("#/definitions/d0"), "definitions" to Obj((0 until N).map { i ->
            Str("d$i") to Obj.of("type" to Str("object"), "properties" to Obj.of("a" to Obj.of("${'$'}ref" to Str("#/definitions/d${(i + 1) % N}"))))
        }))

        @JvmStatic
        fun values() = listOf(Deep("arrays", jsonValue(arrays)), Deep("objects", jsonValue(objects)))

        @JvmStatic
        fun cases() = listOf(
            Case("json.unmarshal of arrays", "x := json.marshal(json.unmarshal(input.s))", Obj.of("s" to Str(arrays)), Str(arrays)),
            Case("json.unmarshal of objects", "x := json.marshal(json.unmarshal(input.s))", Obj.of("s" to Str(objects)), Str(objects)),
            Case("json.is_valid", "x := json.is_valid(input.s)", Obj.of("s" to Str(arrays)), Bool.TRUE),
            Case("yaml.unmarshal of flow arrays", "x := json.marshal(yaml.unmarshal(input.s))", Obj.of("s" to Str(arrays)), Str(arrays)),
            Case("yaml.unmarshal of flow objects", "x := json.marshal(yaml.unmarshal(input.s))", Obj.of("s" to Str(objects)), Str(objects)),
            Case("yaml.unmarshal of block arrays", "x := count(yaml.unmarshal(input.s))", Obj.of("s" to Str(blockYaml)), Num(1)),
            Case("yaml.is_valid", "x := yaml.is_valid(input.s)", Obj.of("s" to Str(blockYaml)), Bool.TRUE),
            Case("yaml.marshal", "x := yaml.unmarshal(yaml.marshal(json.unmarshal(input.s))) == json.unmarshal(input.s)", Obj.of("s" to Str(objects)), Bool.TRUE),
            Case("a set of deep values", "x := count({json.unmarshal(input.s), json.unmarshal(input.t)})", Obj.of("s" to Str(arrays), "t" to Str(objects)), Num(2)),
            Case("a deep input", "x := json.marshal(input)", jsonValue(objects), Str(objects)),
            // OPA 1.23.0 gives the same results (#7011).
            Case("json.match_schema of a deep document", "x := json.match_schema(input, $RECURSIVE_SCHEMA)[0]", jsonValue(objects), Bool.TRUE),
            Case("json.match_schema with a chain of refs", "x := json.verify_schema(input)[0]", chainOfRefs, Bool.TRUE),
        )
    }
}
