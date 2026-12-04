package rego4k.full

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

/** `Builtins.stdlib(regex)` holds the builtins of each set, and a later set replaces a builtin with the same name. */
class StdlibTest {
    private val all = Builtins.stdlib(Re2Engine)

    @Test
    fun `the standard library holds the names of each set`() {
        val sets = listOf(Builtins.Pure.stdlib(Re2Engine), Builtins.Provided.stdlib, Builtins.Impure.stdlib, Builtins.yaml)
        assertEquals(sets.flatMap { it.types.keys }.toSet(), all.types.keys)
    }

    @Test
    fun `the provided and impure builtins replace the pure builtins with the same names`() {
        assertTrue(all["time.now_ns"] is Builtin.Provided)
        assertTrue(all["io.jwt.encode_sign"] is Builtin.Impure)
    }
}
