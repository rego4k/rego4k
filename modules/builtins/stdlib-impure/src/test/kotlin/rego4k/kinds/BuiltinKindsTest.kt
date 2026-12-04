package rego4k.kinds

import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import java.io.File
import rego4k.re2.Re2Engine
import rego4k.full.all

/**
 * The kind of each builtin of OPA's library, against the lists in the section "A builtin is pure, provided or impure"
 * of the page of the builtins on the site (`site/content/pages/builtins.md`).
 */
class BuiltinKindsTest {
    /** The provided builtins of OPA's library. The page names each of them. */
    private val provided = setOf(
        "time.now_ns", "time.parse_ns", "time.date", "time.clock", "time.weekday", "time.format", "time.add_date", "time.diff",
        "io.jwt.decode_verify", "crypto.x509.parse_and_verify_certificates", "crypto.x509.parse_and_verify_certificates_with_options",
        "opa.runtime",
    )

    /** The impure builtins of OPA's library. The page names each of them. */
    private val impure = setOf("rand.intn", "uuid.rfc4122", "io.jwt.encode_sign", "io.jwt.encode_sign_raw", "http.send", "net.lookup_ip_addr")

    private val library = Builtins.stdlib.all(Re2Engine)

    /** The kind of each builtin, by name. */
    private val kinds: Map<String, String> = library.types.keys.associateWith { name ->
        when (library[name]) {
            is Builtin.Pure -> "pure"
            is Builtin.Provided -> "provided"
            is Builtin.Impure -> "impure"
            null -> error(name)
        }
    }

    /** The list item of the [kind] in the section of the page. */
    private fun pageList(kind: String): String {
        val section = File("../../../site/content/pages/builtins.md").readText().substringAfter("## A builtin is pure, provided or impure").substringBefore("\n## ")
        return section.substringAfter("- **`Builtin.$kind`**").substringBefore("\n- **").substringBefore("\n\n")
    }

    @Test
    fun `the provided and the impure builtins are the builtins that the page names`() {
        assertEquals(provided, kinds.filterValues { it == "provided" }.keys)
        assertEquals(impure, kinds.filterValues { it == "impure" }.keys)
        for (name in provided) assertTrue("`$name`" in pageList("Provided"), name)
        for (name in impure) assertTrue("`$name`" in pageList("Impure"), name)
    }

    @Test
    fun `the builtins that the page names as pure examples are pure`() {
        val examples = Regex("`([a-z_.0-9]+)`").findAll(pageList("Pure")).map { it.groupValues[1] }.toList()
        assertTrue(examples.isNotEmpty())
        for (name in examples) assertEquals("pure", kinds[name], name)
    }

    @Test
    fun `each module holds the builtins of one kind`() {
        assertTrue(Builtins.stdlib.pure(Re2Engine).types.keys.all { Builtins.stdlib.pure(Re2Engine)[it] is Builtin.Pure })
        assertEquals(provided, Builtins.stdlib.provided.types.keys)
        assertTrue(provided.all { Builtins.stdlib.provided[it] is Builtin.Provided })
        assertEquals(impure, Builtins.stdlib.impure.types.keys)
        assertTrue(impure.all { Builtins.stdlib.impure[it] is Builtin.Impure })
    }
}
