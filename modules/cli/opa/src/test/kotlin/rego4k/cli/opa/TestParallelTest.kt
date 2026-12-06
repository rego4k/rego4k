package rego4k.cli.opa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.full.stdlib
import rego4k.re2.Re2Engine
import rego4k.testing.Outcome
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream

/** The `-p` and `--parallel` flag of `test`. The error text comes from OPA 1.23.0. */
class TestParallelTest {
    private val cli = Cli(opaCommands(Rego(Builtins.stdlib(Re2Engine))))
    private val policies = "src/test/kotlin/rego4k/cli/opa/files/tests/all-pass"

    private fun run(vararg args: String): Triple<Int, String, String> {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = cli.run(
            args.toList(),
            Console(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8), ByteArrayInputStream(ByteArray(0))),
        )
        return Triple(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }

    @Test
    fun `parallel accepts positive integers, 0 and negative values as in opa test`() {
        for (args in listOf(listOf("-p", "1"), listOf("-p", "2"), listOf("--parallel=2"), listOf("-p", "0"), listOf("-p", "-1"))) {
            val (code, out, err) = run(*(listOf("test") + args + policies).toTypedArray())
            assertEquals(0, code, args.toString())
            assertEquals("PASS: 3/3\n", out, args.toString())
            assertEquals("", err, args.toString())
        }
    }

    @Test
    fun `parallel rejects values that are not integers`() {
        val (code, out, err) = run("test", "-p", "abc", policies)
        assertEquals(1, code)
        assertEquals("", out)
        assertEquals("Error: invalid argument \"abc\" for \"-p, --parallel\" flag: must be an integer", err.lines().first())
    }

    @Test
    fun `help shows parallel as an integer flag`() {
        val (code, out, err) = run("test", "-h")
        assertEquals(0, code)
        assertEquals("", err)
        assertTrue("  -p, --parallel int" in out, out)
        assertTrue("      --debug" in out, out)
    }

    @Test
    fun `debug invokes the debugger callback once with all suite results when any test fails`() {
        val calls = ArrayList<List<String>>()
        val debugCli = Cli(
            opaCommands(
                Rego(Builtins.stdlib(Re2Engine)),
                debugTests = { _, _, results ->
                    calls += results.filter { it.outcome == Outcome.FAIL || it.outcome == Outcome.ERROR }.map { it.fullName }
                    assertTrue(results.any { it.outcome == Outcome.PASS })
                    assertTrue(results.filter { it.outcome == Outcome.FAIL }.all { it.trace.isNotEmpty() })
                },
            ),
        )
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = debugCli.run(
            listOf("test", "--debug", "src/test/kotlin/rego4k/cli/opa/files/tests/outcomes"),
            Console(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8), ByteArrayInputStream(ByteArray(0))),
        )
        assertEquals(2, code)
        assertEquals(1, calls.size)
        assertTrue(calls.single().isNotEmpty())
        assertTrue(calls.single().none { it.endsWith("test_alice") }, "passing test must not appear as failed: $calls")
    }

    @Test
    fun `debug fails with unsupported error when no debugger callback is wired`() {
        val (code, _, err) = run("test", "--debug", policies)
        assertEquals(1, code)
        assertTrue("not supported by rego4k: --debug" in err, err)
    }
}
