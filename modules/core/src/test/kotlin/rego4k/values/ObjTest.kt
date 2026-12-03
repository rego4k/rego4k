package rego4k.values

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ObjTest {
    @Test
    fun `an object is empty only if it has no entries`() {
        assertTrue(Obj.EMPTY.isEmpty())
        assertTrue(Obj.of("a" to Num(1)).without(Str("a")).isEmpty())
        assertFalse(Obj.of("a" to Num(1)).isEmpty())
    }
}
