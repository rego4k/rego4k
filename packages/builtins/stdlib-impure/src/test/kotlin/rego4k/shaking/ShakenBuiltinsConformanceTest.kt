package rego4k.shaking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.shake
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml
import java.io.File

/**
 * Examines the builtins of a shaken bundle (`ShakenBundle.builtins`) with the cases of OPA's conformance suite.
 * For each case, the test makes a bundle of the modules and the data of the case. It adds a module with the rule
 * `data.shake_query.q`, whose body is the query of the case, and shakes the bundle with that rule as the entrypoint.
 * Then it runs the query two times:
 * 1. on the bundle, with all the builtins;
 * 2. on the shaken bundle, with only the builtins of the shaken bundle.
 *
 * The two runs must give the same result or the same error code. The rule `q` makes the shaken bundle keep the builtins
 * and the data that the query uses.
 *
 * The test does not examine a case if its modules and the rule `q` do not compile, or if two runs of the case with all the
 * builtins give different results, for example with `time.now_ns`.
 */
class ShakenBuiltinsConformanceTest {
    private val all = Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml
    private val rego = Rego(all)
    private val yaml = Rego(Builtins.yaml).compileModules(emptyList())

    @Test
    fun `an engine with only the builtins of the shaken bundle gives the same results`() {
        val root = File(System.getProperty("opa.tests.dir"))
        val cases = root.walkTopDown().filter { it.name.endsWith(".yaml") }.sortedBy { it.path }
            .flatMap { file -> (yaml.eval("yaml.unmarshal(input)", Str(file.readText())) as Obj)["cases"].let { (it as Arr).items } }
            .map { it as Obj }.toList()
        val failures = mutableListOf<String>()
        var compared = 0
        val thread = Thread(null, {
            for (case in cases) {
                val failure = runCatching { compare(case) }.getOrElse { "${it.javaClass.simpleName}: ${it.message}" } ?: continue
                if (failure.isEmpty()) compared++ else failures += "${(case["note"] as Str).value}: $failure"
            }
        }, "shake", 512L * 1024 * 1024)
        thread.start()
        thread.join()
        assertEquals(emptyList<String>(), failures)
        assertTrue(compared > 2000, "compared $compared of ${cases.size} cases")
    }

    /** Null if the test does not examine the [case], an empty string if the results are the same, or else the difference. */
    private fun compare(case: Obj): String? {
        val query = (case["query"] as Str).value
        val modules = (case["modules"] as? Arr)?.items.orEmpty().mapIndexed { i, m -> "test-$i.rego" to (m as Str).value }
        val data = case["data"] as? Obj ?: Obj.EMPTY
        val input = (case["input_term"] as? Str)?.let { rego.evalTerm(it.value) } ?: case["input"]
        val strict = case["strict_error"] == Bool.TRUE
        val files = modules + ("shake_query/query.rego" to "package shake_query\n\nq if {\n$query\n}\n") + ("data.json" to JsonWriter.write(data).toString())
        val bundle = Bundle.of(files.map { (path, text) -> path to text.toByteArray() })
        try {
            bundle.compile(rego)
        } catch (_: RegoException) {
            return null
        }
        val want = outcome(bundle, rego, query, input, strict)
        if (want != outcome(bundle, rego, query, input, strict)) return null
        val shaken = bundle.shake(rego, "shake_query/q")
        val got = outcome(shaken.bundle, Rego(all.only(shaken.builtins)), query, input, strict)
        return if (want == got) "" else "builtins ${shaken.builtins}: want $want, got $got"
    }

    /** The results of [query] on [bundle], or the code of its error. */
    private fun outcome(bundle: Bundle, rego: Rego, query: String, input: Value?, strict: Boolean): String = try {
        bundle.compile(rego).query(query, input, bundle.data(rego), strict).toString()
    } catch (e: RegoException) {
        e.code
    }
}
