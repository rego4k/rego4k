package rego4k.testing.debugger

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.debugger.server.DebugSession
import rego4k.debugger.server.FailedTest
import rego4k.debugger.server.SessionDecision
import rego4k.debugger.server.SuiteSummary
import rego4k.debugger.signals.SourceFile
import rego4k.encodings.JsonWriter
import rego4k.testing.Outcome
import rego4k.testing.TestResult
import rego4k.testing.junit.RegoTestFailureHandler
import rego4k.values.Obj
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/** When [RegoTestDebugger] opens the browser for failed Rego tests. */
enum class DebugMode {
    /** Wait until the full test suite finishes, then open one debugger session with all failed rules. */
    AFTER_SUITE,

    /** Pause on each failing test rule as it fails, with an option to run the rest of the suite. */
    EACH_FAILURE,
}

/**
 * Starts a [DebugSession] for failed Rego tests in JUnit when [envVar] is set in the environment.
 *
 * `rego4k-testing-debugger` registers this handler in `META-INF/services/rego4k.testing.junit.RegoTestFailureHandler`.
 * Adding the module to the test classpath activates it for both `RegoTestEngine` (`RegoTestSuite`) and
 * `RegoTests.junit` (`@TestFactory`) with no extra code:
 *
 * ```sh
 * REGO4K_DEBUG=true ./gradlew test --tests "PolicySuite"
 * REGO4K_DEBUG=each ./gradlew test --tests "PolicySuite"
 * REGO4K_DEBUG=test_admin ./gradlew test
 * ```
 *
 * The value of [envVar] controls both the mode and which failed tests open the debugger:
 * - Unset, empty, `false` or `0`: disabled.
 * - `true`, `1`, `suite` or `all`: wait for the full suite (or [defaultMode] for `true`/`1`) and debug all failed rules.
 * - `each` or `first`: pause on each failing rule as it fails; the top bar includes **Run rest of suite** to switch
 *   mid-run to the full-suite failure view.
 * - `each:<regex>` or `suite:<regex>`: set the mode and match only failed rules whose `TestResult.fullName` matches
 *   `<regex>`.
 * - Any other value: treated as a regex against `TestResult.fullName`, using [defaultMode] ([DebugMode.AFTER_SUITE]).
 */
class RegoTestDebugger(
    val envVar: String = DEFAULT_ENV_VAR,
    val defaultMode: DebugMode = DebugMode.AFTER_SUITE,
    private val env: (String) -> String? = System::getenv,
    private val openBrowser: (URI) -> Unit = DebugSession::browse,
    private val waitForClose: (DebugSession, List<TestResult>) -> SessionDecision = ::awaitUser,
) : RegoTestFailureHandler {
    private val waitingForSuite = AtomicBoolean(false)

    /** No-arg constructor for `ServiceLoader`, using [DEFAULT_ENV_VAR] (`REGO4K_DEBUG`) and [DebugMode.AFTER_SUITE]. */
    constructor() : this(DEFAULT_ENV_VAR)

    /** The active [DebugMode] from [envVar], or null if debugging is disabled. */
    fun mode(): DebugMode? = parseConfig()?.mode

    /** True if [envVar] is enabled and its filter matches [result]. */
    fun shouldDebug(result: TestResult): Boolean = parseConfig()?.matches(result) == true

    override fun onFailure(rego: Rego, bundle: Bundle, result: TestResult) {
        val config = parseConfig() ?: return
        if (config.mode != DebugMode.EACH_FAILURE || waitingForSuite.get() || !config.matches(result)) return
        synchronized(sessionLock) {
            if (waitingForSuite.get()) return
            DebugSession.startSuite(
                rego = rego,
                files = sourceFiles(rego, bundle),
                failures = listOf(FailedTest.from(result)),
                summary = null,
                allowWaitForSuite = true,
            ).use { session ->
                openBrowser(session.uri)
                if (waitForClose(session, listOf(result)) == SessionDecision.WAIT_FOR_SUITE) {
                    waitingForSuite.set(true)
                }
            }
        }
    }

    override fun onSuiteFinished(rego: Rego, bundle: Bundle, results: List<TestResult>) {
        val switchedToSuite = waitingForSuite.getAndSet(false)
        val config = parseConfig() ?: return
        if (!switchedToSuite && config.mode != DebugMode.AFTER_SUITE) return
        val failed = results.filter { (it.outcome == Outcome.FAIL || it.outcome == Outcome.ERROR) && config.matches(it) }
        if (failed.isEmpty()) return
        val summary = SuiteSummary(
            failed = results.count { it.outcome == Outcome.FAIL || it.outcome == Outcome.ERROR },
            passed = results.count { it.outcome == Outcome.PASS },
            skipped = results.count { it.outcome == Outcome.SKIPPED },
        )
        synchronized(sessionLock) {
            DebugSession.startSuite(
                rego = rego,
                files = sourceFiles(rego, bundle),
                failures = failed.map(FailedTest::from),
                summary = summary,
                allowWaitForSuite = false,
            ).use { session ->
                openBrowser(session.uri)
                waitForClose(session, failed)
            }
        }
    }

    private fun parseConfig(): Config? {
        val raw = env(envVar)?.trim() ?: return null
        if (raw.isEmpty() || raw.equals("false", ignoreCase = true) || raw == "0") return null
        if (raw.equals("true", ignoreCase = true) || raw == "1") return Config(defaultMode, null)
        if (raw.equals("suite", ignoreCase = true) || raw.equals("all", ignoreCase = true)) return Config(DebugMode.AFTER_SUITE, null)
        if (raw.equals("each", ignoreCase = true) || raw.equals("first", ignoreCase = true)) return Config(DebugMode.EACH_FAILURE, null)
        val lower = raw.lowercase()
        if (lower.startsWith("each:")) return Config(DebugMode.EACH_FAILURE, raw.substring(5).takeIf { it.isNotEmpty() }?.let(::Regex))
        if (lower.startsWith("suite:")) return Config(DebugMode.AFTER_SUITE, raw.substring(6).takeIf { it.isNotEmpty() }?.let(::Regex))
        return Config(defaultMode, Regex(raw))
    }

    private data class Config(val mode: DebugMode, val filter: Regex?) {
        fun matches(result: TestResult): Boolean = filter == null || filter.containsMatchIn(result.fullName)
    }

    companion object {
        const val DEFAULT_ENV_VAR = "REGO4K_DEBUG"
        private val sessionLock = Any()

        /** Converts [bundle] into [SourceFile]s for a [DebugSession]: all modules plus merged `data.json` if non-empty. */
        fun sourceFiles(rego: Rego, bundle: Bundle): List<SourceFile> {
            val modules = bundle.modules.entries.sortedBy { it.key.value }.map { (name, file) -> SourceFile(name.value, file.source) }
            val data = if (bundle.dataFiles.isEmpty()) Obj.EMPTY else bundle.data(rego)
            return if (data == Obj.EMPTY) modules else modules + SourceFile(SourceFile.DATA_FILE, JsonWriter.write(data).toString())
        }

        private fun awaitUser(session: DebugSession, failed: List<TestResult>): SessionDecision {
            val label = if (failed.size == 1) failed.single().fullName else "${failed.size} failed Rego tests"
            System.err.println("Debugging $label at ${session.uri} (click 'Continue test run' in the browser to resume)")
            return session.awaitDecision()
        }
    }
}
