package rego4k.types

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class FunctionTypeTest {
    private val named = Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.NUMBER)
    private val unnamed = Type.function(ScalarType.STRING, result = ScalarType.NUMBER)

    @Test
    fun `the names are not part of the type`() {
        assertEquals(unnamed, named)
        assertEquals(unnamed.hashCode(), named.hashCode())
        assertEquals(0, compareTypes(unnamed, named))
    }

    @Test
    fun `the function keeps the names`() {
        assertEquals(listOf(FunctionArg(ScalarType.STRING, "x")), named.args)
        assertEquals(FunctionArg(ScalarType.NUMBER, "y"), named.result)
    }

    @Test
    fun `the types of the args and of the result are part of the type`() {
        assertNotEquals(unnamed, Type.function(ScalarType.NUMBER, result = ScalarType.NUMBER))
        assertNotEquals(unnamed, Type.function(ScalarType.STRING, result = ScalarType.STRING))
    }
}
