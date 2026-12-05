package rego4k.testing

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.bundles.Bundle
import rego4k.errors.RegoException
import rego4k.values.Obj
import rego4k.values.Value
import java.util.regex.Pattern

/**
 * Runs the tests of Rego modules, as `opa test` does. A test is a rule whose name starts with `test_`, in any package.
 * A rule whose name starts with `todo_test_` is a test that the runner skips.
 *
 * `TestRunner(rego)` gives [RegoTestRunner]. The [rego] compiles the modules and evaluates the tests with its builtins.
 * The tests need the builtins that the modules call, and `internal.test_case` for a test with a ref head (both are in
 * `Builtins.Pure.stdlib(regex)`).
 *
 * ```
 * val runner = TestRunner(Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib))
 * val results = runner.run(PolicyFiles.read(Path.of("policies")))
 * print(PrettyReport.text(results))
 * ```
 */
interface TestRunner {
    /** The engine that compiles the modules and evaluates the tests. */
    val rego: Rego

    /**
     * Runs the tests of [modules], with the base [data]. Gives one result for each test rule, in the order of the names of
     * the modules and then in the order of the rules. If a module does not parse or compile, it throws a [RegoException].
     */
    fun run(modules: Map<RegoFileName, RegoFile>, data: Value = Obj.EMPTY): List<TestResult>

    /** Runs the tests of the modules and data files of [bundle]. */
    fun runBundle(bundle: Bundle): List<TestResult> = run(bundle)

    companion object {
        /**
         * The test runner of rego4k ([RegoTestRunner]):
         * - [rego]: the engine.
         * - [filter]: if it is not null, the runner runs only the tests whose full names it finds, as `opa test --run`.
         *   The full name of a test is the name of its package and its name, for example `data.authz_test.test_allow`.
         * - [strictBuiltinErrors]: if it is true, an error of a builtin stops the test, and its outcome is
         *   [Outcome.ERROR], as with `opa test --strict-builtin-errors`. If it is false, the call is undefined.
         * - [traced]: if it is true, each result has the trace of its test, as with `opa test -v`.
         * - [parallel]: the maximum number of tests that run at the same time, at least 1, as with `opa test --parallel`.
         *   The default is the number of processors (`Runtime.getRuntime().availableProcessors()`). With `1`, the runner
         *   runs the tests one after the other on the current thread.
         */
        @JvmStatic
        @JvmOverloads
        @JvmName("create")
        operator fun invoke(
            rego: Rego,
            filter: Regex? = null,
            strictBuiltinErrors: Boolean = false,
            traced: Boolean = false,
            parallel: Int = Runtime.getRuntime().availableProcessors(),
        ): TestRunner = RegoTestRunner(rego, filter, strictBuiltinErrors, traced, parallel)

        /** Creates a [TestRunner] with a Java [Pattern] [filter]. */
        @JvmStatic
        @JvmOverloads
        fun create(
            rego: Rego,
            filter: Pattern?,
            strictBuiltinErrors: Boolean = false,
            traced: Boolean = false,
            parallel: Int = Runtime.getRuntime().availableProcessors(),
        ): TestRunner = RegoTestRunner(rego, filter?.toRegex(), strictBuiltinErrors, traced, parallel)
    }
}

/**
 * Runs the tests of the modules of [bundle], with the data of its data files. As OPA does, it first checks that each
 * module and each data file is under a root of the manifest. If one is not, it throws a
 * [rego4k.bundles.errors.BundleException].
 */
fun TestRunner.run(bundle: Bundle): List<TestResult> {
    bundle.parse(rego)
    return run(bundle.modules, bundle.data(rego))
}
