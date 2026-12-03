package rego4k.demo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.file.Path

/** The command line of the demo: with a directory, the server listens only on localhost, unless `--host` says otherwise. */
class OptionsTest {
    private fun parse(vararg args: String, port: String? = null) = Options.parse(args.toList()) { if (it == "PORT") port else null }.let {
        listOf(it.directory, it.port, it.host)
    }

    @Test
    fun `without a directory, the demo listens on all the addresses, on the port of the environment or 8181`() {
        assertEquals(listOf(null, 8181, "0.0.0.0"), parse())
        assertEquals(listOf(null, 9000, "0.0.0.0"), parse(port = "9000"))
    }

    @Test
    fun `with a directory, the demo listens on localhost, unless the host is given`() {
        assertEquals(listOf(Path.of("policies"), 8181, "localhost"), parse("policies"))
        assertEquals(listOf(Path.of("policies"), 9000, "0.0.0.0"), parse("--host", "0.0.0.0", "policies", "--port", "9000", port = "1"))
    }

    @Test
    fun `an unknown flag, a second directory, a missing value and a port that is not a number are errors`() {
        for (args in listOf(listOf("--verbose"), listOf("a", "b"), listOf("--host"), listOf("--port", "x"))) {
            assertThrows<IllegalArgumentException>(args.toString()) { parse(*args.toTypedArray()) }
        }
    }
}
