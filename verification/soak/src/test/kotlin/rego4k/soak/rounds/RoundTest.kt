package rego4k.soak.rounds

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Properties

/**
 * A short round of each mode that the soak run uses, against the opa binary in `OPA_BIN` or in `.bench-tools/opa`.
 * Without the binary, the test does not run. The rounds of the soak run are the same, with more programs.
 */
class RoundTest {
    @TempDir
    lateinit var dir: File

    private val opa = File(System.getenv("OPA_BIN") ?: "../../.bench-tools/opa")

    private fun round(vararg flags: String): Properties {
        assumeTrue(opa.canExecute(), "no opa binary")
        main(arrayOf(opa.absolutePath, "unused", dir.absolutePath, "--workers=2") + flags)
        return Properties().apply { File(dir, ROUND).reader().use { load(it) } }
    }

    @Test
    fun `a round compares rego4k with each form of OPA, and writes a sample for each group of differences`() {
        val counts = round("--seed=20261203", "--programs=20")
        assertTrue(counts.getProperty("cases").toInt() > 100, "cases: ${counts.getProperty("cases")}")
        Sample.read(dir).forEach { assertTrue(File(dir, it.file).readText().contains("\ncases:\n- note: ")) }
    }

    @Test
    fun `the known differences of the fuzz gate give keys`() {
        val gate = File(dir.parentFile, "${dir.name}-gate.txt").apply { deleteOnExit() }
        gate.writeText(File("../fuzz/known-differences.txt").readLines().filter { it.startsWith("g1-1580/") || it.startsWith("#") }.joinToString("\n"))
        round("--mode=known", "--gate=${gate.absolutePath}")
        val samples = Sample.read(dir)
        assertEquals(setOf("g1-1580/in-rule", "g1-1580/layout", "g1-1580/original", "g1-1580/strict", "g1-1580/swapped", "g1-1580/withs-reversed"),
            samples.filter { it.oracle == Oracle.EVAL.label }.map { it.case }.toSet())
        assertTrue(samples.all { it.key.startsWith("VALUES | calls: ") }, samples.joinToString("\n"))
    }
}
