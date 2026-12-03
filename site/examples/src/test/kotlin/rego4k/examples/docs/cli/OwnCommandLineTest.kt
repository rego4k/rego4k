package rego4k.examples.docs.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.examples.policies

/** The program of the docs page "The command line" (`site/content/pages/docs/cli.md`). */
class OwnCommandLineTest {
    @Test
    fun `eval calls the builtin of the application`() {
        val (code, output) = run(listOf("eval", "-f", "raw", "greetings.hello(\"alice\")"))
        assertEquals(0, code, output)
        assertEquals("hello alice", output.trim())
    }

    @Test
    fun `test runs the Rego tests of the policies`() {
        val (code, output) = run(listOf("test", policies.toString()))
        assertEquals(0, code, output)
        assertTrue(output.contains("PASS: 3/3"), output)
    }

    @Test
    fun `an unknown flag is an error of the command line`() {
        val (code, output) = run(listOf("eval", "--no-such-flag", "1"))
        assertEquals(1, code)
        assertTrue(output.startsWith("Error: "), output)
    }
}
