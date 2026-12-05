package rego4k

import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.values.*
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.full.stdlib
import rego4k.re2.Re2Engine
import rego4k.stdlib.regex.JavaRegexEngine
import rego4k.evaluator.tracers.Tracer
import rego4k.sources.ValueSource
import rego4k.sources.lazies.LazyDocument
import rego4k.sources.lazies.complete
import rego4k.sources.reads.ReadRecord
import rego4k.sources.reads.document
import rego4k.tracers.TraceChecker
import java.io.File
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
 * The test runs all the cases five times: with the RE2 engine of `rego4k-builtins-re2` ([opa]), with the
 * `java.util.regex` engine of `rego4k-builtins-stdlib-pure` ([javaRegex]), with a tracer ([traced]), with a
 * `RegoCache` ([cached]), and with a lazy input and lazy data ([lazy]). The cases in `cases/re2/` run only in [opa]. They examine Go's regex syntax, semantics and
 * running time, which `java.util.regex` does not have.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpaConformanceTest {

    /** The cases that rego4k does not support on purpose, by note or by `dir/` prefix. Keep this list short. */
    private val excluded: Set<String> = emptySet()

    private val results = ConcurrentLinkedQueue<Triple<String, String, String>>() // note, status, detail
    private val executor = Executors.newCachedThreadPool { r -> Thread(null, r, "opa-case", 512L * 1024 * 1024).apply { isDaemon = true } }

    @TestFactory
    fun opa(): List<DynamicNode> {
        val engine = Rego(Builtins.stdlib(Re2Engine))
        return suite("", engine) + container("", "rego4k-re2", File(REGO4K_CASES, "re2"), engine)
    }

    /** The OPA suite and the cases of rego4k with `JavaRegexEngine`, without the cases in `cases/re2/`. */
    @TestFactory
    fun javaRegex(): List<DynamicNode> = suite("java-regex:", Rego(Builtins.stdlib(JavaRegexEngine)))

    /** The OPA suite and the cases of rego4k with a tracer. A tracer must not change a result (see [TraceChecker]). */
    @TestFactory
    fun traced(): List<DynamicNode> = suite("traced:", Rego(Builtins.stdlib(Re2Engine)), traced = true)

    /**
     * The OPA suite and the cases of rego4k with a small cache that evicts often. Each case runs two times, so the
     * second compile gets the policy from the cache. A cached policy must give the results of a new compile.
     */
    @TestFactory
    fun cached(): List<DynamicNode> =
        suite("cached:", Rego(Builtins.stdlib(Re2Engine), cache = RegoCache(maxEntries = 4)), runs = 2)

    /**
     * The OPA suite and the cases of rego4k with a lazy input and lazy data. Each case then runs again with only the parts
     * of the documents that the first run read (see [lazyQuery]).
     */
    @TestFactory
    fun lazy(): List<DynamicNode> = suite("lazy:", Rego(Builtins.stdlib(Re2Engine)), query = ::lazyQuery)

    /**
     * The OPA suite and the cases of rego4k with [engine]. The report puts [prefix] before the id of each case.
     * Each case runs [runs] times, with [query].
     */
    private fun suite(prefix: String, engine: Rego, traced: Boolean = false, runs: Int = 1, query: CaseQuery = CaseQuery(Rego.Policy::query)): List<DynamicNode> {
        val root = OPA_TESTS
        require(root.isDirectory) { "OPA test cases not found at $root; run ./gradlew fetchOpaTests" }
        val only = System.getProperty("opa.only")?.takeIf { it.isNotBlank() }
        return root.listFiles()!!.filter { it.isDirectory }.sortedBy { it.name }
            .filter { only == null || it.name.matches(Regex(only)) }
            .map { dir ->
                container(prefix, dir.name, dir, engine, traced, runs, query)
            } + container(prefix, "rego4k", File(REGO4K_CASES), engine, traced, runs, query)
    }

    /** The cases in the YAML files of [dir] and its subdirectories, except a subdirectory `re2`. */
    private fun container(prefix: String, name: String, dir: File, engine: Rego, traced: Boolean = false, runs: Int = 1, query: CaseQuery = CaseQuery(Rego.Policy::query)): DynamicContainer {
        val files = dir.walkTopDown().onEnter { it == dir || it.name != "re2" }.filter { it.isFile && it.name.endsWith(".yaml") }
        val cases = files.sortedBy { it.name }.flatMap { loadCases(it) }.toList()
        return DynamicContainer.dynamicContainer(name, cases.map { c -> DynamicTest.dynamicTest(c["note"] as String) { runCase(prefix, c, engine, traced, runs, query) } })
    }

    @AfterAll
    fun report() {
        val out = File(System.getProperty("opa.report") ?: "build/opa-report.tsv")
        out.parentFile.mkdirs()
        out.writeText(results.joinToString("\n") { (n, s, d) -> "$s\t$n\t${d.replace('\n', ' ').take(400)}" } + "\n")
        val byStatus = results.groupingBy { it.second }.eachCount()
        println("OPA conformance: $byStatus (report: $out)")
    }

    private fun runCase(prefix: String, c: Map<String, Any?>, engine: Rego, traced: Boolean, runs: Int, query: CaseQuery) {
        val note = c["note"] as String
        val id = prefix + c["__id"] as String
        if (note in excluded || excluded.any { it.endsWith("/") && note.startsWith(it) }) {
            results += Triple("$id\t$note", "SKIP", "excluded")
            org.junit.jupiter.api.Assumptions.abort<Unit>("excluded")
        }
        val future = executor.submit<Unit> { repeat(runs) { check(c, engine, if (traced) TraceChecker() else null, query) } }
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
    private fun check(c: Map<String, Any?>, engine: Rego, tracer: TraceChecker?, query: CaseQuery) {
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
            query.run(compiled, c["query"] as String, input, data, strict, tracer).also { tracer?.checkEnd(null) }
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

}

/** Evaluates the query of a case. */
private fun interface CaseQuery {
    fun run(policy: Rego.Policy, query: String, input: Value?, data: Value, strict: Boolean, tracer: Tracer?): List<Map<String, Value>>
}

/**
 * Evaluates [query] with lazy documents, and again with the parts of the documents that the record of the reads shows.
 * The two results must be the same. Thus the record holds all that the result depends on.
 */
private fun lazyQuery(policy: Rego.Policy, query: String, input: Value?, data: Value, strict: Boolean, tracer: Tracer?): List<Map<String, Value>> {
    val record = ReadRecord()
    val lazyInput = input?.let { LazyDocument(ValueSource(it), "input", record).value }
    val lazyData = LazyDocument(ValueSource(data), "data", record).value!!
    val result = policy.query(query, lazyInput, lazyData, strict, tracer).map { row -> row.mapValues { it.value.complete() } }
    for (reads in listOf(record.reads, record.compact())) {
        val again = policy.query(query, reads.document("input"), reads.document("data") ?: Obj.EMPTY, strict)
        if (again != result) throw AssertionError("with the parts that the query read:\n  $again\nwith the whole documents:\n  $result\nthe reads:\n  ${reads.joinToString("\n  ")}")
    }
    return result
}

/** The cases of rego4k. Gradle runs the tests in the directory of the module. */
private const val REGO4K_CASES = "src/test/kotlin/rego4k/cases"
