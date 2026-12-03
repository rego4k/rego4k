package rego4k

import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.re2.re2
import rego4k.yaml.yaml
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.tracers.TraceChecker
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Runs the OPA YAML conformance suite (`v1/test/cases/testdata/v1`), and the cases of rego4k in `cases/`, next to this
 * file. The `fetchOpaTests` task downloads the suite. The semantics follow `v1/topdown/exported_test.go` in OPA.
 *
 * The cases of rego4k have the same format as the cases of OPA. Each expected result comes from OPA, for example from
 * `verification/fuzz`. Add a case there for each difference from OPA that you fix.
 *
 * The test runs all the cases four times: with the `java.util.regex` engine of `Builtins.stdlib` ([opa]), with
 * the RE2 engine of `rego4k-builtins-re2` ([re2]), with a tracer ([traced]), and with a `RegoCache` ([cached]). The
 * cases in `cases/re2/` run only with RE2. They examine Go's regex syntax, semantics and running time, which `java.util.regex` does not have.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpaConformanceTest {

    /** The cases that rego4k does not support on purpose, by note or by `dir/` prefix. Keep this list short. */
    private val excluded: Set<String> = emptySet()

    private val results = ConcurrentLinkedQueue<Triple<String, String, String>>() // note, status, detail
    private val executor = Executors.newCachedThreadPool { r -> Thread(null, r, "opa-case", 512L * 1024 * 1024).apply { isDaemon = true } }

    @TestFactory
    fun opa(): List<DynamicNode> = suite("", Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml))

    /** The OPA suite and the cases of rego4k with a tracer. A tracer must not change a result (see [TraceChecker]). */
    @TestFactory
    fun traced(): List<DynamicNode> = suite("traced:", Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml), traced = true)

    /**
     * The OPA suite and the cases of rego4k with a small cache that evicts often. Each case runs two times, so the
     * second compile gets the policy from the cache. A cached policy must give the results of a new compile.
     */
    @TestFactory
    fun cached(): List<DynamicNode> =
        suite("cached:", Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml, cache = RegoCache(maxEntries = 4)), runs = 2)

    @TestFactory
    fun re2(): List<DynamicNode> {
        val engine = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml + Builtins.re2)
        return suite("re2:", engine) + container("re2:", "rego4k-re2", File(REGO4K_CASES, "re2"), engine)
    }

    /**
     * The OPA suite and the cases of rego4k with [engine]. The report puts [prefix] before the id of each case.
     * Each case runs [runs] times.
     */
    private fun suite(prefix: String, engine: Rego, traced: Boolean = false, runs: Int = 1): List<DynamicNode> {
        val root = File(System.getProperty("opa.tests.dir") ?: "build/opa-tests/v1.23.0")
        require(root.isDirectory) { "OPA test cases not found at $root; run ./gradlew fetchOpaTests" }
        val only = System.getProperty("opa.only")?.takeIf { it.isNotBlank() }
        return root.listFiles()!!.filter { it.isDirectory }.sortedBy { it.name }
            .filter { only == null || it.name.matches(Regex(only)) }
            .map { dir ->
                container(prefix, dir.name, dir, engine, traced, runs)
            } + container(prefix, "rego4k", File(REGO4K_CASES), engine, traced, runs)
    }

    /** The cases in the YAML files of [dir] and its subdirectories, except a subdirectory `re2`. */
    private fun container(prefix: String, name: String, dir: File, engine: Rego, traced: Boolean = false, runs: Int = 1): DynamicContainer {
        val files = dir.walkTopDown().onEnter { it == dir || it.name != "re2" }.filter { it.isFile && it.name.endsWith(".yaml") }
        val cases = files.sortedBy { it.name }.flatMap { loadCases(it) }.toList()
        return DynamicContainer.dynamicContainer(name, cases.map { c -> DynamicTest.dynamicTest(c["note"] as String) { runCase(prefix, c, engine, traced, runs) } })
    }

    @AfterAll
    fun report() {
        val out = File(System.getProperty("opa.report") ?: "build/opa-report.tsv")
        out.parentFile.mkdirs()
        out.writeText(results.joinToString("\n") { (n, s, d) -> "$s\t$n\t${d.replace('\n', ' ').take(400)}" } + "\n")
        val byStatus = results.groupingBy { it.second }.eachCount()
        println("OPA conformance: $byStatus (report: $out)")
    }

    @Suppress("UNCHECKED_CAST")
    private fun loadCases(f: File): List<Map<String, Any?>> {
        val doc = Load(LoadSettings.builder().build()).loadFromString(f.readText()) as Map<String, Any?>
        return ((doc["cases"] as List<Map<String, Any?>>?) ?: emptyList()).mapIndexed { i, c -> c + ("__id" to "${f.parentFile.name}/${f.name}#$i") }
    }

    private fun runCase(prefix: String, c: Map<String, Any?>, engine: Rego, traced: Boolean, runs: Int) {
        val note = c["note"] as String
        val id = prefix + c["__id"] as String
        if (note in excluded || excluded.any { it.endsWith("/") && note.startsWith(it) }) {
            results += Triple("$id\t$note", "SKIP", "excluded")
            org.junit.jupiter.api.Assumptions.abort<Unit>("excluded")
        }
        val future = executor.submit<Unit> { repeat(runs) { check(c, engine, if (traced) TraceChecker() else null) } }
        try {
            future.get(20, TimeUnit.SECONDS)
            results += Triple("$id\t$note", "PASS", "")
        } catch (e: TimeoutException) {
            future.cancel(true)
            results += Triple("$id\t$note", "FAIL", "timeout")
            throw AssertionError("timed out")
        } catch (e: java.util.concurrent.ExecutionException) {
            val cause = e.cause!!
            results += Triple("$id\t$note", "FAIL", "${cause.javaClass.simpleName}: ${cause.message}")
            throw cause
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun check(c: Map<String, Any?>, engine: Rego, tracer: TraceChecker?) {
        val data = c["data"]?.let { toValue(it) } ?: Obj.EMPTY
        val input: Value? = when {
            c["input_term"] != null -> engine.evalTerm(c["input_term"] as String)
            c.containsKey("input") -> toValue(c["input"])
            else -> null
        }
        val strict = c["strict_error"] == true
        val wantCode = c["want_error_code"] as String?
        val wantError = c["want_error"] as String?
        // A case of rego4k can expect a compile error of its modules. The cases of OPA always compile.
        val result = try {
            val modules = (c["modules"] as List<String>?) ?: emptyList()
            val compiled = engine.compile(modules.mapIndexed { i, m -> RegoFileName("test-$i.rego") to RegoFile(m) }.toMap())
            compiled.query(c["query"] as String, input, data, strict, tracer).also { tracer?.checkEnd(null) }
        } catch (e: RegoException) {
            tracer?.checkEnd(e)
            if (wantCode == null && wantError == null) throw e
            if (wantCode != null && e.code != wantCode) throw AssertionError("expected error code $wantCode but got ${e.code}: ${e.message}", e)
            if (wantError != null && !e.report.contains(wantError))
                throw AssertionError("expected error containing '$wantError' but got: ${e.report}", e)
            return
        }
        if (wantCode != null || wantError != null) throw AssertionError("expected error $wantCode '$wantError' but got result $result")
        val want = c["want_result"] as List<Map<String, Any?>>? ?: throw AssertionError("case has no expectation")
        val sortBindings = c["sort_bindings"] == true
        val expected = want.map { row -> Obj(row.map { (k, v) -> Str(k) to toValue(v) }) }.toSet()
        val actual = result.map { row ->
            Obj(row.filterKeys { !it.startsWith("__localq") && !it.startsWith("$") }.map { (k, v) ->
                var j = viaJson(v)
                if (sortBindings && j is Arr) j = Arr(j.items.sorted())
                Str(k) to j
            })
        }.toSet()
        if (expected != actual) throw AssertionError("expected:\n  ${expected.joinToString("\n  ")}\nbut got:\n  ${actual.joinToString("\n  ")}")
    }

    /** Sends a value through JSON semantics and back, as the OPA test harness does. */
    private fun viaJson(v: Value): Value = when (v) {
        is SetV -> Arr(v.map { viaJson(it) })
        is Arr -> Arr(v.items.map { viaJson(it) })
        is Obj -> Obj(v.entries.map { (k, x) -> Str(if (k is Str) k.value else JsonWriter.write(k).toString()) to viaJson(x) })
        else -> v
    }

    @Suppress("UNCHECKED_CAST")
    private fun toValue(o: Any?): Value = when (o) {
        null -> Null
        is Boolean -> Bool(o)
        is Int -> Num(o)
        is Long -> Num(o)
        is BigInteger -> Num(o)
        is Double -> Num(BigDecimal(o.toString()))
        is Float -> Num(BigDecimal(o.toString()))
        is String -> Str(rego4k.encodings.JsonReader.sanitize(o))
        is List<*> -> Arr(o.map { toValue(it) })
        is Map<*, *> -> Obj(o.map { (k, v) -> Str(k.toString()) to toValue(v) })
        else -> throw IllegalArgumentException("unsupported YAML value ${o.javaClass}")
    }
}

/** The cases of rego4k. Gradle runs the tests in the directory of the module. */
private const val REGO4K_CASES = "src/test/kotlin/rego4k/cases"
