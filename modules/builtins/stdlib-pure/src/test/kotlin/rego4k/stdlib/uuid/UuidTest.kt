package rego4k.stdlib.uuid

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str

/** The tests of [Uuid.parse] and [Uuid.properties]. */
class UuidTest {
    @Test
    fun `parse reads the forms of google uuid`() {
        val id = Uuid.parse("00000000-0000-4000-8000-000000000001")!!
        assertEquals(16, id.size)
        assertEquals(id.toList(), Uuid.parse("urn:uuid:00000000-0000-4000-8000-000000000001")!!.toList())
        assertEquals(id.toList(), Uuid.parse("00000000000040008000000000000001")!!.toList())
        assertNull(Uuid.parse("not a uuid"))
    }

    @Test
    fun `properties of a version 4 UUID are its version and variant`() {
        val id = Uuid.parse("00000000-0000-4000-8000-000000000001")!!
        assertEquals(Obj.of("version" to Num(4), "variant" to Str("RFC4122")), Uuid.properties(id))
    }
}
