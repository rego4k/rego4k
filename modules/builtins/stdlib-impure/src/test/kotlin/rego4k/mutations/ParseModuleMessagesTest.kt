package rego4k.mutations

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import rego4k.re2.Re2Engine

/**
 * `rego.parse_module` must give the message of OPA for each mutated module. The test mutates each module of OPA's
 * conformance suite one time ([mutate]), and runs `rego.parse_module` in rego4k and in OPA. It needs the opa binary in
 * `OPA_BIN` or in `.bench-tools/opa`. Without it, the test does not run.
 *
 * [DIFFERENCES] lists the known differences. Each line has a digest of the module and a digest of the outcome of rego4k.
 * - A new difference fails the test. It is a regression.
 * - A known difference that changed or that is gone also fails the test. If a fix removed it, run the test with the
 *   environment variable `PARSE_DIFFERENCES=update` to write the list again, and commit the shorter list.
 */
class ParseModuleMessagesTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")

    @Test
    fun `rego parse_module gives the message of OPA for each mutated module`() {
        assumeTrue(opa.canExecute(), "no opa binary")
        val random = Random(2)
        val modules = SuiteSources().modules.map { mutate(it, random) }.distinct()
        val expected = opaOutcomes(modules)
        val actual = rego4kOutcomes(modules)
        val differences = modules.indices.filter { expected[it] != actual[it] }
            .associateBy { "${digest(modules[it])} ${digest(actual[it])}" }
        if (System.getenv("PARSE_DIFFERENCES") == "update") DIFFERENCES.writeText(differences.keys.sorted().joinToString("") { "$it\n" })
        val known = DIFFERENCES.readLines().filter { it.isNotBlank() }.toSet()
        val new = (differences.keys - known).map { differences.getValue(it) }
            .map { "module:\n${modules[it]}\n--- opa:\n${expected[it]}\n--- rego4k:\n${actual[it]}" }
        assertEquals(emptyList<String>(), new.take(5), "${new.size} new differences of ${modules.size} modules")
        assertEquals(emptySet<String>(), known - differences.keys, "known differences that changed or are gone")
    }

    /** The message of OPA's `rego.parse_module` for each module, or `OK`. */
    private fun opaOutcomes(modules: List<String>): List<String> {
        val pool = Executors.newFixedThreadPool(8)
        try {
            return modules.map { module ->
                pool.submit(Callable {
                    val process = ProcessBuilder(opa.absolutePath, "eval", "--strict-builtin-errors", "-f", "json", "--stdin-input", QUERY).start()
                    process.outputStream.bufferedWriter().use { it.write(JsonWriter.write(Str(module)).toString()) }
                    val output = process.inputStream.bufferedReader().readText()
                    check(process.waitFor(30, TimeUnit.SECONDS)) { "opa eval did not stop" }
                    val errors = (JsonReader.parse(output) as Obj)["errors"] as Arr?
                    errors?.let { ((it.items.first() as Obj)["message"] as Str).value } ?: "OK"
                })
            }.map { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    /** The message of rego4k's `rego.parse_module` for each module, or `OK`. A deep nesting needs a large stack. */
    private fun rego4kOutcomes(modules: List<String>): List<String> {
        val query = Rego(Builtins.Pure.stdlib(Re2Engine)).compile(emptyMap()).prepare(QUERY)
        val outcomes = ArrayList<String>()
        val thread = Thread(null, {
            modules.forEach { module ->
                outcomes += try {
                    query.eval(Str(module), strictBuiltinErrors = true)
                    "OK"
                } catch (e: RegoException) {
                    e.message
                }
            }
        }, "parse-module", 64L * 1024 * 1024)
        thread.start()
        thread.join()
        return outcomes
    }

    private fun digest(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private companion object {
        const val QUERY = "x := rego.parse_module(\"m.rego\", input)"

        /** The known differences. Gradle runs the tests in the directory of the module. */
        val DIFFERENCES = File("src/test/kotlin/rego4k/mutations/parse-module-differences.txt")
    }
}
