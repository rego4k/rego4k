package rego4k.soak.rounds

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.comparison.DifferenceKind
import rego4k.fuzz.comparison.Outcome
import java.io.File

class FindingsTest {
    @TempDir
    lateinit var dir: File

    private fun sample(key: String, case: String = "g7-1/original") = Sample(key, "opa eval", "original", case, 3, "1.yaml")

    @Test
    fun `a known key is not a finding, a new key is, and a key that comes again counts`() {
        val first = findings(emptyList(), listOf(sample("A"), sample("KNOWN"), sample("B")), setOf("KNOWN"), round = 2, seed = "7")
        assertEquals(listOf(Finding(1, "A", "opa eval", "7", "g7-1/original", "original", 2, 1), Finding(2, "B", "opa eval", "7", "g7-1/original", "original", 2, 1)), first)
        val second = findings(first, listOf(sample("B", "g9-4/original"), sample("C", "g9-5/original")), setOf("KNOWN"), round = 3, seed = "9")
        assertEquals(listOf(1 to 1, 2 to 2, 3 to 1), second.map { it.id to it.seen })
        assertEquals(Finding(3, "C", "opa eval", "9", "g9-5/original", "original", 3, 1), second[2])
        assertEquals(second[2], Finding.of(second[2].columns.map { it.toString() }))
        assertEquals("findings/3.yaml", second[2].file)
    }

    @Test
    fun `the samples of a round go to a file and back`() {
        val samples = listOf(sample("VALUES | calls: plus"), sample("OPA_ERROR | calls: ").copy(oracle = "opa run --server", count = 1))
        Sample.write(dir, samples)
        assertEquals(samples, Sample.read(dir))
    }

    @Test
    fun `the key has the signature and the builtins that the case calls, operators included`() {
        val case = FuzzCase("c", listOf("package p\n\nf(x) := y if { y := count(x) + 1 }\n\nr := regex.match(\"a\", input.s)\n"), "x := data.p.f([1]); y := x * 2", null, "{}")
        val builtins = setOf("count", "plus", "mul", "regex.match", "sum")
        val values = Difference(DifferenceKind.VALUES, Outcome.Solutions(listOf("{\"x\":1}")), Outcome.Solutions(listOf("{\"x\":2}")))
        assertEquals("VALUES | calls: count, mul, plus, regex.match", key(values, case, builtins))
        val opaError = Difference(DifferenceKind.OPA_ERROR, Outcome.Solutions(emptyList()), Outcome.Failure("eval_builtin_error", "m"))
        assertEquals("OPA_ERROR | eval_builtin_error | calls: ", key(opaError, case.copy(modules = listOf("package"), query = "x := ["), builtins))
    }

    @Test
    fun `if rego4k gives an error, the key is the signature, because it has the start of the message of rego4k`() {
        val case = FuzzCase("c", emptyList(), "regex.match(\"[\", \"a\")", null, "{}")
        val error = Difference(DifferenceKind.MESSAGES, Outcome.Failure("eval_builtin_error", "regex.match: error parsing regexp: missing closing ]"),
            Outcome.Failure("eval_builtin_error", "regex.match: other"))
        assertEquals("MESSAGES | eval_builtin_error: regex.match: error parsing regexp: missi | eval_builtin_error", key(error, case, setOf("regex.match")))
    }

    @Test
    fun `if OPA gives a compile error, the key is the signature, because the checks of the compiler do not depend on the builtins`() {
        val case = FuzzCase("c", emptyList(), "x := count([y])", null, "{}")
        val unsafe = Difference(DifferenceKind.OPA_ERROR, Outcome.Solutions(emptyList()), Outcome.Failure("rego_unsafe_var_error", "var y is unsafe"))
        assertEquals("OPA_ERROR | rego_unsafe_var_error", key(unsafe, case, setOf("count")))
    }
}
