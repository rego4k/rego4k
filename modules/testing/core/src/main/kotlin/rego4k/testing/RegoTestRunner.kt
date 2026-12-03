package rego4k.testing

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.compiler.compiled.CompiledQuery
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracer
import rego4k.testing.rules.TestRule
import rego4k.testing.rules.TestRules
import rego4k.values.Bool
import rego4k.values.Value
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds

/**
 * The test runner of rego4k (see [TestRunner]). It does what OPA's `tester.Runner` does:
 * 1. It parses the modules, and finds the test rules with [TestRules]. Then it compiles the modules with their rewrites.
 * 2. For each test that the [filter] finds, it evaluates the document of the test, for example `data.authz_test.test_allow`.
 *    The `print` output of the test goes into its result.
 * 3. It gives the outcome: [Outcome.PASS] if the value is `true`, [Outcome.FAIL] if the value is undefined or not
 *    `true`, and [Outcome.ERROR] if the query gives an error. For a test with test cases, see [TestCase.of].
 *
 * The runner evaluates the tests one after the other, with no input and with no time limit. OPA runs the tests in
 * parallel, and stops a test after 5 s.
 */
class RegoTestRunner(
    override val rego: Rego,
    private val filter: Regex?,
    private val strictBuiltinErrors: Boolean,
    private val traced: Boolean,
) : TestRunner {
    override fun run(modules: Map<RegoFileName, RegoFile>, data: Value): List<TestResult> {
        val rules = TestRules(parse(modules))
        val policy = rego.compileModules(rules.modules)
        return rules.tests.filter { filter == null || filter.containsMatchIn(it.document.text()) }.map { run(policy, it, data) }
    }

    /** Parses [modules] in the order of their names. If modules do not parse, throws an error with the errors of each. */
    private fun parse(modules: Map<RegoFileName, RegoFile>) = modules.entries.sortedBy { it.key.value }.let { files ->
        val errors = ArrayList<RegoException>()
        val parsed = files.mapNotNull { (name, file) ->
            try {
                rego.parser.parseModule(file.source, name.value)
            } catch (e: RegoException) {
                errors += e.errors
                null
            }
        }
        if (errors.isNotEmpty()) throw errors.first().with(errors.drop(1))
        parsed
    }

    private fun run(policy: Rego.Policy, test: TestRule, data: Value): TestResult {
        if (test.skipped) return result(test, Outcome.SKIPPED, Duration.ZERO)
        val trace = ArrayList<TraceEvent>()
        val tracer = when {
            traced -> Tracer(trace::add)
            test.hasTestCases -> Tracer { if (it is TraceEvent.TestCase) trace += it }
            else -> null
        }
        val output = StringBuilder()
        val start = System.nanoTime()
        val value = try {
            evaluate(policy, test, data, tracer) { output.append(it).append('\n') }
        } catch (e: RegoException) {
            return result(test, Outcome.ERROR, (System.nanoTime() - start).nanoseconds, e, output, trace)
        }
        val duration = (System.nanoTime() - start).nanoseconds
        if (value != null && test.hasTestCases) {
            val (cases, passed) = TestCase.of(value, trace.filterIsInstance<TraceEvent.TestCase>())
            return result(test, if (passed) Outcome.PASS else Outcome.FAIL, duration, null, output, trace, cases)
        }
        return result(test, if (value == Bool.TRUE) Outcome.PASS else Outcome.FAIL, duration, null, output, trace)
    }

    /**
     * The value of the document of [test], or null if it is undefined. The query is the ref of the document, as in OPA,
     * with a var that captures its value, as OPA's `rego` package does: `data.authz_test.test_allow = $_output`. Thus the
     * trace shows `data.authz_test.test_allow = _`, and the errors of the query have OPA's locations.
     */
    private fun evaluate(policy: Rego.Policy, test: TestRule, data: Value, tracer: Tracer?, print: (String) -> Unit): Value? {
        val document = rego.parser.parseQuery(test.document.text()).single()
        val captured = document.copy(kind = TermExpr(Call(Ref(Var("eq"), emptyList()), listOf((document.kind as TermExpr).term, Var(OUTPUT)))))
        val query = rego.compiler.compileQuery(listOf(captured), policy.compiled)
        val prepared = policy.Prepared(CompiledQuery(query.body, listOf(OUTPUT)))
        val solutions = prepared.result(data = data, strictBuiltinErrors = strictBuiltinErrors, tracer = tracer, printHook = print).solutions
        return solutions.firstOrNull()?.get(OUTPUT)
    }

    /** The result of [test]. It keeps the [trace] only if the runner is [traced]: else the trace has only test cases. */
    private fun result(
        test: TestRule,
        outcome: Outcome,
        duration: Duration,
        error: RegoException? = null,
        output: CharSequence = "",
        trace: List<TraceEvent> = emptyList(),
        cases: List<TestCase> = emptyList(),
    ) = TestResult(test.rule.location, test.pkg.text(), test.name, outcome, duration, error, output.toString(), if (traced) trace else emptyList(), cases)

    private companion object {
        /** The var of the value of the document of a test. A var with the prefix `$_` is `_` in OPA's text of the trace. */
        const val OUTPUT = "\$_output"
    }
}
