package rego4k.stdlib.objects

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.values.*

/** The tests of [Objects.isSubset] and [JsonPatch.apply]. */
class ObjectsTest {
    @Test
    fun `isSubset compares objects recursively, and an array must be a contiguous slice`() {
        val sup = Obj.of("a" to Num(1), "b" to Obj.of("c" to Num(2), "d" to Num(3)))
        assertEquals(true, Objects.isSubset(sup, Obj.of("b" to Obj.of("c" to Num(2)))))
        assertEquals(false, Objects.isSubset(sup, Obj.of("a" to Num(2))))
        assertEquals(true, Objects.isSubset(Arr(listOf(Num(1), Num(2), Num(3))), Arr(listOf(Num(2), Num(3)))))
        assertEquals(false, Objects.isSubset(Arr(listOf(Num(1), Num(2), Num(3))), Arr(listOf(Num(1), Num(3)))))
    }

    @Test
    fun `apply applies the patches in their order`() {
        val patches = listOf(
            Obj.of("op" to Str("add"), "path" to Str("/b"), "value" to Num(2)),
            Obj.of("op" to Str("remove"), "path" to Str("/a")),
        )
        assertEquals(Obj.of("b" to Num(2)), JsonPatch.apply(Obj.of("a" to Num(1)), patches))
    }
}
