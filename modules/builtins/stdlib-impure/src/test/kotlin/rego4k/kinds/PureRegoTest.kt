package rego4k.kinds

import rego4k.Rego
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.*
import rego4k.yaml.yaml
import rego4k.re2.Re2Engine

/**
 * A pure `Rego` rejects the impure builtins and accepts the provided builtins. A pure builtin can call only pure
 * builtins, and another builtin can call only pure and provided builtins.
 */
class PureRegoTest {
    @TestFactory
    fun `a pure Rego rejects each impure builtin`(): List<DynamicTest> = Builtins.stdlib.impure.types.keys.map { name ->
        DynamicTest.dynamicTest(name) {
            val e = assertThrows<IllegalArgumentException> { Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.impure.only(setOf(name)), pure = true) }
            assertEquals("a pure Rego cannot have impure builtins: $name", e.message)
        }
    }

    @Test
    fun `a pure Rego accepts the pure builtins, and print is pure`() {
        val rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.yaml, pure = true)
        assertEquals(Num(3), rego.compile(emptyMap()).eval("count([1, 2, 3])"))
        assertEquals(listOf(emptyMap<String, Value>()), rego.compile(emptyMap()).query("print(\"pure\")"))
    }

    @Test
    fun `a pure Rego accepts the provided builtins`() {
        val rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, runtime = Obj.of("version" to Str("1")), pure = true)
        assertEquals(Obj.of("version" to Str("1")), rego.compile(emptyMap()).eval("opa.runtime()"))
    }

    @Test
    fun `a Rego that is not pure accepts the impure builtins`() {
        val rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.impure)
        assertEquals(Num(0), rego.compile(emptyMap()).eval("rand.intn(\"x\", 1)"))
    }

    @Test
    fun `a builtin can call a pure builtin`() {
        val twice = Builtin.Pure("twice", Type.function(ScalarType.STRING, result = ScalarType.STRING), calls = setOf("concat")) { args ->
            call("concat", Str(""), Arr(listOf(args[0], args[0])))
        }
        assertEquals(Str("abab"), Rego(Builtins.stdlib.pure(Re2Engine) + twice, pure = true).compile(emptyMap()).eval("twice(\"ab\")"))
    }

    @Test
    fun `the builtins cannot have a builtin that calls an impure builtin`() {
        val dice = Builtin.Pure("dice", Type.function(result = ScalarType.NUMBER), calls = setOf("rand.intn")) { call("rand.intn", Str("dice"), Num(6)) }
        val e = assertThrows<IllegalArgumentException> { Builtins.stdlib.impure + dice }
        assertEquals("the builtin dice calls the impure builtin rand.intn. A builtin can call only pure and provided builtins", e.message)
    }

    @Test
    fun `a provided builtin can call a provided builtin`() {
        val later = Builtin.Provided("later", Type.function(result = ScalarType.NUMBER), calls = setOf("time.now_ns")) { call("time.now_ns") }
        assertEquals(Bool.TRUE, Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + later).compile(emptyMap()).eval("later() == time.now_ns()"))
    }

    @Test
    fun `the builtins cannot have a pure builtin that calls a provided builtin`() {
        val now = Builtin.Pure("now", Type.function(result = ScalarType.NUMBER), calls = setOf("time.now_ns")) { call("time.now_ns") }
        val e = assertThrows<IllegalArgumentException> { Builtins.stdlib.provided + now }
        assertEquals("the pure builtin now calls the provided builtin time.now_ns. A pure builtin can call only pure builtins", e.message)
    }
}
