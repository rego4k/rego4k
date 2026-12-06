package rego4k.testing.debugger

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.debugger.server.DebugSession
import rego4k.debugger.signals.SourceFile
import rego4k.encodings.JsonWriter
import rego4k.testing.TestResult
import rego4k.testing.junit.RegoTestFailureHandler
import rego4k.values.Obj
import java.net.URI

/**
 * Starts a dedicated [DebugSession] for a failed Rego test in JUnit when [envVar] is set in the environment.
 *
 * `rego4k-testing-debugger` registers this handler in `META-INF/services/rego4k.testing.junit.RegoTestFailureHandler`.
 * Adding the module to the test classpath activates it for both `RegoTestEngine` (`RegoTestSuite`) and
 * `RegoTests.junit` (`@TestFactory`) with no extra code:
 *
 * ```sh
 * REGO4K_DEBUG=true ./gradlew test --tests "PolicySuite"
 * REGO4K_DEBUG=test_admin ./gradlew test
 * ```
 *
 * The value of [envVar] controls which failed tests open the debugger:
 * - Unset, empty, `false` or `0`: disabled.
 * - `true` or `1`: open the debugger for every failed test.
 * - Any other value: treated as a regex against `TestResult.fullName`, so only matching failed tests open the debugger.
 *
 * To use a different environment variable name, pass `RegoTestDebugger(envVar = "MY_DEBUG")` to
 * `RegoTestSuite.failureHandler` or `RegoTests.junit(..., onFailure = ...)`.
 */
class RegoTestDebugger(
    val envVar: String = DEFAULT_ENV_VAR,
    private val env: (String) -> String? = System::getenv,
    private val openBrowser: (URI) -> Unit = DebugSession::browse,
    private val waitForClose: (DebugSession, TestResult) -> Unit = ::awaitUser,
) : RegoTestFailureHandler {
    /** No-arg constructor for `ServiceLoader`, using [DEFAULT_ENV_VAR] (`REGO4K_DEBUG`). */
    constructor() : this(DEFAULT_ENV_VAR)

    /** True if [envVar] is enabled and matches [result]. */
    fun shouldDebug(result: TestResult): Boolean {
        val raw = env(envVar)?.trim() ?: return false
        if (raw.isEmpty() || raw.equals("false", ignoreCase = true) || raw == "0") return false
        if (raw.equals("true", ignoreCase = true) || raw == "1") return true
        return Regex(raw).containsMatchIn(result.fullName)
    }

    override fun onFailure(rego: Rego, bundle: Bundle, result: TestResult) {
        if (!shouldDebug(result)) return
        synchronized(sessionLock) {
            DebugSession.start(rego, sourceFiles(rego, bundle), result.fullName, result.fullName, result.location?.file).use { session ->
                openBrowser(session.uri)
                waitForClose(session, result)
            }
        }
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

        private fun awaitUser(session: DebugSession, result: TestResult) {
            System.err.println("Debugging failed Rego test ${result.fullName} at ${session.uri} (click 'Continue test run' in the browser to resume)")
            session.awaitDone()
        }
    }
}
