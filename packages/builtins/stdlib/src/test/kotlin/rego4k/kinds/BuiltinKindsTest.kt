package rego4k.kinds

import rego4k.impure.impure
import rego4k.stdlib.stdlib
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.yaml.yaml
import java.io.File

/**
 * The kind of each builtin of OPA's library, against the list in the section "A query result can be reproduced" of
 * `README.md`.
 */
class BuiltinKindsTest {
    /** The impure builtins of OPA's library. `README.md` names each of them. */
    private val impure = setOf(
        "rand.intn", "uuid.rfc4122", "io.jwt.encode_sign", "io.jwt.encode_sign_raw", "http.send", "net.lookup_ip_addr", "opa.runtime",
        "time.parse_ns", "time.date", "time.clock", "time.weekday", "time.format", "time.add_date", "time.diff",
    )

    private val library = Builtins.stdlib + Builtins.impure + Builtins.yaml

    /** The kind of each builtin, by name. */
    private val kinds: Map<String, String> = library.types.keys.associateWith { name ->
        when (library[name]) {
            is Builtin.Pure -> "pure"
            is Builtin.Impure -> "impure"
            null -> error(name)
        }
    }

    @Test
    fun `the impure builtins are the builtins that README names`() {
        assertEquals(impure, kinds.filterValues { it == "impure" }.keys)
        val section = File("../../../README.md").readText().substringAfter("### A query result can be reproduced").substringBefore("\n### ")
        val impureList = section.substringAfter("- **`Builtin.Impure`**").substringBefore("\n\n")
        for (name in impure) assertTrue("`$name`" in impureList, name)
    }

    @Test
    fun `the builtins that README names as pure examples are pure`() {
        for (name in listOf("count", "sprintf", "regex.match", "time.now_ns", "io.jwt.decode_verify", "trace", "test.sleep")) {
            assertEquals("pure", kinds[name], name)
        }
    }

    @Test
    fun `Builtins stdlib holds the pure builtins and Builtins impure holds the impure builtins`() {
        assertTrue(Builtins.stdlib.types.keys.all { Builtins.stdlib[it] is Builtin.Pure })
        assertEquals(impure, Builtins.impure.types.keys)
        assertTrue(impure.all { Builtins.impure[it] is Builtin.Impure })
    }
}
