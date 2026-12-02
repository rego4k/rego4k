package rego4k.builtins

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.types.Type
import rego4k.values.Arr
import rego4k.values.Num

class BuiltinTest {
    @Test
    fun `each factory keeps the description of the builtin`() {
        val pure = Builtin.Pure("one", Type.anyFunction(0), description = "Returns 1.") { Num(1) }
        val generative = Builtin.Pure.generative("ones", Type.anyFunction(0), description = "Gives 1 two times.") { listOf(Num(1), Num(1)) }
        val provided = Builtin.Provided("now", Type.anyFunction(0), description = "Returns the time.") { Num(time.epochSecond) }
        val impure = Builtin.Impure("empty", Type.anyFunction(0), description = "Returns an empty array.") { Arr(emptyList()) }
        assertEquals(
            listOf("Returns 1.", "Gives 1 two times.", "Returns the time.", "Returns an empty array."),
            listOf(pure, generative, provided, impure).map { it.description },
        )
    }

    @Test
    fun `a builtin without a description has none`() {
        assertEquals(null, Builtin.Pure("one", 0) { Num(1) }.description)
    }
}
